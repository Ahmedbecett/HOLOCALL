package com.holocall.app.presentation.call

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.holocall.app.ar.ArHologramView
import com.holocall.common.util.Result
import com.holocall.common.util.safeApiCall
import com.holocall.network.data.remote.HolocallApiClient
import dagger.hilt.android.AndroidEntryPoint
import timber.log.Timber
import javax.inject.Inject

/** Private, on-device AR sandbox for checking your own avatar before a call. */
@AndroidEntryPoint
class HologramPreviewActivity : ComponentActivity() {
    @Inject lateinit var apiClient: HolocallApiClient

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            var modelUrl by remember { mutableStateOf<String?>(null) }
            var loading by remember { mutableStateOf(true) }
            var failed by remember { mutableStateOf(false) }
            var cameraGranted by remember {
                mutableStateOf(
                    androidx.core.content.ContextCompat.checkSelfPermission(
                        this@HologramPreviewActivity,
                        Manifest.permission.CAMERA,
                    ) == PackageManager.PERMISSION_GRANTED,
                )
            }
            val cameraPermission = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestPermission(),
            ) { cameraGranted = it }

            LaunchedEffect(Unit) {
                if (!cameraGranted) cameraPermission.launch(Manifest.permission.CAMERA)
                when (val accountResult = safeApiCall { apiClient.getMe() }) {
                    is Result.Success -> {
                        val account = accountResult.data.takeIf { it.isSuccessful }?.body()
                        if (!account?.id.isNullOrBlank()) {
                            when (val avatarResult = safeApiCall { apiClient.getPeerAvatar(account!!.id) }) {
                                is Result.Success -> {
                                    val response = avatarResult.data
                                    if (response.isSuccessful) modelUrl = response.body()?.avatar?.modelUrl
                                    else failed = true
                                }
                                is Result.Error -> failed = true
                                is Result.Loading -> Unit
                            }
                        } else failed = true
                    }
                    is Result.Error -> {
                        Timber.w("Could not load own avatar for AR preview")
                        failed = true
                    }
                    is Result.Loading -> Unit
                }
                loading = false
                if (modelUrl.isNullOrBlank() && !failed) failed = true
            }

            Box(Modifier.fillMaxSize().background(Color.Black)) {
                when {
                    !cameraGranted -> androidx.compose.foundation.layout.Column(
                        modifier = Modifier.align(Alignment.Center).padding(horizontal = 28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text("Camera access is required to place your hologram in AR.", color = Color.White)
                        TextButton(onClick = { cameraPermission.launch(Manifest.permission.CAMERA) }) {
                            Text("Allow camera", color = Color(0xFF70D9FF))
                        }
                    }
                    loading -> CircularProgressIndicator(
                        modifier = Modifier.align(Alignment.Center),
                        color = Color(0xFF70D9FF),
                    )
                    !modelUrl.isNullOrBlank() -> AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { context ->
                            ArHologramView(context, onReady = { ready ->
                                if (!ready) runOnUiThread {
                                    Toast.makeText(this@HologramPreviewActivity, "ARCore is unavailable on this device", Toast.LENGTH_LONG).show()
                                    finish()
                                }
                            }).apply {
                                onStatus = { /* the on-screen guidance is intentionally stable */ }
                                setModelUrl(modelUrl)
                            }
                        },
                        update = { it.setModelUrl(modelUrl) },
                        onRelease = { it.dispose() },
                    )
                    else -> Text(
                        "Create a 3D avatar first to try it in your room.",
                        color = Color.White,
                        modifier = Modifier.align(Alignment.Center).padding(horizontal = 32.dp),
                    )
                }

                TextButton(
                    modifier = Modifier.align(Alignment.TopEnd).padding(top = 36.dp, end = 16.dp),
                    onClick = { finish() },
                ) { Text("Close", color = Color.White) }
                if (!loading && !modelUrl.isNullOrBlank()) {
                    Text(
                        "Tap a surface to place · pinch to resize · drag to rotate",
                        color = Color.White,
                        modifier = Modifier.align(Alignment.BottomCenter).padding(24.dp),
                    )
                }
            }
        }
    }
}
