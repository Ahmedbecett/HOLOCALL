@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.holocall.profile.presentation

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.holocall.design.theme.HolocallColors
import com.holocall.design.theme.HolocallPrimaryButton
import java.io.File

/**
 * Avatar Creation Screen - Create your digital human.
 *
 * Steps:
 * 1. Introduction and instructions
 * 2. Select and securely upload up to four photos
 * 3. Review and grant processing consent
 * 4. Track reconstruction status
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AvatarCreationScreen(
    onBack: () -> Unit,
    onCompleted: () -> Unit,
    viewModel: AvatarCreationViewModel? = null,
) {
    val creationState by viewModel?.creationState?.collectAsState() ?: remember {
        mutableStateOf(AvatarCreationState.Idle)
    }
    val photoSlots by viewModel?.photoSlots?.collectAsState() ?: remember {
        mutableStateOf(List(AvatarCreationViewModel.PHOTO_SLOT_COUNT) { AvatarPhotoSlotState() })
    }

    val context = androidx.compose.ui.platform.LocalContext.current
    var currentStep by remember { mutableIntStateOf(0) }
    var agreedToConsent by remember { mutableStateOf(false) }
    var selectedPhotoSlot by remember { mutableIntStateOf(0) }
    var showPhotoSourceDialog by remember { mutableStateOf(false) }
    var pendingCapture by remember { mutableStateOf<Triple<Int, android.net.Uri, File>?>(null) }
    var startError by remember { mutableStateOf<String?>(null) }
    val uploadedPhotoKeys = photoSlots.mapNotNull { it.fileKey }
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            startError = null
            agreedToConsent = false
            viewModel?.uploadPhoto(selectedPhotoSlot, uri)
        }
    }
    val cameraCapture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { captured ->
        val target = pendingCapture
        pendingCapture = null
        if (target != null) {
            val (slot, uri, file) = target
            if (captured && viewModel != null) {
                startError = null
                agreedToConsent = false
                viewModel.uploadPhoto(slot, uri, temporaryCaptureFile = file)
            } else {
                file.delete()
                if (captured) startError = "Photo capture is unavailable right now"
            }
        }
    }
    val takePhoto: (Int) -> Unit = { slot ->
        var captureFile: File? = null
        runCatching {
            val directory = File(context.cacheDir, "avatar-capture").apply { mkdirs() }
            val file = File.createTempFile("avatar_${slot}_", ".jpg", directory)
            captureFile = file
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file,
            )
            pendingCapture = Triple(slot, uri, file)
            cameraCapture.launch(uri)
        }.onFailure { error ->
            pendingCapture = null
            captureFile?.delete()
            startError = error.message?.takeIf { it.isNotBlank() } ?: "Could not open the camera"
        }
    }

    if (showPhotoSourceDialog) {
        AlertDialog(
            onDismissRequest = { showPhotoSourceDialog = false },
            title = { Text("Add a photo") },
            text = { Text("Choose an existing photo or take a new one with your camera.") },
            confirmButton = {
                TextButton(onClick = {
                    showPhotoSourceDialog = false
                    photoPicker.launch(arrayOf("image/jpeg", "image/png", "image/webp"))
                }) { Text("Choose photo") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        showPhotoSourceDialog = false
                        takePhoto(selectedPhotoSlot)
                    }) { Text("Take photo") }
                    TextButton(onClick = { showPhotoSourceDialog = false }) { Text("Cancel") }
                }
            },
        )
    }

    // Navigate to customization as soon as the GLB export finishes.
    LaunchedEffect(creationState) {
        when (val currentState = creationState) {
            AvatarCreationState.Completed -> onCompleted()
            is AvatarCreationState.Error -> {
                startError = currentState.message
                currentStep = 2
            }
            else -> Unit
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Create Digital Human", color = HolocallColors.TextPrimary) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = HolocallColors.TextPrimary)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = HolocallColors.PrimaryBackground,
                ),
            )
        },
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Progress indicator
            LinearProgressIndicator(
                progress = (currentStep + 1) / 4f,
                modifier = Modifier.fillMaxWidth(),
                color = HolocallColors.PrimaryBlue,
                trackColor = HolocallColors.Divider,
            )

            Spacer(modifier = Modifier.height(24.dp))

            when (currentStep) {
                0 -> IntroductionStep()
                1 -> PhotoCaptureStep(
                    slots = photoSlots,
                    onChoosePhoto = { slot ->
                        selectedPhotoSlot = slot
                        showPhotoSourceDialog = true
                    },
                )
                2 -> ConsentStep(
                    agreed = agreedToConsent,
                    onAgreeChange = { agreedToConsent = it },
                )
                3 -> ProcessingStep(creationState)
            }

            Spacer(modifier = Modifier.weight(1f))

            startError?.let { message ->
                Text(
                    text = message,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp),
                )
            }

            // Navigation buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                if (currentStep > 0) {
                    OutlinedButton(onClick = { currentStep-- }) {
                        Text("Back")
                    }
                } else {
                    Spacer(modifier = Modifier.width(1.dp))
                }

                if (currentStep < 3) {
                    HolocallPrimaryButton(
                        text = if (currentStep == 2) "Start Processing" else "Continue",
                        onClick = {
                            startError = null
                            if (currentStep == 2) {
                                when {
                                    photoSlots.any { it.uploading } -> {
                                        startError = "Wait for the photo uploads to finish"
                                    }
                                    uploadedPhotoKeys.isEmpty() -> {
                                        startError = photoSlots.firstNotNullOfOrNull { it.error }
                                            ?: "Upload at least one photo before continuing"
                                        currentStep = 1
                                    }
                                    !agreedToConsent -> startError = "Consent is required before processing"
                                    else -> {
                                        viewModel?.startProcessing(agreedToConsent)
                                        currentStep = 3
                                    }
                                }
                            } else {
                                currentStep++
                            }
                        },
                        modifier = Modifier.width(160.dp),
                        enabled = currentStep != 2 || (agreedToConsent && photoSlots.none { it.uploading }),
                    )
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
private fun IntroductionStep() {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(
            Icons.Default.Person,
            contentDescription = null,
            modifier = Modifier.size(80.dp),
            tint = HolocallColors.PrimaryBlue,
        )

        Spacer(modifier = Modifier.height(16.dp))

        Text(
            text = "Create Your Digital Human",
            style = MaterialTheme.typography.headlineSmall,
            color = HolocallColors.TextPrimary,
            textAlign = TextAlign.Center,
        )

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = "Your photos will be uploaded for avatar creation and any appearance analysis enabled by the service. The current 3D pipeline may provide a standard model rather than a personalized reconstruction.",
            style = MaterialTheme.typography.bodyMedium,
            color = HolocallColors.TextSecondary,
            textAlign = TextAlign.Center,
        )

        Spacer(modifier = Modifier.height(24.dp))

        // Photo requirements
        Card(
            colors = CardDefaults.cardColors(containerColor = HolocallColors.SurfaceCard),
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "What we need",
                    style = MaterialTheme.typography.titleSmall,
                    color = HolocallColors.TextPrimary,
                )
                Spacer(modifier = Modifier.height(12.dp))

                RequirementItem("Face photo from the front")
                RequirementItem("Face photo from the right side")
                RequirementItem("Face photo from the left side")
                RequirementItem("Full body photo (optional)")
                RequirementItem("Good lighting, no sunglasses")
            }
        }
    }
}

@Composable
private fun RequirementItem(text: String) {
    Row(
        modifier = Modifier.padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.Default.CheckCircle,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = HolocallColors.PrimaryBlue,
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = HolocallColors.TextPrimary)
    }
}

@Composable
private fun PhotoCaptureStep(
    slots: List<AvatarPhotoSlotState>,
    onChoosePhoto: (Int) -> Unit,
) {
    val labels = listOf(
        "Front View" to "Clear face photo from the front (recommended)",
        "Right Side" to "Turn your head slightly to the right",
        "Left Side" to "Turn your head slightly to the left",
        "Full Body (Optional)" to "Stand straight in a well-lit space",
    )
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = "Add Your Photos",
            style = MaterialTheme.typography.headlineSmall,
            color = HolocallColors.TextPrimary,
        )
        Spacer(Modifier.height(5.dp))
        Text(
            "Choose up to four clear photos. One photo is enough to start.",
            style = MaterialTheme.typography.bodySmall,
            color = HolocallColors.TextSecondary,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(16.dp))
        Text(
            "${slots.count { it.fileKey != null }} of 4 uploaded",
            style = MaterialTheme.typography.labelMedium,
            color = HolocallColors.PrimaryBlue,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        labels.forEachIndexed { index, (title, description) ->
            PhotoSlot(
                title = title,
                description = description,
                slot = slots.getOrElse(index) { AvatarPhotoSlotState() },
                onClick = { onChoosePhoto(index) },
            )
            if (index != labels.lastIndex) Spacer(Modifier.height(10.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PhotoSlot(
    title: String,
    description: String,
    slot: AvatarPhotoSlotState,
    onClick: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        onClick = onClick,
        colors = CardDefaults.cardColors(containerColor = HolocallColors.SurfaceCard),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(13.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(MaterialTheme.shapes.small)
                    .background(HolocallColors.PrimaryBlue.copy(alpha = 0.15f)),
                contentAlignment = Alignment.Center,
            ) {
                if (slot.uri != null) {
                    coil.compose.AsyncImage(
                        model = slot.uri,
                        contentDescription = "$title photo",
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(Icons.Default.AddAPhoto, contentDescription = null, tint = HolocallColors.PrimaryBlue)
                }
                if (slot.uploading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        color = HolocallColors.PrimaryBlue,
                        strokeWidth = 2.dp,
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyLarge, color = HolocallColors.TextPrimary)
                Text(description, style = MaterialTheme.typography.bodySmall, color = HolocallColors.TextSecondary)
                Spacer(Modifier.height(3.dp))
                Text(
                    when {
                        slot.uploading -> "Uploading securely…"
                        slot.error != null -> slot.error
                        slot.fileKey != null -> "Uploaded · tap to replace"
                        slot.uri != null -> "Upload needed · tap to retry"
                        else -> "Tap to choose a photo"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = when {
                        slot.error != null -> HolocallColors.Error
                        slot.fileKey != null -> HolocallColors.Success
                        else -> HolocallColors.TextSecondary
                    },
                    maxLines = 1,
                )
            }
            Icon(
                if (slot.fileKey != null) Icons.Default.CheckCircle else Icons.Default.AddAPhoto,
                contentDescription = null,
                tint = if (slot.fileKey != null) HolocallColors.Success else HolocallColors.PrimaryBlue,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun ConsentStep(agreed: Boolean, onAgreeChange: (Boolean) -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(
            Icons.Default.Shield,
            contentDescription = null,
            modifier = Modifier.size(64.dp),
            tint = HolocallColors.PrimaryBlue,
        )

        Spacer(modifier = Modifier.height(16.dp))

        Text(
            text = "Your Consent",
            style = MaterialTheme.typography.headlineSmall,
            color = HolocallColors.TextPrimary,
        )

        Spacer(modifier = Modifier.height(16.dp))

        Card(
            colors = CardDefaults.cardColors(containerColor = HolocallColors.SurfaceCard),
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Your selected photos will be uploaded for avatar creation. If appearance analysis is enabled, they may also be processed by the configured AI service. Please confirm:",
                    style = MaterialTheme.typography.bodyMedium,
                    color = HolocallColors.TextPrimary,
                )
                Spacer(modifier = Modifier.height(12.dp))

                ConsentItem("I own these photos or have permission to use them")
                ConsentItem("The person shown has consented to avatar creation")
                ConsentItem("I consent to processing these photos for this purpose")
                ConsentItem("I understand the current service may return a standard 3D model")
            }
        }

        Spacer(modifier = Modifier.height(24.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(
                checked = agreed,
                onCheckedChange = onAgreeChange,
                colors = CheckboxDefaults.colors(
                    checkedColor = HolocallColors.PrimaryBlue,
                ),
            )
            Text(
                text = "I agree to the above",
                color = HolocallColors.TextPrimary,
            )
        }
    }
}

@Composable
private fun ConsentItem(text: String) {
    Row(modifier = Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp), tint = HolocallColors.Success)
        Spacer(modifier = Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = HolocallColors.TextPrimary)
    }
}

@Composable
private fun ProcessingStep(state: AvatarCreationState) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        when (state) {
            is AvatarCreationState.Processing -> {
                CircularProgressIndicator(
                    modifier = Modifier.size(64.dp),
                    color = HolocallColors.PrimaryBlue,
                )
                Spacer(modifier = Modifier.height(24.dp))
                Text(
                    text = "Creating Your Avatar",
                    style = MaterialTheme.typography.headlineSmall,
                    color = HolocallColors.TextPrimary,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = state.status,
                    style = MaterialTheme.typography.bodyMedium,
                    color = HolocallColors.TextSecondary,
                )
            }
            is AvatarCreationState.Completed -> {
                Icon(
                    Icons.Default.CheckCircle,
                    contentDescription = null,
                    modifier = Modifier.size(80.dp),
                    tint = HolocallColors.Success,
                )
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = "Avatar Ready!",
                    style = MaterialTheme.typography.headlineSmall,
                    color = HolocallColors.TextPrimary,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Your digital human is ready to use in calls.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = HolocallColors.TextSecondary,
                )
            }
            is AvatarCreationState.Error -> {
                Icon(
                    Icons.Default.Error,
                    contentDescription = null,
                    modifier = Modifier.size(80.dp),
                    tint = HolocallColors.Error,
                )
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = "Something went wrong",
                    style = MaterialTheme.typography.headlineSmall,
                    color = HolocallColors.TextPrimary,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = state.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = HolocallColors.Error,
                )
            }
            else -> {
                CircularProgressIndicator(color = HolocallColors.PrimaryBlue)
            }
        }
    }
}
