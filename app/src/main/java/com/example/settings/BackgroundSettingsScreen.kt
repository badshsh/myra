/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.settings

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.BatteryAlert
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.BatteryStd
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhonelinkLock
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.authentication.AuthErrorBanner
import com.example.background.AnnouncementLanguage
import com.example.background.BackgroundEventCategory
import com.example.background.BackgroundEventType
import com.example.background.MonitoringServiceStatus
import com.example.background.VoiceEngineState
import com.example.device.permissions.PermissionInspector
import com.example.presentation.components.MyraFloatingActionPill
import com.example.presentation.components.MyraFloatingButton
import com.example.presentation.components.MyraFloatingChip
import com.example.presentation.components.MyraFloatingCircleButton
import com.example.presentation.components.MyraFloatingOutlinedButton
import com.example.presentation.components.MyraGlassCard
import com.example.presentation.components.MyraPrimaryButton
import com.example.presentation.components.StatusBadgePill
import com.example.ui.theme.myraColors
import com.example.voice.selection.VoiceCatalog
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BackgroundSettingsScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: BackgroundSettingsViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val myra = MaterialTheme.myraColors

    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val selectedVoice by viewModel.selectedVoice.collectAsStateWithLifecycle()
    val serviceStatus by viewModel.serviceStatus.collectAsStateWithLifecycle()
    val powerSnapshot by viewModel.powerSnapshot.collectAsStateWithLifecycle()
    val recentLogs by viewModel.recentLogs.collectAsStateWithLifecycle()
    val monitorError by viewModel.monitorError.collectAsStateWithLifecycle()
    val voiceEngineState by viewModel.voiceEngineState.collectAsStateWithLifecycle()
    val voiceStatusMessage by viewModel.voiceStatusMessage.collectAsStateWithLifecycle()
    val feedback by viewModel.uiFeedback.collectAsStateWithLifecycle()

    var selectedCategory by remember { mutableStateOf(BackgroundEventCategory.CHARGING) }
    var editingEvent by remember { mutableStateOf<BackgroundEventType?>(null) }
    var editDraft by remember { mutableStateOf("") }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        viewModel.refreshSystemStatus()
    }

    val batteryOptLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        viewModel.refreshSystemStatus()
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refreshSystemStatus()
    }

    val timeFormatter = remember { SimpleDateFormat("hh:mm:ss a", Locale.getDefault()) }

    Column(modifier = modifier.fillMaxSize()) {
        // Top Header Bar
        Surface(
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
            tonalElevation = 0.dp
        ) {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        MyraFloatingCircleButton(
                            onClick = onBack,
                            icon = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                            size = 48.dp,
                            restingElevation = if (myra.isDark) 4.dp else 5.dp,
                            modifier = Modifier.testTag("bg_settings_back_button")
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "Background Voice Monitor",
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Always Active Announcement Engine",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    StatusBadgePill(
                        label = when (serviceStatus) {
                            MonitoringServiceStatus.ACTIVE -> "ACTIVE"
                            MonitoringServiceStatus.PAUSED -> "PAUSED"
                            MonitoringServiceStatus.STOPPED -> "STOPPED"
                            MonitoringServiceStatus.RESTRICTED_BY_OS -> "OS LIMITED"
                        },
                        accentColor = when (serviceStatus) {
                            MonitoringServiceStatus.ACTIVE -> myra.success
                            MonitoringServiceStatus.PAUSED -> myra.warning
                            MonitoringServiceStatus.STOPPED -> MaterialTheme.colorScheme.outline
                            MonitoringServiceStatus.RESTRICTED_BY_OS -> myra.danger
                        }
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val combinedError = feedback.errorMessage ?: monitorError
            if (!combinedError.isNullOrBlank()) {
                AuthErrorBanner(combinedError)
            }
            if (!feedback.feedbackMessage.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = myra.success.copy(alpha = 0.10f),
                    border = BorderStroke(1.dp, myra.success.copy(alpha = 0.32f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = feedback.feedbackMessage.orEmpty(),
                        color = myra.success,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }

            // Notification permission banner on Android 13+
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !feedback.isNotificationsGranted) {
                MyraGlassCard(modifier = Modifier.fillMaxWidth(), highlighted = true) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.NotificationsActive,
                            contentDescription = null,
                            tint = myra.warning,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Notification Permission Recommended",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                            )
                            Text(
                                text = "Required on Android 13+ so MYRA Background Assistant stays visible with Pause/Resume controls.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    MyraFloatingOutlinedButton(
                        text = "Allow Notifications",
                        onClick = {
                            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("bg_request_notification_button")
                    )
                }
            }

            // 1. Live System Telemetry & Service Status Hero Card
            MyraGlassCard(modifier = Modifier.fillMaxWidth(), highlighted = true) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Campaign,
                            contentDescription = null,
                            tint = myra.accentPrimary,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "MYRA Background Assistant",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                            )
                            Text(
                                text = serviceStatus.label,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    if (settings.monitoringEnabled) {
                        MyraFloatingActionPill(
                            label = if (settings.isManuallyPaused) "Resume" else "Pause",
                            icon = if (settings.isManuallyPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                            onClick = { viewModel.togglePauseResume() },
                            accentColor = if (settings.isManuallyPaused) myra.success else myra.warning,
                            highlighted = true,
                            modifier = Modifier.testTag("bg_pause_resume_button")
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    StatusBadgePill(
                        label = if (powerSnapshot.batteryPercent >= 0) "Battery ${powerSnapshot.batteryPercent}%" else "Battery Syncing",
                        accentColor = myra.accentPrimary
                    )
                    StatusBadgePill(
                        label = powerSnapshot.plugType.label,
                        accentColor = if (powerSnapshot.isPluggedIn) myra.success else MaterialTheme.colorScheme.outline
                    )
                    if (powerSnapshot.isFastCharging) {
                        StatusBadgePill(label = "Fast Charging", accentColor = myra.accentSecondary)
                    }
                    if (powerSnapshot.isUsbDataConnected) {
                        StatusBadgePill(label = "USB Connected", accentColor = myra.accentPrimary)
                    }
                    if (powerSnapshot.isUsbHostOtgConnected || powerSnapshot.attachedUsbDeviceCount > 0) {
                        StatusBadgePill(
                            label = "OTG/USB (${powerSnapshot.attachedUsbDeviceCount})",
                            accentColor = myra.accentTertiary
                        )
                    }
                    StatusBadgePill(
                        label = voiceEngineState.label,
                        accentColor = when (voiceEngineState) {
                            VoiceEngineState.READY, VoiceEngineState.SPEAKING -> myra.success
                            VoiceEngineState.FAILED -> myra.danger
                            else -> myra.accentSecondary
                        }
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "Active Voice: ${selectedVoice.displayName} · $voiceStatusMessage",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(modifier = Modifier.height(12.dp))
                MyraPrimaryButton(
                    text = if (feedback.isTestingSpeech) {
                        "Speaking via ${selectedVoice.displayName}..."
                    } else {
                        "Test Background Announcement"
                    },
                    icon = Icons.AutoMirrored.Rounded.VolumeUp,
                    onClick = { viewModel.testAnnouncement() },
                    enabled = !feedback.isTestingSpeech,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("bg_test_announcement_button")
                )
                Spacer(modifier = Modifier.height(8.dp))
                MyraFloatingOutlinedButton(
                    text = "Reconnect Voice Engine",
                    icon = Icons.Rounded.Refresh,
                    onClick = { viewModel.recoverVoiceEngine() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("bg_recover_voice_button")
                )
            }

            // 2. Core Background Monitoring Toggles (All 8 Required Switches)
            Text(
                text = "MONITORING & VOICE TRIGGERS",
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            MyraGlassCard(modifier = Modifier.fillMaxWidth()) {
                BgSwitchRow(
                    icon = Icons.Rounded.Campaign,
                    title = "Enable Background Monitoring",
                    subtitle = "Runs persistent listener for USB, charging & battery events",
                    checked = settings.monitoringEnabled,
                    onCheckedChange = viewModel::setMonitoringEnabled,
                    testTag = "bg_toggle_monitoring"
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                BgSwitchRow(
                    icon = Icons.Rounded.Usb,
                    title = "Enable USB Monitoring",
                    subtitle = "USB cable, USB OTG host & attached/detached peripherals",
                    checked = settings.usbMonitoringEnabled,
                    onCheckedChange = viewModel::setUsbMonitoringEnabled,
                    testTag = "bg_toggle_usb"
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                BgSwitchRow(
                    icon = Icons.Rounded.BatteryChargingFull,
                    title = "Enable Charging Monitoring",
                    subtitle = "Charger connect/disconnect, start/stop, fast & wireless charge",
                    checked = settings.chargingMonitoringEnabled,
                    onCheckedChange = viewModel::setChargingMonitoringEnabled,
                    testTag = "bg_toggle_charging"
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                BgSwitchRow(
                    icon = Icons.Rounded.BatteryStd,
                    title = "Enable Battery Monitoring",
                    subtitle = "Battery 5%–100% milestones, Low alert & Fully Charged",
                    checked = settings.batteryMonitoringEnabled,
                    onCheckedChange = viewModel::setBatteryMonitoringEnabled,
                    testTag = "bg_toggle_battery"
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                BgSwitchRow(
                    icon = Icons.Rounded.RecordVoiceOver,
                    title = "Enable Background Voice",
                    subtitle = "Speak event announcements exclusively via your selected MYRA AI voice",
                    checked = settings.backgroundVoiceEnabled,
                    onCheckedChange = viewModel::setBackgroundVoiceEnabled,
                    testTag = "bg_toggle_voice"
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                BgSwitchRow(
                    icon = Icons.Rounded.PhonelinkLock,
                    title = "Speak When Screen Is Off",
                    subtitle = "Allow announcements while your display is turned off",
                    checked = settings.speakWhenScreenOff,
                    onCheckedChange = viewModel::setSpeakWhenScreenOff,
                    testTag = "bg_toggle_screen_off"
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                BgSwitchRow(
                    icon = Icons.Rounded.Lock,
                    title = "Speak When Phone Is Locked",
                    subtitle = "Allow voice announcements while on the lock screen",
                    checked = settings.speakWhenPhoneLocked,
                    onCheckedChange = viewModel::setSpeakWhenPhoneLocked,
                    testTag = "bg_toggle_phone_locked"
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                BgSwitchRow(
                    icon = Icons.Rounded.PowerSettingsNew,
                    title = "Start Monitoring After Reboot",
                    subtitle = "Restore background monitoring on BOOT_COMPLETED when permitted",
                    checked = settings.startMonitoringAfterReboot,
                    onCheckedChange = viewModel::setStartMonitoringAfterReboot,
                    testTag = "bg_toggle_reboot"
                )
            }

            // 3. Language & Voice Gender Selection
            Text(
                text = "ANNOUNCEMENT LANGUAGE & VOICE",
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            MyraGlassCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "Announcement Language",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                )
                Text(
                    text = "Used for default event speech across Bangla, English, and Hindi.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AnnouncementLanguage.entries.forEach { lang ->
                        MyraFloatingChip(
                            selected = settings.announcementLanguage == lang,
                            onClick = { viewModel.setAnnouncementLanguage(lang) },
                            label = lang.nativeLabel,
                            modifier = Modifier.testTag("bg_lang_${lang.name.lowercase()}")
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Selected Voice (${VoiceCatalog.allVoices.size} Free)",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                    )
                    StatusBadgePill(
                        label = selectedVoice.displayName.uppercase(),
                        accentColor = myra.accentPrimary
                    )
                }
                Text(
                    text = "All background announcements speak exclusively using ${selectedVoice.displayName} (${selectedVoice.category.label}).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(8.dp))
                var bgVoiceCategoryFilter by remember {
                    mutableStateOf<com.example.voice.selection.VoiceCategory?>(null)
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    MyraFloatingChip(
                        selected = bgVoiceCategoryFilter == null,
                        onClick = { bgVoiceCategoryFilter = null },
                        label = "All (${VoiceCatalog.allVoices.size})",
                        modifier = Modifier.testTag("bg_voice_filter_all")
                    )
                    com.example.voice.selection.VoiceCategory.entries.forEach { cat ->
                        val count = if (cat == com.example.voice.selection.VoiceCategory.MALE) {
                            VoiceCatalog.maleVoices.size
                        } else {
                            VoiceCatalog.femaleVoices.size
                        }
                        MyraFloatingChip(
                            selected = bgVoiceCategoryFilter == cat,
                            onClick = { bgVoiceCategoryFilter = cat },
                            label = "${cat.label} ($count)",
                            modifier = Modifier.testTag("bg_voice_filter_${cat.name.lowercase()}")
                        )
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                val visibleVoices = remember(bgVoiceCategoryFilter) {
                    VoiceCatalog.filterVoices(category = bgVoiceCategoryFilter)
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    visibleVoices.forEach { voice ->
                        MyraFloatingChip(
                            selected = selectedVoice.apiVoiceName.equals(voice.apiVoiceName, ignoreCase = true),
                            onClick = { viewModel.selectVoiceOption(voice) },
                            label = voice.displayName,
                            modifier = Modifier.testTag("bg_voice_${voice.apiVoiceName.lowercase()}")
                        )
                    }
                }
            }

            // 4. Custom Background Announcements Editor
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "CUSTOM ANNOUNCEMENTS",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                MyraFloatingChip(
                    selected = false,
                    onClick = { viewModel.resetAllCustomMessages() },
                    label = "Reset All",
                    leadingIcon = Icons.Rounded.Restore,
                    modifier = Modifier.testTag("bg_reset_all_messages_button")
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                BackgroundEventCategory.entries.forEach { cat ->
                    MyraFloatingChip(
                        selected = selectedCategory == cat,
                        onClick = { selectedCategory = cat },
                        label = cat.label,
                        modifier = Modifier.testTag("bg_category_${cat.name.lowercase()}")
                    )
                }
            }

            val eventsInCategory = remember(selectedCategory) {
                BackgroundEventType.entries.filter { it.category == selectedCategory }
            }
            MyraGlassCard(modifier = Modifier.fillMaxWidth()) {
                eventsInCategory.forEachIndexed { idx, eventType ->
                    if (idx > 0) {
                        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                    }
                    val resolvedMessage = settings.resolveAnnouncementText(eventType)
                    val isCustomized = !settings.customMessages[eventType.id].isNullOrBlank()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = eventType.title,
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                                )
                                if (isCustomized) {
                                    StatusBadgePill(label = "CUSTOM", accentColor = myra.accentPrimary)
                                }
                            }
                            Text(
                                text = resolvedMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(
                            onClick = { viewModel.testAnnouncement(eventType) },
                            modifier = Modifier.testTag("bg_speak_${eventType.id}")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                                contentDescription = "Speak ${eventType.title}",
                                tint = myra.accentPrimary
                            )
                        }
                        IconButton(
                            onClick = {
                                editingEvent = eventType
                                editDraft = resolvedMessage
                            },
                            modifier = Modifier.testTag("bg_edit_${eventType.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Edit,
                                contentDescription = "Edit ${eventType.title} message",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // 5. Battery Optimization Status & OEM Background Restriction Guidance
            Text(
                text = "BATTERY OPTIMIZATION & RELIABILITY",
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            MyraGlassCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = if (feedback.isBatteryOptimizationIgnored) Icons.Rounded.Bolt else Icons.Rounded.BatteryAlert,
                            contentDescription = null,
                            tint = if (feedback.isBatteryOptimizationIgnored) myra.success else myra.warning,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "Battery Optimization Status",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                            )
                            Text(
                                text = if (feedback.isBatteryOptimizationIgnored) {
                                    "Unrestricted · Android allows persistent event listening."
                                } else {
                                    "Optimized · Android Doze/Standby may delay background voice alerts."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    StatusBadgePill(
                        label = if (feedback.isBatteryOptimizationIgnored) "UNRESTRICTED" else "OPTIMIZED",
                        accentColor = if (feedback.isBatteryOptimizationIgnored) myra.success else myra.warning
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "If you want fewer missed announcements when the phone sleeps, you can optionally choose Unrestricted battery usage in Android App Battery Settings.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(10.dp))
                MyraFloatingButton(
                    text = if (feedback.isBatteryOptimizationIgnored) {
                        "Manage Battery Settings (Unrestricted)"
                    } else {
                        "Allow Unrestricted Battery"
                    },
                    onClick = {
                        runCatching {
                            batteryOptLauncher.launch(PermissionInspector.buildBatterySettingsIntent(context))
                        }.onFailure {
                            PermissionInspector.openBatteryOptimizationSettings(context)
                        }
                    },
                    containerColor = if (feedback.isBatteryOptimizationIgnored) myra.success else myra.accentPrimary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("bg_open_battery_settings_button")
                )
                if (!feedback.isBatteryOptimizationIgnored) {
                    Spacer(modifier = Modifier.height(8.dp))
                    MyraFloatingOutlinedButton(
                        text = "Open System Battery Optimization List",
                        onClick = {
                            runCatching {
                                context.startActivity(PermissionInspector.buildBatteryOptimizationListIntent(context))
                            }.onFailure {
                                runCatching { context.startActivity(PermissionInspector.buildAppDetailsIntent(context)) }
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))
                HorizontalDivider()
                Spacer(modifier = Modifier.height(12.dp))

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Shield,
                        contentDescription = null,
                        tint = myra.accentSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Android & Manufacturer Limitations",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "• Force Stop in Android Settings stops all background receivers and services until you open MYRA again.\n" +
                        "• Some phones (Xiaomi, Samsung, Oppo, Vivo, Realme) aggressively sleep background apps unless Autostart or Unrestricted battery is enabled.\n" +
                        "• USB/OTG attachment detection depends on Android OS delivery and device hardware support.\n" +
                        "• Spoken alerts stream exclusively via your selected MYRA AI voice and require internet access and media volume.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // 6. Recent Event & Announcement Log
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "RECENT EVENT ACTIVITY",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (recentLogs.isNotEmpty()) {
                    MyraFloatingChip(
                        selected = false,
                        onClick = { viewModel.clearLogs() },
                        label = "Clear Log",
                        leadingIcon = Icons.Rounded.DeleteSweep,
                        modifier = Modifier.testTag("bg_clear_logs_button")
                    )
                }
            }

            MyraGlassCard(modifier = Modifier.fillMaxWidth()) {
                if (recentLogs.isEmpty()) {
                    Text(
                        text = "No USB, charging, or battery milestone events logged in this session yet. Connect a charger or tap Test Background Announcement above.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    recentLogs.take(10).forEachIndexed { idx, entry ->
                        if (idx > 0) {
                            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = entry.eventType.title,
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                                    )
                                    StatusBadgePill(
                                        label = if (entry.spoken) "SPOKEN" else "SKIPPED",
                                        accentColor = if (entry.spoken) myra.success else myra.warning
                                    )
                                }
                                Text(
                                    text = "\"${entry.message}\"",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "${timeFormatter.format(Date(entry.timestampMillis))} · ${entry.detailNote}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }

    // Custom Announcement Edit Dialog
    editingEvent?.let { targetEvent ->
        AlertDialog(
            onDismissRequest = { editingEvent = null },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Edit ${targetEvent.title}") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Customize the spoken phrase in Bangla, English, or Hindi. Leave blank to restore default.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = editDraft,
                        onValueChange = { editDraft = it },
                        label = { Text("Spoken announcement") },
                        maxLines = 3,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("bg_custom_message_input")
                    )
                    Text(
                        text = "Default (${settings.announcementLanguage.label}): ${targetEvent.defaultMessageFor(settings.announcementLanguage)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = myra.accentPrimary
                    )
                }
            },
            confirmButton = {
                MyraFloatingButton(
                    text = "Save",
                    onClick = {
                        viewModel.saveCustomMessage(targetEvent, editDraft)
                        editingEvent = null
                    },
                    modifier = Modifier.testTag("bg_save_custom_message_button")
                )
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(
                        onClick = {
                            viewModel.resetCustomMessage(targetEvent)
                            editingEvent = null
                        }
                    ) {
                        Text("Reset")
                    }
                    TextButton(onClick = { editingEvent = null }) {
                        Text("Cancel")
                    }
                }
            }
        )
    }
}

@Composable
private fun BgSwitchRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    val myra = MaterialTheme.myraColors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (checked) myra.accentPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}
