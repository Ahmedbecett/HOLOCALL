@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.holocall.profile.presentation

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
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

/**
 * Avatar Creation Screen - Create your digital human.
 *
 * Steps:
 * 1. Introduction and instructions
 * 2. Photo capture/upload (front, right, left, body)
 * 3. Quality check
 * 4. Consent agreement
 * 5. Processing with status tracking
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

    var currentStep by remember { mutableIntStateOf(0) }
    var agreedToConsent by remember { mutableStateOf(false) }
    // Storage keys produced by the (upcoming) camera capture + upload flow.
    // The reconstruction API requires at least one uploaded photo.
    var uploadedPhotoKeys by remember { mutableStateOf(listOf<String>()) }
    var startError by remember { mutableStateOf<String?>(null) }

    // Navigate to customization as soon as the GLB export finishes.
    LaunchedEffect(creationState) {
        if (creationState is AvatarCreationState.Completed) {
            onCompleted()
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
                1 -> PhotoCaptureStep()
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
                            if (currentStep == 2) {
                                if (uploadedPhotoKeys.isEmpty()) {
                                    startError = "Capture and upload at least one photo first"
                                    currentStep = 2
                                } else {
                                    viewModel?.startProcessing(uploadedPhotoKeys, agreedToConsent)
                                    currentStep = 3
                                }
                            } else {
                                currentStep++
                            }
                        },
                        modifier = Modifier.width(160.dp),
                        enabled = currentStep != 2 || agreedToConsent,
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
            text = "We'll create a realistic 3D avatar of you from your photos. Your avatar will be used during calls so others can see your digital presence.",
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
private fun PhotoCaptureStep() {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = "Take Your Photos",
            style = MaterialTheme.typography.headlineSmall,
            color = HolocallColors.TextPrimary,
        )

        Spacer(modifier = Modifier.height(24.dp))

        // Photo slots
        PhotoSlot("Front View", "Take a clear photo of your face from the front")
        Spacer(modifier = Modifier.height(12.dp))
        PhotoSlot("Right Side", "Turn your head to the right")
        Spacer(modifier = Modifier.height(12.dp))
        PhotoSlot("Left Side", "Turn your head to the left")
        Spacer(modifier = Modifier.height(12.dp))
        PhotoSlot("Full Body (Optional)", "Stand straight and take a full body photo")
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PhotoSlot(title: String, description: String) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        onClick = { /* Open camera */ },
        colors = CardDefaults.cardColors(containerColor = HolocallColors.SurfaceCard),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                modifier = Modifier.size(64.dp),
                shape = MaterialTheme.shapes.small,
                color = HolocallColors.PrimaryBlue.copy(alpha = 0.15f),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Default.AddAPhoto,
                        contentDescription = null,
                        tint = HolocallColors.PrimaryBlue,
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column {
                Text(title, style = MaterialTheme.typography.bodyLarge, color = HolocallColors.TextPrimary)
                Text(description, style = MaterialTheme.typography.bodySmall, color = HolocallColors.TextSecondary)
            }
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
                    text = "Before we create your digital avatar, please confirm:",
                    style = MaterialTheme.typography.bodyMedium,
                    color = HolocallColors.TextPrimary,
                )
                Spacer(modifier = Modifier.height(12.dp))

                ConsentItem("These are photos of me")
                ConsentItem("I consent to creating my digital avatar")
                ConsentItem("I understand my avatar represents me in calls")
                ConsentItem("I can delete my avatar at any time")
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
