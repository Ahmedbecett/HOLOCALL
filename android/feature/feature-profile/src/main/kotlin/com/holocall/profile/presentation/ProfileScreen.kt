@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.holocall.profile.presentation

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.holocall.design.theme.HolocallColors

/**
 * Profile Screen - Shows user's profile, avatar, and actions.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(
    onEditProfile: () -> Unit,
    onNavigateToAvatar: () -> Unit,
    onNavigateToSettings: () -> Unit,
    onLogout: () -> Unit,
    viewModel: ProfileViewModel? = null,
) {
    val profileState by viewModel?.profileState?.collectAsState() ?: remember {
        mutableStateOf(ProfileState.Loading)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Profile", color = HolocallColors.TextPrimary) },
                actions = {
                    IconButton(onClick = onNavigateToSettings) {
                        Icon(Icons.Default.Settings, contentDescription = "Settings", tint = HolocallColors.TextPrimary)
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
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(modifier = Modifier.height(24.dp))

            when (profileState) {
                is ProfileState.Loading -> {
                    CircularProgressIndicator(color = HolocallColors.PrimaryBlue)
                }

                is ProfileState.Success -> {
                    val profile = (profileState as ProfileState.Success).data

                    // Avatar display
                    Surface(
                        modifier = Modifier.size(100.dp),
                        shape = MaterialTheme.shapes.medium,
                        color = HolocallColors.PrimaryBlue.copy(alpha = 0.2f),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Default.Person,
                                contentDescription = "Avatar",
                                modifier = Modifier.size(50.dp),
                                tint = HolocallColors.PrimaryBlue,
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    // Name
                    Text(
                        text = profile.displayName ?: profile.username,
                        style = MaterialTheme.typography.headlineSmall,
                        color = HolocallColors.TextPrimary,
                    )

                    Spacer(modifier = Modifier.height(4.dp))

                    // Username
                    Text(
                        text = "@${profile.username}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = HolocallColors.TextSecondary,
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    // Bio
                    if (profile.bio != null) {
                        Text(
                            text = profile.bio,
                            style = MaterialTheme.typography.bodyMedium,
                            color = HolocallColors.TextSecondary,
                            modifier = Modifier.padding(horizontal = 32.dp),
                        )
                    }

                    Spacer(modifier = Modifier.height(24.dp))

                    // Avatar section
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        onClick = onNavigateToAvatar,
                        colors = CardDefaults.cardColors(containerColor = HolocallColors.SurfaceCard),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Default.ViewInAr, contentDescription = null, tint = HolocallColors.PrimaryBlue)
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("3D Avatar", style = MaterialTheme.typography.bodyLarge, color = HolocallColors.TextPrimary)
                                Text(
                                    text = "Status: ${profile.avatarStatus}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = HolocallColors.TextSecondary,
                                )
                            }
                            Icon(Icons.Default.ChevronRight, contentDescription = null, tint = HolocallColors.TextSecondary)
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    // Friends count
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        colors = CardDefaults.cardColors(containerColor = HolocallColors.SurfaceCard),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Default.People, contentDescription = null, tint = HolocallColors.PrimaryBlue)
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text("${profile.friendCount}", style = MaterialTheme.typography.bodyLarge, color = HolocallColors.TextPrimary)
                                Text("Friends", style = MaterialTheme.typography.bodySmall, color = HolocallColors.TextSecondary)
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(24.dp))

                    // Actions
                    OutlinedButton(
                        onClick = onEditProfile,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                    ) {
                        Text("Edit Profile")
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Button(
                        onClick = onLogout,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = HolocallColors.Error),
                    ) {
                        Text("Logout")
                    }

                    Spacer(modifier = Modifier.height(32.dp))
                }

                is ProfileState.Error -> {
                    Text(
                        text = (profileState as ProfileState.Error).message,
                        color = HolocallColors.Error,
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Button(
                        onClick = { viewModel?.loadProfile() },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = HolocallColors.PrimaryBlue,
                        ),
                    ) {
                        Text("Retry")
                    }
                }
            }
        }
    }
}
