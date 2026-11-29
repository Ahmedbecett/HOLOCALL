@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.holocall.profile.presentation

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.holocall.design.theme.HolocallColors
import com.holocall.design.theme.HolocallPrimaryButton

/**
 * Avatar customization screen:
 *  1. Clothing & appearance (اختيار الملابس والمظهر)
 *  2. Standing pose (وضعية الوقوف)
 *  3. Background scene (الخلفية)
 *
 * Every change is persisted via PATCH /avatars/me/customization.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AvatarCustomizationScreen(
    onBack: () -> Unit,
    viewModel: AvatarCustomizationViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()
    val outfit by viewModel.outfit.collectAsState()
    val appearance by viewModel.appearance.collectAsState()
    val pose by viewModel.pose.collectAsState()
    val background by viewModel.background.collectAsState()

    // AI look-description input ("Describe Your Look" card).
    var lookDescription by remember { mutableStateOf("") }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Customize Avatar", color = HolocallColors.TextPrimary) },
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
            val error = (state as? AvatarCustomizationState.Error)?.message
            if (error != null) {
                Text(
                    text = error,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(modifier = Modifier.height(12.dp))
            }

            // AI: describe your look in words (any language) — Gemini turns it
            // into outfit/appearance/pose/background presets automatically.
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                colors = CardDefaults.cardColors(containerColor = HolocallColors.SurfaceCard),
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("Describe Your Look (AI)", style = MaterialTheme.typography.titleMedium, color = HolocallColors.PrimaryBlue)
                    Text(
                        "مثال: شعري أسود مجعد وألبس جاكيت جلد أسود",
                        style = MaterialTheme.typography.bodySmall,
                        color = HolocallColors.TextSecondary,
                    )
                    Spacer(modifier = Modifier.height(10.dp))

                    OutlinedTextField(
                        value = lookDescription,
                        onValueChange = { lookDescription = it },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("Describe your hair, clothing, style...", color = HolocallColors.TextSecondary) },
                        minLines = 2,
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    HolocallPrimaryButton(
                        text = "Apply with AI",
                        onClick = { viewModel.applyFromDescription(lookDescription) },
                        enabled = lookDescription.trim().length >= 3 && state !is AvatarCustomizationState.Loading,
                        isLoading = state is AvatarCustomizationState.Loading,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            CustomizationSection(
                title = "Clothing",
                subtitle = "Choose the outfit your avatar wears during calls",
            ) {
                OptionRow(
                    label = "Style",
                    options = listOf("CASUAL", "FORMAL", "SPORT", "TRADITIONAL", "TECHWEAR"),
                    selected = outfit.style,
                ) { style ->
                    viewModel.setOutfitStyle(style)
                }

                OptionRow(
                    label = "Shoes",
                    options = listOf("SNEAKERS", "SHOES", "BOOTS", "SANDALS"),
                    selected = outfit.shoes,
                ) { shoes ->
                    viewModel.setOutfitShoes(shoes)
                }

                OptionRow(
                    label = "Accessory",
                    options = listOf("NONE", "GLASSES", "HAT", "HEADPHONES"),
                    selected = outfit.accessory,
                ) { accessory ->
                    viewModel.setOutfitAccessory(accessory)
                }
            }

            CustomizationSection(
                title = "Appearance",
                subtitle = "Hair, eyes and body build of your digital human",
            ) {
                OptionRow(
                    label = "Hair style",
                    options = listOf("SHORT", "MEDIUM", "LONG", "CURLY", "BALD"),
                    selected = appearance.hairStyle,
                ) { hairStyle ->
                    viewModel.setHairStyle(hairStyle)
                }

                OptionRow(
                    label = "Body build",
                    options = listOf("BUILD_SLIM", "BUILD_AVERAGE", "BUILD_ATHLETIC"),
                    selected = appearance.bodyBuild,
                ) { bodyBuild ->
                    viewModel.setBodyBuild(bodyBuild)
                }
            }

            CustomizationSection(
                title = "Standing Pose",
                subtitle = "How your avatar stands when you answer a call",
            ) {
                OptionRow(
                    label = "Pose",
                    options = listOf("RELAXED", "CONFIDENT", "FRIENDLY", "ATTENTIVE", "CELEBRATION"),
                    selected = pose.style,
                ) { style ->
                    viewModel.setPoseStyle(style)
                }

                OptionRow(
                    label = "Facing",
                    options = listOf("0", "15", "30", "45", "90", "180"),
                    selected = pose.facingAngle?.toString(),
                ) { angle ->
                    viewModel.setFacingAngle(angle.toIntOrNull() ?: 0)
                }
            }

            CustomizationSection(
                title = "Background",
                subtitle = "The scene behind your avatar during HOLOCALL calls",
            ) {
                OptionRow(
                    label = "Scene",
                    options = listOf("STUDIO", "GRADIENT", "OFFICE", "OUTDOOR", "NEBULA", "SUNSET"),
                    selected = background.scene,
                ) { scene ->
                    viewModel.setScene(scene)
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            HolocallPrimaryButton(
                text = "Done",
                onClick = onBack,
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
private fun CustomizationSection(
    title: String,
    subtitle: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        colors = CardDefaults.cardColors(containerColor = HolocallColors.SurfaceCard),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = HolocallColors.TextPrimary)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = HolocallColors.TextSecondary)
            Spacer(modifier = Modifier.height(12.dp))
            content()
        }
    }
}

@Composable
private fun OptionRow(
    label: String,
    options: List<String>,
    selected: String?,
    onSelect: (String) -> Unit,
) {
    Column(modifier = Modifier.padding(vertical = 6.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = HolocallColors.TextPrimary)
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            options.forEach { option ->
                val isSelected = selected == option
                FilterChip(
                    selected = isSelected,
                    onClick = { onSelect(option) },
                    label = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (isSelected) {
                                Icon(
                                    Icons.Default.CheckCircle,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp),
                                    tint = HolocallColors.PrimaryBlue,
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                            }
                            Text(option.lowercase().replace('_', ' '))
                        }
                    },
                )
            }
        }
    }
}
