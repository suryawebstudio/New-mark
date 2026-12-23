package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SettingsVoice
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.AiConnectionStatus
import com.example.core.AiModelOption
import com.example.core.AssistantSettings
import com.example.core.DeviceCapabilities
import com.example.core.LanguageMode
import com.example.ui.theme.AetherEmerald
import com.example.ui.theme.AetherRose

@Composable
fun SettingsScreen(
    settings: AssistantSettings,
    capabilities: DeviceCapabilities,
    connectionStatus: AiConnectionStatus,
    onLanguageChange: (LanguageMode) -> Unit,
    onContinuousChange: (Boolean) -> Unit,
    onWakePhraseChange: (Boolean) -> Unit,
    onTtsChange: (Boolean) -> Unit,
    onSpeechRateChange: (Float) -> Unit,
    onConfirmSensitiveChange: (Boolean) -> Unit,
    onModelChange: (AiModelOption) -> Unit,
    onForegroundServiceChange: (Boolean) -> Unit,
    onTestGeminiConnection: () -> Unit,
    onResetConversation: () -> Unit,
    onRequestMic: () -> Unit,
    onRequestContacts: () -> Unit,
    onRequestCallPhone: () -> Unit,
    onRequestNotifications: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onOpenNotificationListenerSettings: () -> Unit,
    onOpenWriteSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = "Settings",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground
            )

            // 1. Gemini AI Engine Configuration (Firebase AI Logic — zero embedded API key)
            SettingsSectionCard(
                title = "GEMINI AI ENGINE",
                icon = Icons.Rounded.AutoAwesome
            ) {
                Text(
                    text = "Powered securely by Firebase AI Logic with App Check attestation. No Gemini API key is stored in this APK.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(10.dp))

                AiModelOption.entries.forEach { option ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = settings.preferredModel == option,
                            onClick = { onModelChange(option) }
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = option.label,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = option.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = onTestGeminiConnection,
                        enabled = connectionStatus !is AiConnectionStatus.Testing,
                        modifier = Modifier.testTag("test_gemini_connection_button")
                    ) {
                        if (connectionStatus is AiConnectionStatus.Testing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                        }
                        Text("Test Connection")
                    }
                    OutlinedButton(onClick = onResetConversation) {
                        Text("Reset Memory")
                    }
                }

                when (connectionStatus) {
                    is AiConnectionStatus.Connected -> {
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = "Connected",
                                tint = AetherEmerald,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "${connectionStatus.modelUsed} • ${connectionStatus.latencyMs}ms • \"${connectionStatus.reply}\"",
                                style = MaterialTheme.typography.bodySmall,
                                color = AetherEmerald
                            )
                        }
                    }
                    is AiConnectionStatus.Failed -> {
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.ErrorOutline,
                                contentDescription = "Error",
                                tint = AetherRose,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = connectionStatus.error,
                                style = MaterialTheme.typography.bodySmall,
                                color = AetherRose
                            )
                        }
                    }
                    else -> Unit
                }
            }

            // 2. Permissions & Device Control Center
            SettingsSectionCard(
                title = "PERMISSIONS & AUTOMATION",
                icon = Icons.Rounded.Security
            ) {
                PermissionRow(
                    title = "Microphone",
                    detail = "Real-time voice commands",
                    granted = capabilities.micGranted,
                    actionLabel = "Grant",
                    onAction = onRequestMic
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                PermissionRow(
                    title = "Screen Operator (Accessibility)",
                    detail = "Read screens, tap buttons, enter text, scroll & lock screen",
                    granted = capabilities.accessibilityConnected,
                    actionLabel = "Enable",
                    onAction = onOpenAccessibilitySettings
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                PermissionRow(
                    title = "Notification Reader",
                    detail = "Read active notifications on request",
                    granted = capabilities.notificationListenerConnected,
                    actionLabel = "Enable",
                    onAction = onOpenNotificationListenerSettings
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                PermissionRow(
                    title = "Modify System Settings",
                    detail = "Change screen brightness directly",
                    granted = capabilities.writeSettingsGranted,
                    actionLabel = "Allow",
                    onAction = onOpenWriteSettings
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                PermissionRow(
                    title = "Contacts",
                    detail = "Search & call contacts by name",
                    granted = capabilities.contactsGranted,
                    actionLabel = "Grant",
                    onAction = onRequestContacts
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                PermissionRow(
                    title = "Direct Calling",
                    detail = "Place confirmed calls without extra dialer tap",
                    granted = capabilities.callPhoneGranted,
                    actionLabel = "Grant",
                    onAction = onRequestCallPhone
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                PermissionRow(
                    title = "Notifications",
                    detail = "Show active voice session indicator",
                    granted = capabilities.notificationsPermissionGranted,
                    actionLabel = "Grant",
                    onAction = onRequestNotifications
                )
            }

            // 3. Voice, Language & Safety
            SettingsSectionCard(
                title = "VOICE & SAFETY",
                icon = Icons.Rounded.SettingsVoice
            ) {
                Text(
                    text = "Language Mode",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LanguageMode.entries.forEach { mode ->
                        FilterChip(
                            selected = settings.languageMode == mode,
                            onClick = { onLanguageChange(mode) },
                            label = { Text(mode.displayName) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.primary
                            )
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                ToggleRow(
                    title = "Continuous Listening",
                    subtitle = "Automatically resume listening after Aether finishes speaking",
                    checked = settings.continuousListening,
                    onCheckedChange = onContinuousChange
                )
                ToggleRow(
                    title = "Wake Phrase (\"Hey Aether\")",
                    subtitle = "Filter spoken input until \"Hey Aether\" is detected",
                    checked = settings.wakePhraseEnabled,
                    onCheckedChange = onWakePhraseChange
                )
                ToggleRow(
                    title = "Spoken Replies (TTS)",
                    subtitle = "Read responses aloud in English or Hindi",
                    checked = settings.ttsEnabled,
                    onCheckedChange = onTtsChange
                )

                Text(
                    text = "Speech Rate: ${String.format("%.2fx", settings.ttsSpeechRate)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp)
                )
                Slider(
                    value = settings.ttsSpeechRate,
                    onValueChange = onSpeechRateChange,
                    valueRange = 0.7f..1.6f
                )

                ToggleRow(
                    title = "Active Session Notification",
                    subtitle = "Keep a visible foreground notification while listening",
                    checked = settings.foregroundServiceEnabled,
                    onCheckedChange = onForegroundServiceChange
                )
                ToggleRow(
                    title = "Confirm Sensitive Actions",
                    subtitle = "Ask before calls, WhatsApp/SMS drafts, or locking screen",
                    checked = settings.confirmSensitiveActions,
                    onCheckedChange = onConfirmSensitiveChange
                )
            }

            Spacer(modifier = Modifier.height(20.dp))
        }
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    content: @Composable () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            content()
        }
    }
}

@Composable
private fun PermissionRow(
    title: String,
    detail: String,
    granted: Boolean,
    actionLabel: String,
    onAction: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.width(6.dp))
                Icon(
                    imageVector = if (granted) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                    contentDescription = if (granted) "Granted" else "Not granted",
                    tint = if (granted) AetherEmerald else AetherRose,
                    modifier = Modifier.size(15.dp)
                )
            }
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (!granted) {
            TextButton(onClick = onAction) {
                Text(actionLabel)
                Spacer(modifier = Modifier.width(4.dp))
                Icon(
                    imageVector = Icons.Rounded.OpenInNew,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp)
                )
            }
        } else {
            Text(
                text = "ACTIVE",
                style = MaterialTheme.typography.labelSmall,
                color = AetherEmerald,
                modifier = Modifier.padding(end = 8.dp)
            )
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
