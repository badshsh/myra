package com.example.onboarding

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.TipsAndUpdates
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.presentation.components.MyraFloatingButton
import com.example.presentation.components.MyraFloatingOutlinedButton
import com.example.presentation.components.MyraGlassCard
import com.example.presentation.components.StatusBadgePill
import com.example.ui.theme.myraColors

@Composable
internal fun StepMicPermission(
    granted: Boolean,
    onRequest: () -> Unit,
    onOpenAppSettings: () -> Unit
) {
    val myra = MaterialTheme.myraColors
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(Icons.Rounded.Mic, contentDescription = null, tint = myra.accentPrimary, modifier = Modifier.size(36.dp))
        Text("Microphone Permission", style = MaterialTheme.typography.headlineLarge)
        Text(
            text = "Required for real-time two-way conversations, voice commands, and reminders.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        MyraGlassCard(modifier = Modifier.fillMaxWidth(), highlighted = granted) {
            StatusBadgePill(
                label = if (granted) "MICROPHONE GRANTED" else "NEEDED FOR VOICE MODE",
                accentColor = if (granted) myra.success else myra.accentPrimary
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "MYRA streams microphone audio strictly while an active Voice session is running. Mute or stop anytime.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (!granted) {
                Spacer(modifier = Modifier.height(12.dp))
                MyraFloatingButton(
                    text = "Allow Microphone Access",
                    onClick = onRequest,
                    containerColor = myra.accentPrimary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("request_mic_permission_button")
                )
                Spacer(modifier = Modifier.height(8.dp))
                MyraFloatingOutlinedButton(
                    text = "Open Android App Settings",
                    onClick = onOpenAppSettings,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
internal fun StepNotifPermission(
    granted: Boolean,
    onRequest: () -> Unit
) {
    val myra = MaterialTheme.myraColors
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(Icons.Rounded.Notifications, contentDescription = null, tint = myra.accentPrimary, modifier = Modifier.size(36.dp))
        Text("Notifications (Optional)", style = MaterialTheme.typography.headlineLarge)
        Text(
            text = "Used to deliver ringing alarms, scheduled reminders, automation alerts, and background voice controls.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        MyraGlassCard(modifier = Modifier.fillMaxWidth(), highlighted = granted) {
            StatusBadgePill(
                label = if (granted) "NOTIFICATIONS ENABLED" else "OPTIONAL · RECOMMENDED",
                accentColor = if (granted) myra.success else myra.accentSecondary
            )
            Spacer(modifier = Modifier.height(10.dp))
            if (!granted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                MyraFloatingButton(
                    text = "Enable Notifications",
                    onClick = onRequest,
                    containerColor = myra.accentPrimary,
                    modifier = Modifier.fillMaxWidth()
                )
            } else {
                Text("Notification alerts are active on this device.", style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
internal fun StepDeviceAndAlarmPermissions(
    bluetoothGranted: Boolean,
    exactAlarmsGranted: Boolean,
    deviceAdminGranted: Boolean,
    dndAccessGranted: Boolean,
    locationGranted: Boolean = false,
    onRequestBluetooth: () -> Unit,
    onOpenExactAlarmSettings: () -> Unit,
    onActivateDeviceAdmin: () -> Unit,
    onOpenDndSettings: () -> Unit,
    onRequestLocation: () -> Unit = {}
) {
    val myra = MaterialTheme.myraColors
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(Icons.Rounded.Bluetooth, contentDescription = null, tint = myra.accentSecondary, modifier = Modifier.size(36.dp))
        Text("Device & Admin Access", style = MaterialTheme.typography.headlineLarge)
        Text(
            text = "Optional permissions so MYRA Voice Mode can lock your screen, toggle Do Not Disturb, inspect Bluetooth, and schedule exact alarms.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        MyraGlassCard(modifier = Modifier.fillMaxWidth(), highlighted = deviceAdminGranted) {
            StatusBadgePill(
                label = if (deviceAdminGranted) "DEVICE ADMIN ACTIVE" else "OPTIONAL · VOICE SCREEN LOCK",
                accentColor = if (deviceAdminGranted) myra.success else myra.accentSecondary
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                "Grants Device Administrator permission so MYRA can lock your screen when you say \"Lock my phone\" in Voice Mode.",
                style = MaterialTheme.typography.bodyMedium
            )
            if (!deviceAdminGranted) {
                Spacer(modifier = Modifier.height(8.dp))
                MyraFloatingButton(
                    text = "Activate Device Admin (Screen Lock)",
                    onClick = onActivateDeviceAdmin,
                    containerColor = myra.accentPrimary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("onboarding_device_admin_button")
                )
            }
        }
        MyraGlassCard(modifier = Modifier.fillMaxWidth(), highlighted = dndAccessGranted) {
            StatusBadgePill(
                label = if (dndAccessGranted) "DND ACCESS GRANTED" else "OPTIONAL · SILENT & DND",
                accentColor = if (dndAccessGranted) myra.success else myra.warning
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                "Lets MYRA turn Do Not Disturb or Silent Mode on/off directly by voice.",
                style = MaterialTheme.typography.bodyMedium
            )
            if (!dndAccessGranted) {
                Spacer(modifier = Modifier.height(8.dp))
                MyraFloatingOutlinedButton(
                    text = "Allow Do Not Disturb Access",
                    onClick = onOpenDndSettings,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
        MyraGlassCard(modifier = Modifier.fillMaxWidth(), highlighted = bluetoothGranted) {
            StatusBadgePill(
                label = if (bluetoothGranted) "BLUETOOTH GRANTED" else "OPTIONAL · NEARBY DEVICES",
                accentColor = if (bluetoothGranted) myra.success else myra.warning
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text("Allows checking Bluetooth state and detecting headset events.", style = MaterialTheme.typography.bodyMedium)
            if (!bluetoothGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Spacer(modifier = Modifier.height(8.dp))
                MyraFloatingButton(
                    text = "Allow Nearby Devices (Bluetooth)",
                    onClick = onRequestBluetooth,
                    containerColor = myra.accentPrimary,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
        MyraGlassCard(modifier = Modifier.fillMaxWidth(), highlighted = exactAlarmsGranted) {
            StatusBadgePill(
                label = if (exactAlarmsGranted) "EXACT ALARMS READY" else "STANDARD ALARM TIMING",
                accentColor = if (exactAlarmsGranted) myra.success else myra.accentSecondary
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text("Allows voice alarms and timers to trigger at the exact requested time.", style = MaterialTheme.typography.bodyMedium)
            if (!exactAlarmsGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Spacer(modifier = Modifier.height(8.dp))
                MyraFloatingOutlinedButton(
                    text = "Grant Exact Alarms in Settings",
                    onClick = onOpenExactAlarmSettings,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
        MyraGlassCard(modifier = Modifier.fillMaxWidth(), highlighted = locationGranted) {
            StatusBadgePill(
                label = if (locationGranted) "LOCATION GRANTED" else "OPTIONAL · GPS & NAVIGATION",
                accentColor = if (locationGranted) myra.success else myra.accentSecondary
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                "Lets MYRA determine nearby places and start accurate turn-by-turn Maps navigation.",
                style = MaterialTheme.typography.bodyMedium
            )
            if (!locationGranted) {
                Spacer(modifier = Modifier.height(8.dp))
                MyraFloatingButton(
                    text = "Allow Location (GPS)",
                    onClick = onRequestLocation,
                    containerColor = myra.accentPrimary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("onboarding_location_button")
                )
            }
        }
    }
}

@Composable
internal fun StepSpecialAccessAndBackground(
    defaultAssistantGranted: Boolean,
    accessibilityGranted: Boolean,
    writeSettingsGranted: Boolean,
    allFilesGranted: Boolean,
    batteryUnrestricted: Boolean,
    backgroundOptIn: Boolean,
    onBackgroundOptInChange: (Boolean) -> Unit,
    onSetDefaultAssistant: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onOpenAppInfoForRestricted: () -> Unit = {},
    onOpenWriteSettings: () -> Unit,
    onOpenAllFilesAccess: () -> Unit,
    onOpenBatterySettings: () -> Unit
) {
    val myra = MaterialTheme.myraColors
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(Icons.Rounded.BatteryChargingFull, contentDescription = null, tint = myra.success, modifier = Modifier.size(36.dp))
        Text("Assistant & Special Access", style = MaterialTheme.typography.headlineLarge)
        Text(
            text = "Set MYRA as your Default Digital Assistant for Home long-press, plus optional screen analysis and background listening.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        MyraGlassCard(modifier = Modifier.fillMaxWidth(), highlighted = defaultAssistantGranted) {
            StatusBadgePill(
                label = if (defaultAssistantGranted) "DEFAULT ASSISTANT ACTIVE" else "RECOMMENDED · HOME LONG-PRESS",
                accentColor = if (defaultAssistantGranted) myra.success else myra.accentSecondary
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Make MYRA your phone's Default Digital Assistant so long-pressing the Home button launches MYRA Live Voice from anywhere.",
                style = MaterialTheme.typography.bodyMedium
            )
            if (!defaultAssistantGranted) {
                Spacer(modifier = Modifier.height(8.dp))
                MyraFloatingButton(
                    text = "Set MYRA as Default Assistant",
                    onClick = onSetDefaultAssistant,
                    containerColor = myra.accentPrimary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("onboarding_default_assistant_button")
                )
            }
        }
        MyraGlassCard(modifier = Modifier.fillMaxWidth(), highlighted = backgroundOptIn) {
            OnboardingToggleRow(
                title = "Background Voice Service",
                subtitle = "Keep MYRA Live active via a visible microphone notification when switching apps",
                checked = backgroundOptIn,
                onCheckedChange = onBackgroundOptInChange
            )
        }
        MyraGlassCard(modifier = Modifier.fillMaxWidth(), highlighted = accessibilityGranted) {
            StatusBadgePill(
                label = if (accessibilityGranted) "ACCESSIBILITY ACTIVE" else "OPTIONAL · SCREEN & AUTOMATION",
                accentColor = if (accessibilityGranted) myra.success else myra.accentSecondary
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Enables MYRA Screen Analysis and automatic Facebook post likes/comments. On Android 13+, if greyed out, open App Info -> 3-dot menu -> Allow restricted settings first.",
                style = MaterialTheme.typography.bodyMedium
            )
            if (!accessibilityGranted) {
                Spacer(modifier = Modifier.height(8.dp))
                MyraFloatingOutlinedButton(
                    text = "Enable Accessibility Service",
                    onClick = onOpenAccessibilitySettings,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(6.dp))
                MyraFloatingOutlinedButton(
                    text = "Open App Info (Restricted Settings)",
                    onClick = onOpenAppInfoForRestricted,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
        MyraGlassCard(modifier = Modifier.fillMaxWidth()) {
            StatusBadgePill(
                label = if (writeSettingsGranted) "BRIGHTNESS CONTROL READY" else "OPTIONAL · WRITE SETTINGS",
                accentColor = if (writeSettingsGranted) myra.success else myra.accentSecondary
            )
            Spacer(modifier = Modifier.height(6.dp))
            if (!writeSettingsGranted) {
                MyraFloatingOutlinedButton(
                    text = "Allow Modify System Settings (Brightness)",
                    onClick = onOpenWriteSettings,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            StatusBadgePill(
                label = if (allFilesGranted) "ALL FILES ACCESS GRANTED" else "OPTIONAL · FILES & STORAGE",
                accentColor = if (allFilesGranted) myra.success else myra.accentSecondary
            )
            if (!allFilesGranted) {
                Spacer(modifier = Modifier.height(6.dp))
                MyraFloatingOutlinedButton(
                    text = "Allow All Files Access",
                    onClick = onOpenAllFilesAccess,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            StatusBadgePill(
                label = if (batteryUnrestricted) "BATTERY UNRESTRICTED" else "OPTIONAL · BATTERY OPTIMIZATION",
                accentColor = if (batteryUnrestricted) myra.success else myra.warning
            )
            if (!batteryUnrestricted) {
                Spacer(modifier = Modifier.height(6.dp))
                MyraFloatingOutlinedButton(
                    text = "Allow Unrestricted Battery",
                    onClick = onOpenBatterySettings,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
internal fun StepPrivacyPreferences(
    saveTranscripts: Boolean,
    wakePhraseEnabled: Boolean,
    onSaveTranscriptsChange: (Boolean) -> Unit,
    onWakePhraseChange: (Boolean) -> Unit
) {
    val myra = MaterialTheme.myraColors
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(Icons.Rounded.Lock, contentDescription = null, tint = myra.accentPrimary, modifier = Modifier.size(36.dp))
        Text("Privacy Preferences", style = MaterialTheme.typography.headlineLarge)
        Text(
            text = "Control how your voice transcripts and wake-phrase responsiveness work.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        MyraGlassCard(modifier = Modifier.fillMaxWidth(), highlighted = true) {
            OnboardingToggleRow(
                title = "Archive Voice Transcripts",
                subtitle = "Save ended voice sessions into your private encrypted Firestore Chat History",
                checked = saveTranscripts,
                onCheckedChange = onSaveTranscriptsChange
            )
            OnboardingToggleRow(
                title = "Wake-Phrase Responsiveness",
                subtitle = "Allow 'Hey MYRA' greeting acknowledgment during active live voice sessions",
                checked = wakePhraseEnabled,
                onCheckedChange = onWakePhraseChange
            )
        }
    }
}

@Composable
internal fun StepTipsVoiceAndDevice() {
    val myra = MaterialTheme.myraColors
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(Icons.Rounded.TipsAndUpdates, contentDescription = null, tint = myra.accentSecondary, modifier = Modifier.size(36.dp))
        Text("Voice-Only Device Control", style = MaterialTheme.typography.headlineLarge)
        Text(
            text = "Device controls run strictly through Voice Mode — there are no cluttered device-control buttons in the UI.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        MyraGlassCard(modifier = Modifier.fillMaxWidth(), highlighted = true) {
            Text(
                text = "• \"Lock my phone\" (via Device Admin)\n" +
                    "• \"Like this Facebook post\" / \"Comment 'Nice!' on this post\"\n" +
                    "• \"Turn on Do Not Disturb\" / \"Turn off flashlight\"\n" +
                    "• \"Turn Wi-Fi off\" / \"Volume up\" / \"Pause music\"\n" +
                    "• \"Open YouTube\" or \"What is my battery level?\"",
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
}

@Composable
internal fun StepTipsRemindersAndAutomation() {
    val myra = MaterialTheme.myraColors
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = myra.accentPrimary, modifier = Modifier.size(36.dp))
        Text("Reminders, Alarms & Automations", style = MaterialTheme.typography.headlineLarge)
        Text(
            text = "Everything is managed directly by talking to MYRA in Voice Mode — zero cluttered dashboards.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        MyraGlassCard(modifier = Modifier.fillMaxWidth(), highlighted = true) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.Alarm, contentDescription = null, tint = myra.accentSecondary)
                Text("Speak naturally to schedule & automate:", style = MaterialTheme.typography.titleMedium)
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "• \"Remind me to take medicine every day at 9 PM\"\n" +
                    "• \"Set an alarm for 6:30 AM\"\n" +
                    "• \"Start a 10 minute timer\"\n" +
                    "• \"Every morning at 7 AM, tell me today's date\"\n" +
                    "• \"When my battery drops below 20%, warn me\"",
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
}

@Composable
internal fun StepReviewAllSettings(state: OnboardingUiState) {
    val myra = MaterialTheme.myraColors
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(Icons.Rounded.Checklist, contentDescription = null, tint = myra.accentPrimary, modifier = Modifier.size(36.dp))
        Text("Review Configuration", style = MaterialTheme.typography.headlineLarge)
        Text(
            text = "Check your personalization and system status before entering MYRA.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        MyraGlassCard(modifier = Modifier.fillMaxWidth(), highlighted = true) {
            SummaryRow("Display Name", state.displayName.ifBlank { "MYRA Explorer" })
            SummaryRow("Voice Language", state.preferredLanguage)
            SummaryRow("Active Voice", "${state.selectedVoice.displayName} (${state.selectedVoiceCategory.label.removeSuffix(" Voices")})")
            SummaryRow("Personality Mode", "${state.selectedPersonalityMode.displayName} · ${state.selectedPersonalityMode.communicationStyle}")
            SummaryRow("Text Model", com.example.domain.model.ModelCatalog.displayLabelForModel(state.textModelId))
            SummaryRow("Live Voice Model", com.example.domain.model.ModelCatalog.displayLabelForModel(state.voiceModelId))
            SummaryRow("Microphone", if (state.micGranted) "Granted" else "Ask on Voice Tab")
            SummaryRow("Background Service", if (state.backgroundListeningOptIn) "Opted In" else "Off")
        }
    }
}

@Composable
internal fun StepFinalConfirmation(state: OnboardingUiState) {
    val myra = MaterialTheme.myraColors
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(Icons.Rounded.Verified, contentDescription = null, tint = myra.success, modifier = Modifier.size(40.dp))
        Text("MYRA Is Ready", style = MaterialTheme.typography.headlineLarge)
        Text(
            text = "Your personalized voice companion is calibrated. Tap below to enter MYRA Voice Assistant.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        MyraGlassCard(modifier = Modifier.fillMaxWidth(), highlighted = true) {
            StatusBadgePill(label = "16 / 16 STEPS COMPLETE", accentColor = myra.success)
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "Voice: ${state.selectedVoice.displayName} · ${state.preferredLanguage}\n" +
                    "Personality: ${state.selectedPersonalityMode.displayName} (${state.selectedPersonalityMode.voiceStyle})\n" +
                    "Text Chat & Live Voice models remain independently configurable anytime in Settings → Behavior.",
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
}

@Composable
internal fun SummaryRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold
        )
    }
}
