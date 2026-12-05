@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.holocall.profile.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.compose.ui.layout.ContentScale
import com.holocall.design.components.HoloBrandMark
import com.holocall.design.theme.HolocallColors

@Composable
fun AvatarPreviewScreen(
    onBack: () -> Unit,
    onCreateAvatar: () -> Unit,
    onCustomizeAvatar: () -> Unit,
    onPreviewInAr: () -> Unit = {},
    viewModel: AvatarPreviewViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("3D Avatar", color = HolocallColors.TextPrimary) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = HolocallColors.TextPrimary)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = HolocallColors.PrimaryBackground),
            )
        },
        containerColor = HolocallColors.PrimaryBackground,
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 18.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(26.dp))
                    .background(
                        Brush.verticalGradient(
                            listOf(Color(0xFF08142C), Color(0xFF111A42), Color(0xFF080D20)),
                        ),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                when (val current = state) {
                    is AvatarPreviewState.Ready -> {
                        if (!current.previewUrl.isNullOrBlank()) {
                            coil.compose.AsyncImage(
                                model = current.previewUrl,
                                contentDescription = "${current.displayName} 3D avatar preview",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 28.dp),
                            )
                        } else {
                            HoloBrandMark(Modifier.size(136.dp))
                        }
                        Text(
                            current.displayName,
                            color = Color.White,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.align(Alignment.TopCenter).padding(top = 18.dp),
                        )
                        Surface(
                            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp),
                            shape = RoundedCornerShape(22.dp),
                            color = HolocallColors.PrimaryBackground.copy(alpha = 0.78f),
                            border = androidx.compose.foundation.BorderStroke(1.dp, HolocallColors.PrimaryBlue.copy(alpha = 0.55f)),
                        ) {
                            Text("3D PRESENCE", color = Color(0xFF8EDBFF), style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp))
                        }
                    }
                    AvatarPreviewState.Loading -> {
                        HoloBrandMark(Modifier.size(104.dp))
                        CircularProgressIndicator(
                            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 22.dp).size(22.dp),
                            color = HolocallColors.PrimaryBlue,
                            strokeWidth = 2.dp,
                        )
                    }
                    AvatarPreviewState.Empty -> {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            HoloBrandMark(Modifier.size(104.dp))
                            Spacer(Modifier.height(16.dp))
                            Text("Your 3D presence starts here", color = Color.White, style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "Create an avatar to appear in hologram calls.",
                                color = HolocallColors.TextSecondary,
                                textAlign = TextAlign.Center,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(horizontal = 24.dp),
                            )
                        }
                    }
                    is AvatarPreviewState.Processing -> {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            HoloBrandMark(Modifier.size(104.dp))
                            Spacer(Modifier.height(16.dp))
                            CircularProgressIndicator(color = HolocallColors.PrimaryBlue, strokeWidth = 2.dp)
                            Spacer(Modifier.height(12.dp))
                            Text("Preparing your avatar", color = Color.White, style = MaterialTheme.typography.titleMedium)
                            Text(current.status.lowercase().replace('_', ' '), color = HolocallColors.TextSecondary)
                        }
                    }
                    is AvatarPreviewState.Error -> {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                            Icon(Icons.Default.ViewInAr, null, tint = HolocallColors.PrimaryBlue, modifier = Modifier.size(52.dp))
                            Spacer(Modifier.height(12.dp))
                            Text(current.message, color = HolocallColors.TextSecondary, textAlign = TextAlign.Center)
                            Spacer(Modifier.height(12.dp))
                            Button(onClick = { viewModel.load() }, colors = ButtonDefaults.buttonColors(containerColor = HolocallColors.SurfaceCard)) {
                                Icon(Icons.Default.Refresh, null)
                                Spacer(Modifier.size(6.dp))
                                Text("Retry")
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(18.dp))
            Text(
                when (state) {
                    is AvatarPreviewState.Ready -> "Your 3D presence"
                    AvatarPreviewState.Empty -> "Make it yours"
                    is AvatarPreviewState.Processing -> "Almost there"
                    is AvatarPreviewState.Error -> "Avatar unavailable"
                    AvatarPreviewState.Loading -> "Loading your avatar…"
                },
                color = HolocallColors.TextPrimary,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                when (state) {
                    is AvatarPreviewState.Ready -> "Your avatar is ready to use in 3D calls."
                    AvatarPreviewState.Empty -> "Create your digital human for 3D calls."
                    is AvatarPreviewState.Processing -> "We'll show it here when processing is complete."
                    is AvatarPreviewState.Error -> "Check your connection, then try again."
                    AvatarPreviewState.Loading -> ""
                },
                color = HolocallColors.TextSecondary,
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(16.dp))

            when (state) {
                is AvatarPreviewState.Ready -> {
                    AvatarActionButton("Try your hologram in AR", onPreviewInAr)
                    Spacer(Modifier.height(10.dp))
                    AvatarActionButton("Customize avatar", onCustomizeAvatar)
                }
                AvatarPreviewState.Empty -> AvatarActionButton("Create 3D avatar", onCreateAvatar)
                is AvatarPreviewState.Processing -> Unit
                is AvatarPreviewState.Error -> AvatarActionButton("Try again", viewModel::load)
                AvatarPreviewState.Loading -> Unit
            }
        }
    }
}

@Composable
private fun AvatarActionButton(label: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().height(52.dp),
        shape = RoundedCornerShape(27.dp),
        colors = ButtonDefaults.buttonColors(containerColor = HolocallColors.PrimaryBlue),
    ) {
        Text(label, fontWeight = FontWeight.Bold, color = Color.White)
    }
}
