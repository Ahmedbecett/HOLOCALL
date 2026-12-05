package com.holocall.profile.presentation

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.holocall.network.data.model.CreateAvatarJobRequest
import com.holocall.network.data.remote.HolocallApiClient
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import timber.log.Timber
import java.io.File
import java.io.IOException
import java.util.Locale
import javax.inject.Inject

/** One selected input photo and the storage key returned by the backend. */
data class AvatarPhotoSlotState(
    val uri: Uri? = null,
    val fileKey: String? = null,
    val uploading: Boolean = false,
    val error: String? = null,
)

/**
 * Drives photo upload and the four-stage digital human creation pipeline.
 * Photos are uploaded to the user's `uploads/<userId>/...` storage namespace
 * before their storage keys are submitted to the avatar job endpoint.
 */
@HiltViewModel
class AvatarCreationViewModel @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val apiClient: HolocallApiClient,
) : ViewModel() {

    private val _creationState = MutableStateFlow<AvatarCreationState>(AvatarCreationState.Idle)
    val creationState: StateFlow<AvatarCreationState> = _creationState.asStateFlow()

    private val _photoSlots = MutableStateFlow(List(PHOTO_SLOT_COUNT) { AvatarPhotoSlotState() })
    val photoSlots: StateFlow<List<AvatarPhotoSlotState>> = _photoSlots.asStateFlow()

    private val photoUploadJobs = mutableMapOf<Int, Job>()
    private val photoCaptureFiles = mutableMapOf<Int, File>()
    private var jobGeneration = 0

    /**
     * Selects and uploads a photo for one slot directly to the DB-backed
     * `/api/v1/media` endpoint (zero S3 dependency), storing `media:<id>` as
     * the slot's `fileKey` for serverless Tripo3D reconstruction.
     */
    fun uploadPhoto(slotIndex: Int, uri: Uri, temporaryCaptureFile: File? = null) {
        if (slotIndex !in 0 until PHOTO_SLOT_COUNT) {
            temporaryCaptureFile?.delete()
            return
        }
        photoUploadJobs[slotIndex]?.cancel()
        val previousCapture = photoCaptureFiles.remove(slotIndex)
        if (previousCapture != temporaryCaptureFile) previousCapture?.delete()
        temporaryCaptureFile?.let { photoCaptureFiles[slotIndex] = it }
        updatePhotoSlot(slotIndex) { AvatarPhotoSlotState(uri = uri, uploading = true) }

        var uploadJob: Job? = null
        val launchedJob = viewModelScope.launch(start = CoroutineStart.LAZY) {
            var file: File? = null
            var displayUri: Uri? = uri
            try {
                val prepared = withContext(Dispatchers.IO) { preparePhoto(uri, slotIndex) }
                file = prepared.file
                if (temporaryCaptureFile != null && photoUploadJobs[slotIndex] === uploadJob) {
                    // Keep the optimized image for the thumbnail, not the full-size camera output.
                    photoCaptureFiles[slotIndex] = prepared.file
                    displayUri = Uri.fromFile(prepared.file)
                    updatePhotoSlot(slotIndex) { it.copy(uri = displayUri) }
                }

                val part = MultipartBody.Part.createFormData(
                    "file",
                    prepared.file.name,
                    prepared.file.asRequestBody(prepared.contentType.toMediaType()),
                )
                val uploadResponse = apiClient.uploadMedia(part)
                if (!uploadResponse.isSuccessful) {
                    throw IOException("Photo upload failed (HTTP ${uploadResponse.code()})")
                }
                val uploaded = uploadResponse.body()
                    ?: throw IOException("Photo upload returned an empty response")
                if (uploaded.mediaId.isBlank()) {
                    throw IOException("Photo upload returned an invalid media ID")
                }

                if (photoUploadJobs[slotIndex] === uploadJob) {
                    updatePhotoSlot(slotIndex) {
                        AvatarPhotoSlotState(
                            uri = displayUri,
                            fileKey = "media:${uploaded.mediaId}",
                        )
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (t: Throwable) {
                Timber.w(t, "Avatar photo upload failed for slot $slotIndex")
                if (photoUploadJobs[slotIndex] === uploadJob) {
                    updatePhotoSlot(slotIndex) {
                        AvatarPhotoSlotState(
                            uri = if (temporaryCaptureFile != null && file == null) null else displayUri,
                            error = t.message?.takeIf { it.isNotBlank() } ?: "Photo upload failed. Try again.",
                        )
                    }
                }
            } finally {
                withContext(NonCancellable) {
                    if (file != null && photoCaptureFiles[slotIndex] != file) file?.delete()
                    if (temporaryCaptureFile != null) {
                        if (photoCaptureFiles[slotIndex] == temporaryCaptureFile) {
                            photoCaptureFiles.remove(slotIndex)
                        }
                        temporaryCaptureFile.delete()
                    }
                    if (photoUploadJobs[slotIndex] === uploadJob) photoUploadJobs.remove(slotIndex)
                }
            }
        }
        uploadJob = launchedJob
        photoUploadJobs[slotIndex] = launchedJob
        launchedJob.start()
    }

    private fun preparePhoto(uri: Uri, slotIndex: Int): PreparedPhoto {
        val resolver = appContext.contentResolver
        val sourceType = resolver.getType(uri)
            ?.substringBefore(';')
            ?.lowercase(Locale.ROOT)
            ?.let { if (it == "image/jpg") "image/jpeg" else it }
            ?: throw IOException("The selected photo format could not be identified")
        if (sourceType !in ALLOWED_IMAGE_TYPES) {
            throw IOException("Choose a JPEG, PNG, or WebP photo")
        }

        val extension = when (sourceType) {
            "image/png" -> ".png"
            "image/webp" -> ".webp"
            else -> ".jpg"
        }
        val sourceFile = File.createTempFile("avatar_source_${slotIndex}_", extension, appContext.cacheDir)
        try {
            val input = resolver.openInputStream(uri) ?: throw IOException("Could not open the selected photo")
            input.use { source -> sourceFile.outputStream().use { output -> source.copyTo(output) } }
            if (sourceFile.length() <= 0L) throw IOException("The selected photo is empty")
            if (sourceFile.length() > MAX_SOURCE_PHOTO_BYTES) {
                throw IOException("Choose a photo smaller than 40 MB")
            }

            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(sourceFile.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                throw IOException("This image could not be decoded")
            }
            var sampleSize = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sampleSize > MAX_IMAGE_EDGE) {
                sampleSize *= 2
            }
            val bitmap = BitmapFactory.decodeFile(
                sourceFile.absolutePath,
                BitmapFactory.Options().apply { inSampleSize = sampleSize },
            ) ?: throw IOException("This image could not be decoded")

            val outputFile = File.createTempFile("avatar_upload_${slotIndex}_", ".jpg", appContext.cacheDir)
            try {
                val orientation = runCatching {
                    ExifInterface(sourceFile.absolutePath).getAttributeInt(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL,
                    )
                }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
                val matrix = Matrix().apply {
                    when (orientation) {
                        ExifInterface.ORIENTATION_ROTATE_90 -> postRotate(90f)
                        ExifInterface.ORIENTATION_ROTATE_180 -> postRotate(180f)
                        ExifInterface.ORIENTATION_ROTATE_270 -> postRotate(270f)
                        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> postScale(-1f, 1f)
                        ExifInterface.ORIENTATION_FLIP_VERTICAL -> postScale(1f, -1f)
                        ExifInterface.ORIENTATION_TRANSPOSE -> {
                            postRotate(90f)
                            postScale(-1f, 1f)
                        }
                        ExifInterface.ORIENTATION_TRANSVERSE -> {
                            postRotate(270f)
                            postScale(-1f, 1f)
                        }
                    }
                }
                val upright = if (matrix.isIdentity) bitmap else Bitmap.createBitmap(
                    bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true,
                )
                try {
                    var quality = JPEG_QUALITY
                    var compressed = false
                    while (quality >= MIN_JPEG_QUALITY) {
                        outputFile.outputStream().use { output ->
                            if (!upright.compress(Bitmap.CompressFormat.JPEG, quality, output)) {
                                throw IOException("The selected photo could not be prepared for upload")
                            }
                        }
                        if (outputFile.length() in 1..MAX_PHOTO_BYTES) {
                            compressed = true
                            break
                        }
                        quality -= 12
                    }
                    if (!compressed) {
                        throw IOException("Choose a smaller photo and try again")
                    }
                    return PreparedPhoto(outputFile, "image/jpeg")
                } catch (t: Throwable) {
                    outputFile.delete()
                    throw t
                } finally {
                    if (upright !== bitmap && !upright.isRecycled) upright.recycle()
                    if (!bitmap.isRecycled) bitmap.recycle()
                }
            } catch (t: Throwable) {
                outputFile.delete()
                throw t
            }
        } finally {
            sourceFile.delete()
        }
    }

    private fun updatePhotoSlot(index: Int, transform: (AvatarPhotoSlotState) -> AvatarPhotoSlotState) {
        _photoSlots.value = _photoSlots.value.toMutableList().also { slots ->
            slots[index] = transform(slots[index])
        }
    }

    override fun onCleared() {
        photoUploadJobs.values.forEach(Job::cancel)
        photoUploadJobs.clear()
        photoCaptureFiles.values.forEach { it.delete() }
        photoCaptureFiles.clear()
        super.onCleared()
    }

    /** Consent is a hard gate; at least one successfully uploaded photo is required. */
    fun startProcessing(consentConfirmed: Boolean) {
        val requestGeneration = ++jobGeneration
        if (!consentConfirmed) {
            _creationState.value = AvatarCreationState.Error("Consent is required before creating an avatar")
            return
        }
        if (_photoSlots.value.any { it.uploading }) {
            _creationState.value = AvatarCreationState.Error("Wait for the photo uploads to finish")
            return
        }
        val inputFileKeys = _photoSlots.value.mapNotNull { it.fileKey }
        if (inputFileKeys.isEmpty()) {
            _creationState.value = AvatarCreationState.Error("Upload at least one photo first")
            return
        }

        _creationState.value = AvatarCreationState.Processing("Submitting photos...")
        viewModelScope.launch {
            try {
                val response = apiClient.createAvatarJob(
                    CreateAvatarJobRequest(
                        inputFileKeys = inputFileKeys,
                        qualityLevel = "MEDIUM",
                        consentVersion = CONSENT_VERSION,
                        consentConfirmed = true,
                    ),
                )
                if (requestGeneration != jobGeneration) return@launch
                if (!response.isSuccessful) {
                    val serverDetail = runCatching {
                        response.errorBody()?.string()?.take(240)
                    }.getOrNull()
                    val msg = when {
                        serverDetail?.contains("PROVIDER_INSUFFICIENT_CREDITS") == true ->
                            "3D avatar provider credits are exhausted. Please top up Tripo3D credits."
                        !serverDetail.isNullOrBlank() ->
                            "Failed to start avatar creation (HTTP ${response.code()}): $serverDetail"
                        else -> "Failed to start avatar creation (HTTP ${response.code()})"
                    }
                    _creationState.value = AvatarCreationState.Error(msg)
                    return@launch
                }
                val jobId = response.body()?.id
                if (jobId.isNullOrBlank()) {
                    _creationState.value = AvatarCreationState.Error("The server did not return an avatar job")
                    return@launch
                }
                if (requestGeneration != jobGeneration) return@launch
                pollJob(jobId, requestGeneration)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (t: Throwable) {
                Timber.w(t, "Avatar creation failed to start")
                if (requestGeneration == jobGeneration) {
                    _creationState.value = AvatarCreationState.Error(
                        t.message?.takeIf { it.isNotBlank() } ?: "Network error while starting avatar creation",
                    )
                }
            }
        }
    }

    private suspend fun pollJob(jobId: String, requestGeneration: Int) {
        while (requestGeneration == jobGeneration) {
            delay(POLL_INTERVAL_MS)
            if (requestGeneration != jobGeneration) return
            val job = try {
                val response = apiClient.getAvatarJobStatus(jobId)
                if (!response.isSuccessful) {
                    if (requestGeneration == jobGeneration) {
                        _creationState.value = AvatarCreationState.Error("Failed to check status (HTTP ${response.code()})")
                    }
                    return
                }
                response.body() ?: run {
                    if (requestGeneration == jobGeneration) {
                        _creationState.value = AvatarCreationState.Error("Avatar status response was empty")
                    }
                    return
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (t: Throwable) {
                Timber.w(t, "Avatar job status poll failed")
                if (requestGeneration == jobGeneration) continue else return
            }

            if (requestGeneration != jobGeneration) return
            when (job.jobStatus) {
                "COMPLETED" -> {
                    _creationState.value = AvatarCreationState.Completed
                    return
                }
                "FAILED" -> {
                    _creationState.value = AvatarCreationState.Error(
                        job.errorMessage ?: "Avatar reconstruction failed",
                    )
                    return
                }
                "PENDING" -> _creationState.value = AvatarCreationState.Processing("Waiting for the avatar service...")
                "UPLOADING" -> _creationState.value = AvatarCreationState.Processing("Uploading photos...")
                "PROCESSING" -> _creationState.value = AvatarCreationState.Processing("Reconstructing your digital human...")
                "RIGGING" -> _creationState.value = AvatarCreationState.Processing("Rigging skeleton and expressions...")
                "OPTIMIZING" -> _creationState.value = AvatarCreationState.Processing("Optimizing for your device...")
            }
        }
    }

    private data class PreparedPhoto(val file: File, val contentType: String)

    companion object {
        const val PHOTO_SLOT_COUNT = 4
        private const val MAX_PHOTO_BYTES = 3_400_000L
        private const val MAX_SOURCE_PHOTO_BYTES = 40_000_000L
        private const val MAX_IMAGE_EDGE = 1_536
        private const val JPEG_QUALITY = 84
        private const val MIN_JPEG_QUALITY = 60
        private const val POLL_INTERVAL_MS = 5_000L
        private val ALLOWED_IMAGE_TYPES = setOf("image/jpeg", "image/png", "image/webp")

        // Bumped whenever the consent agreement text changes materially.
        const val CONSENT_VERSION = "2026-11-consent-v2"
    }
}

sealed class AvatarCreationState {
    data object Idle : AvatarCreationState()
    data class Processing(val status: String) : AvatarCreationState()
    data object Completed : AvatarCreationState()
    data class Error(val message: String) : AvatarCreationState()
}
