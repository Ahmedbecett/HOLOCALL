@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.holocall.settings.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.holocall.design.theme.HolocallColors

/**
 * Settings Screen - All application settings.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onLogout: () -> Unit,
    onDeleteAccount: () -> Unit,
    onOpenDevices: () -> Unit = {},
    onOpenBlocked: () -> Unit = {},
    onOpenPrivacyPolicy: () -> Unit = {},
    onOpenTerms: () -> Unit = {},
    onOpenHelp: () -> Unit = {},
    onOpenAbout: () -> Unit = {},
    /** Messenger-style account switcher (multi-account on this device). */
    onSwitchAccount: () -> Unit = {},
    /** Signed-in account label shown in the header, when available. */
    accountLabel: String? = null,
    accountHandle: String? = null,
    viewModel: SettingsViewModel? = null,
) {
    val settingsState by viewModel?.settingsState?.collectAsState() ?: remember {
        mutableStateOf(SettingsState())
    }
    val accountDeletion by viewModel?.accountDeletionState?.collectAsState() ?: remember {
        mutableStateOf(AccountDeletionState())
    }
    var showDeleteConfirmation by remember { mutableStateOf(false) }
    var showThemeDialog by remember { mutableStateOf(false) }
    var deleteDialogError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(accountDeletion.isComplete) {
        if (accountDeletion.isComplete) onDeleteAccount()
    }

    if (showDeleteConfirmation) {
        AlertDialog(
            onDismissRequest = { if (!accountDeletion.isDeleting) showDeleteConfirmation = false },
            title = { Text("Delete account?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("This will deactivate your account and sign you out. Some information may be retained as described in the service's Privacy Policy.")
                    (accountDeletion.error ?: deleteDialogError)?.let { message ->
                        Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                    if (accountDeletion.isDeleting) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            Spacer(modifier = Modifier.width(12.dp))
                            Text("Deleting account…")
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !accountDeletion.isDeleting,
                    onClick = {
                        if (viewModel == null) {
                            deleteDialogError = "Account deletion is unavailable right now. Please try again later."
                        } else {
                            deleteDialogError = null
                            viewModel.deleteAccount()
                        }
                    },
                ) { Text("Delete account", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(
                    enabled = !accountDeletion.isDeleting,
                    onClick = { showDeleteConfirmation = false },
                ) { Text("Cancel") }
            },
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings", color = HolocallColors.TextPrimary) },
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
                .verticalScroll(rememberScrollState()),
        ) {
            // ===== Account card: who is signed in + switch account =====
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSwitchAccount() }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(HolocallColors.PrimaryBlue.copy(alpha = 0.20f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        (accountLabel ?: accountHandle ?: "H").trimStart('@').take(1).uppercase(),
                        color = HolocallColors.PrimaryBlue,
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        accountLabel ?: "حسابي",
                        color = HolocallColors.TextPrimary,
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        accountHandle ?: "اضغط لإدارة الحسابات والتبديل بينها",
                        color = HolocallColors.TextSecondary,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Text(
                    "تبديل",
                    color = HolocallColors.PrimaryBlue,
                    style = MaterialTheme.typography.labelLarge,
                )
            }

            // ===== Appearance: System / Light / Dark (applies instantly) =====
            val appContext = androidx.compose.ui.platform.LocalContext.current.applicationContext
            val currentMode = com.holocall.design.theme.ThemePreference.mode
            SettingsSection(title = "Appearance / المظهر") {
                SettingsItem(
                    icon = Icons.Default.Brightness6,
                    title = "Theme",
                    subtitle = when (currentMode) {
                        com.holocall.design.theme.ThemeMode.SYSTEM -> "System default (follows the phone)"
                        com.holocall.design.theme.ThemeMode.LIGHT -> "Light mode"
                        com.holocall.design.theme.ThemeMode.DARK -> "Dark mode"
                    },
                    onClick = { showThemeDialog = true },
                )
            }

            // ===== Stage G: devices/sessions + blocked users =====
            SettingsSection(title = "Privacy & devices") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenDevices() }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Default.Smartphone, contentDescription = null, tint = HolocallColors.PrimaryBlue)
                    Spacer(modifier = Modifier.width(12.dp))
                    Text("Devices & sessions", color = HolocallColors.TextPrimary, modifier = Modifier.weight(1f))
                    Icon(Icons.Default.ChevronRight, contentDescription = null, tint = HolocallColors.TextSecondary)
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenBlocked() }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Default.Block, contentDescription = null, tint = HolocallColors.PrimaryBlue)
                    Spacer(modifier = Modifier.width(12.dp))
                    Text("Blocked users", color = HolocallColors.TextPrimary, modifier = Modifier.weight(1f))
                    Icon(Icons.Default.ChevronRight, contentDescription = null, tint = HolocallColors.TextSecondary)
                }
            }
            // ===== Language ("all the languages of the world") =====
            var showLangDialog by remember { mutableStateOf(false) }
            var selectedLang by remember { mutableStateOf("") }
            val context = androidx.compose.ui.platform.LocalContext.current
            LaunchedEffect(Unit) {
                selectedLang = com.holocall.common.util.LanguageManager.selected(context)
            }

            SettingsSection(title = "Language / اللغة") {
                SettingsItem(
                    icon = Icons.Default.Language,
                    title = "App language",
                    subtitle = if (selectedLang.isBlank()) "🌐 System (device language)"
                    else com.holocall.common.util.LanguageManager.SUPPORTED
                        .firstOrNull { it.first == selectedLang }?.second ?: selectedLang,
                    onClick = { showLangDialog = true },
                )
            }

            // ===== Accent, font and avatar shape (Messenger-style "make it mine") =====
            var showAccentDialog by remember { mutableStateOf(false) }
            var showFontDialog by remember { mutableStateOf(false) }
            var showAvatarDialog by remember { mutableStateOf(false) }
            val accent = com.holocall.design.theme.AppearancePreference.accent
            val fontStyle = com.holocall.design.theme.AppearancePreference.fontStyle
            val avatarShape = com.holocall.design.theme.AppearancePreference.avatarShape

            SettingsSection(title = "Style / التنسيق") {
                SettingsItem(
                    icon = Icons.Default.Palette,
                    title = "Accent colour",
                    subtitle = accent.label,
                    onClick = { showAccentDialog = true },
                )
                SettingsItem(
                    icon = Icons.Default.TextFields,
                    title = "Font",
                    subtitle = fontStyle.label,
                    onClick = { showFontDialog = true },
                )
                SettingsItem(
                    icon = Icons.Default.Face,
                    title = "Avatar shape",
                    subtitle = avatarShape.label,
                    onClick = { showAvatarDialog = true },
                )
            }

            if (showAccentDialog) {
                AlertDialog(
                    onDismissRequest = { showAccentDialog = false },
                    title = { Text("Accent colour") },
                    text = {
                        Column {
                            com.holocall.design.theme.AccentTheme.entries.forEach { option ->
                                TextButton(
                                    onClick = {
                                        com.holocall.design.theme.AppearancePreference
                                            .setAccent(appContext, option)
                                        showAccentDialog = false
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Icon(
                                        if (accent == option) Icons.Default.RadioButtonChecked
                                        else Icons.Default.RadioButtonUnchecked,
                                        contentDescription = null,
                                        tint = if (accent == option) HolocallColors.PrimaryBlue
                                        else HolocallColors.TextSecondary,
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(option.label, color = HolocallColors.TextPrimary)
                                }
                            }
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = { showAccentDialog = false }) { Text("Done") }
                    },
                )
            }

            if (showFontDialog) {
                AlertDialog(
                    onDismissRequest = { showFontDialog = false },
                    title = { Text("Font") },
                    text = {
                        Column {
                            com.holocall.design.theme.AppFontStyle.entries.forEach { option ->
                                TextButton(
                                    onClick = {
                                        com.holocall.design.theme.AppearancePreference
                                            .setFontStyle(appContext, option)
                                        showFontDialog = false
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Icon(
                                        if (fontStyle == option) Icons.Default.RadioButtonChecked
                                        else Icons.Default.RadioButtonUnchecked,
                                        contentDescription = null,
                                        tint = if (fontStyle == option) HolocallColors.PrimaryBlue
                                        else HolocallColors.TextSecondary,
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(option.label, color = HolocallColors.TextPrimary)
                                }
                            }
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = { showFontDialog = false }) { Text("Done") }
                    },
                )
            }

            if (showAvatarDialog) {
                AlertDialog(
                    onDismissRequest = { showAvatarDialog = false },
                    title = { Text("Avatar shape") },
                    text = {
                        Column {
                            com.holocall.design.theme.AvatarShape.entries.forEach { option ->
                                TextButton(
                                    onClick = {
                                        com.holocall.design.theme.AppearancePreference
                                            .setAvatarShape(appContext, option)
                                        showAvatarDialog = false
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Icon(
                                        if (avatarShape == option) Icons.Default.RadioButtonChecked
                                        else Icons.Default.RadioButtonUnchecked,
                                        contentDescription = null,
                                        tint = if (avatarShape == option) HolocallColors.PrimaryBlue
                                        else HolocallColors.TextSecondary,
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(option.label, color = HolocallColors.TextPrimary)
                                }
                            }
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = { showAvatarDialog = false }) { Text("Done") }
                    },
                )
            }

            if (showThemeDialog) {
                AlertDialog(
                    onDismissRequest = { showThemeDialog = false },
                    title = { Text("Theme") },
                    text = {
                        Column {
                            listOf(
                                com.holocall.design.theme.ThemeMode.SYSTEM to "System default — follows the phone",
                                com.holocall.design.theme.ThemeMode.LIGHT to "Light mode",
                                com.holocall.design.theme.ThemeMode.DARK to "Dark mode",
                            ).forEach { (mode, label) ->
                                TextButton(
                                    onClick = {
                                        com.holocall.design.theme.ThemePreference.setMode(appContext, mode)
                                        showThemeDialog = false
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Icon(
                                        if (currentMode == mode) Icons.Default.RadioButtonChecked
                                        else Icons.Default.RadioButtonUnchecked,
                                        contentDescription = null,
                                        tint = if (currentMode == mode) HolocallColors.PrimaryBlue
                                        else HolocallColors.TextSecondary,
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(label, color = HolocallColors.TextPrimary)
                                }
                            }
                            Text(
                                "Every screen changes immediately — no restart needed.",
                                fontSize = 11.sp,
                                color = HolocallColors.TextSecondary,
                            )
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = { showThemeDialog = false }) { Text("Done") }
                    },
                )
            }

            if (showLangDialog) {
                AlertDialog(
                    onDismissRequest = { showLangDialog = false },
                    title = { Text("App language") },
                    text = {
                        Column {
                            com.holocall.common.util.LanguageManager.SUPPORTED.forEach { (code, label) ->
                                TextButton(
                                    onClick = {
                                        com.holocall.common.util.LanguageManager.setSelected(context, code)
                                        selectedLang = code
                                        showLangDialog = false
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Icon(
                                        if (selectedLang == code) Icons.Default.RadioButtonChecked else Icons.Default.RadioButtonUnchecked,
                                        contentDescription = null,
                                        tint = if (selectedLang == code) HolocallColors.PrimaryBlue else HolocallColors.TextSecondary,
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(label, color = HolocallColors.TextPrimary)
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "Default follows your device language — restarting the app applies it fully.",
                                fontSize = 11.sp,
                                color = HolocallColors.TextSecondary,
                            )
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = { showLangDialog = false }) { Text("Done") }
                    },
                )
            }

            // Account section
            SettingsSection(title = "Account") {
                SettingsItem(
                    icon = Icons.Default.Person,
                    title = "Edit Profile",
                    onClick = { /* Navigate */ },
                )
                SettingsItem(
                    icon = Icons.Default.Lock,
                    title = "Security",
                    subtitle = "Password, 2FA",
                    onClick = { /* Navigate */ },
                )
                SettingsItem(
                    icon = Icons.Default.Shield,
                    title = "Privacy",
                    subtitle = "Visibility, data sharing",
                    onClick = { /* Navigate */ },
                )
            }

            // Avatar section
            SettingsSection(title = "Avatar") {
                SettingsItem(
                    icon = Icons.Default.ViewInAr,
                    title = "Depth engine test",
                    subtitle = "MiDaS · on-device · تحقق من خريطة العمق",
                    onClick = {
                        // A2: opens the internal proof screen (download, verify,
                        // run inference and show the real depth map).
                        val intent = android.content.Intent().setClassName(
                            context,
                            "com.holocall.app.depth.DepthDiagnosticsActivity",
                        )
                        runCatching { context.startActivity(intent) }
                    },
                )
                SettingsItem(
                    icon = Icons.Default.ViewInAr,
                    title = "3D Appearance",
                    subtitle = "Customize your hologram",
                    onClick = { /* Navigate */ },
                )
                SettingsToggleItem(
                    icon = Icons.Default.AutoAwesome,
                    title = "Auto-Start Hologram",
                    checked = settingsState.autoStartHologram,
                    onCheckedChange = { viewModel?.toggleAutoStartHologram(it) },
                )
                SettingsToggleItem(
                    icon = Icons.Default.Hd,
                    title = "High Quality Mode",
                    checked = settingsState.highQualityMode,
                    onCheckedChange = { viewModel?.toggleHighQuality(it) },
                )
            }

            // Notifications section
            SettingsSection(title = "Notifications") {
                SettingsToggleItem(
                    icon = Icons.Default.Notifications,
                    title = "Call Notifications",
                    checked = settingsState.callNotifications,
                    onCheckedChange = { viewModel?.toggleCallNotifications(it) },
                )
                SettingsToggleItem(
                    icon = Icons.Default.Message,
                    title = "Message Notifications",
                    checked = settingsState.messageNotifications,
                    onCheckedChange = { viewModel?.toggleMessageNotifications(it) },
                )
            }

            // Holographic Presence privacy (consent) — device mirror sharing
            SettingsSection(title = "Holographic Presence") {
                SettingsToggleItem(
                    icon = Icons.Default.Smartphone,
                    title = "Share Device Info in Calls",
                    checked = settingsState.shareDeviceInfoEnabled,
                    onCheckedChange = { viewModel?.toggleShareDeviceInfo(it) },
                )
            }

            // Audio section
            SettingsSection(title = "Audio") {
                SettingsItem(
                    icon = Icons.Default.VolumeUp,
                    title = "Audio Settings",
                    subtitle = "Microphone, speaker",
                    onClick = { /* Navigate */ },
                )
            }

            // General section
            SettingsSection(title = "General") {
                SettingsItem(
                    icon = Icons.Default.Language,
                    title = "Language",
                    subtitle = settingsState.language,
                    onClick = { /* Navigate */ },
                )
                SettingsItem(
                    icon = Icons.Default.Storage,
                    title = "Storage",
                    subtitle = "Manage cache",
                    onClick = { /* Navigate */ },
                )
                SettingsItem(
                    icon = Icons.Default.Devices,
                    title = "Connected Devices",
                    subtitle = "الأجهزة المسجّل دخولها بحسابك",
                    onClick = onOpenDevices,
                )
            }

            // Support section
            SettingsSection(title = "Support") {
                SettingsItem(
                    icon = Icons.Default.Help,
                    title = "Help & Support",
                    subtitle = "أسئلة شائعة وطريقة التواصل معنا",
                    onClick = onOpenHelp,
                )
                SettingsItem(
                    icon = Icons.Default.Description,
                    title = "Terms of Service",
                    subtitle = "شروط الاستخدام — الإصدار 1.0",
                    onClick = onOpenTerms,
                )
                SettingsItem(
                    icon = Icons.Default.Policy,
                    title = "Privacy Policy",
                    subtitle = "سياسة الخصوصية — الإصدار 1.0",
                    onClick = onOpenPrivacyPolicy,
                )
                SettingsItem(
                    icon = Icons.Default.Info,
                    title = "About HOLOCALL",
                    subtitle = "الإصدار ومكوّنات العرض البشري",
                    onClick = onOpenAbout,
                )
            }

            // Danger zone
            SettingsSection(title = "Danger Zone") {
                SettingsItem(
                    icon = Icons.Default.Delete,
                    title = "Delete Account",
                    titleColor = HolocallColors.Error,
                    onClick = {
                        viewModel?.resetAccountDeletionError()
                        deleteDialogError = null
                        showDeleteConfirmation = true
                    },
                )
                SettingsItem(
                    icon = Icons.Default.Logout,
                    title = "Logout",
                    titleColor = HolocallColors.Warning,
                    onClick = onLogout,
                )
            }

            Spacer(modifier = Modifier.height(32.dp))

            // Version info
            Text(
                text = "HOLOCALL v1.0.0",
                style = MaterialTheme.typography.labelSmall,
                color = HolocallColors.TextSecondary,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 32.dp),
            )
        }
    }
}

@Composable
private fun SettingsSection(
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier = Modifier.padding(vertical = 8.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = HolocallColors.PrimaryBlue,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            colors = CardDefaults.cardColors(containerColor = HolocallColors.SurfaceCard),
        ) {
            Column(content = content)
        }
    }
}

@Composable
private fun SettingsItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String? = null,
    titleColor: androidx.compose.ui.graphics.Color = HolocallColors.TextPrimary,
    onClick: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        onClick = onClick,
        colors = CardDefaults.cardColors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, tint = titleColor)
            Spacer(modifier = Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyLarge, color = titleColor)
                if (subtitle != null) {
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = HolocallColors.TextSecondary)
                }
            }
            Icon(Icons.Default.ChevronRight, contentDescription = null, tint = HolocallColors.TextSecondary)
        }
    }
}

@Composable
private fun SettingsToggleItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, tint = HolocallColors.TextPrimary)
            Spacer(modifier = Modifier.width(16.dp))
            Text(title, style = MaterialTheme.typography.bodyLarge, color = HolocallColors.TextPrimary, modifier = Modifier.weight(1f))
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = HolocallColors.PrimaryBlue,
                    checkedTrackColor = HolocallColors.PrimaryBlue.copy(alpha = 0.3f),
                ),
            )
        }
    }
}
