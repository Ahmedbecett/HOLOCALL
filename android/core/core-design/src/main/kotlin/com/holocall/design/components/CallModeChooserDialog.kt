package com.holocall.design.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.holocall.design.theme.HolocallColors

/**
 * Call-mode chooser (product spec #2): every outgoing call lets the caller
 * pick Standard Video / 3D Human / AR Presence — never forced. Shared by
 * Home, Contacts and Calls history screens so the pattern is consistent.
 */
@Composable
fun CallModeChooserDialog(
    onDismiss: () -> Unit,
    onSelect: (callMode: String) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = HolocallColors.SurfaceCard,
        title = { Text("Choose call mode", color = HolocallColors.TextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                TextButton(
                    onClick = { onSelect("AUDIO") },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column {
                        Text("🎧  Voice Call", color = HolocallColors.TextPrimary)
                        Text(
                            "Microphone only — no camera needed",
                            style = MaterialTheme.typography.labelSmall,
                            color = HolocallColors.TextSecondary,
                        )
                    }
                }
                TextButton(
                    onClick = { onSelect("VIDEO") },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column {
                        Text("📹  Standard Video Call", color = HolocallColors.TextPrimary)
                        Text(
                            "Classic camera + mic call",
                            style = MaterialTheme.typography.labelSmall,
                            color = HolocallColors.TextSecondary,
                        )
                    }
                }
                TextButton(
                    onClick = { onSelect("HOLOGRAM") },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column {
                        Text("🧑‍🎤  3D Human Call", color = HolocallColors.PrimaryBlue)
                        Text(
                            "Live hologram: follows head, voice, smile",
                            style = MaterialTheme.typography.labelSmall,
                            color = HolocallColors.TextSecondary,
                        )
                    }
                }
                TextButton(
                    onClick = { onSelect("AR") },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column {
                        Text("🌆  AR Presence Call", color = HolocallColors.PrimaryPurple)
                        Text(
                            "Hologram in your real room (ARCore)",
                            style = MaterialTheme.typography.labelSmall,
                            color = HolocallColors.TextSecondary,
                        )
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = HolocallColors.TextSecondary)
            }
        },
    )
}
