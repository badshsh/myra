package com.example.settings

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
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
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.authentication.AuthErrorBanner
import com.example.device.permissions.PermissionInspector
import com.example.presentation.components.MyraFloatingCircleButton
import com.example.presentation.components.MyraFloatingOutlinedButton
import com.example.presentation.components.MyraGlassCard
import com.example.presentation.components.StatusBadgePill
import com.example.ui.theme.myraColors
import com.example.voice.wakeword.MultiPersonWakeStateSnapshot
import com.example.voice.wakeword.WakeListenerState

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WakeWordSettingsSubScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    multiPersonViewModel: MultiPersonWakeViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val myra = MaterialTheme.myraColors
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val wakeProfile by viewModel.wakeProfile.collectAsStateWithLifecycle()
    val wakeListenerState by viewModel.wakeListenerState.collectAsStateWithLifecycle()
    val lastWakeVerification by viewModel.lastWakeVerification.collectAsStateWithLifecycle()
    val isOrbOverlayVisible by viewModel.isOrbOverlayVisible.collectAsStateWithLifecycle()

    val multiState by multiPersonViewModel.wakeState.collectAsStateWithLifecycle()
    val enrollmentUi by multiPersonViewModel.enrollmentUi.collectAsStateWithLifecycle()
    val liveTestUi by multiPersonViewModel.liveTestUi.collectAsStateWithLifecycle()
    val multiFeedback by multiPersonViewModel.bannerFeedback.collectAsStateWithLifecycle()
    val multiError by multiPersonViewModel.bannerError.collectAsStateWithLifecycle()

    var showPinDialog by remember { mutableStateOf(false) }
    var canDrawOverlay by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    var hasMicPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var isBatteryUnrestricted by remember {
        mutableStateOf(
            runCatching {
                context.getSystemService(PowerManager::class.java)
                    ?.isIgnoringBatteryOptimizations(context.packageName) ?: false
            }.getOrDefault(false)
        )
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        canDrawOverlay = Settings.canDrawOverlays(context)
        hasMicPermission = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        isBatteryUnrestricted = runCatching {
            context.getSystemService(PowerManager::class.java)
                ?.isIgnoringBatteryOptimizations(context.packageName) ?: false
        }.getOrDefault(false)
        viewModel.syncBackgroundServicesIfNeeded()
    }

    val micPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasMicPermission = granted
        val anyEnrolled = multiState.persons.any { it.isEligibleForMatching } || wakeProfile?.isComplete == true
        if (granted && anyEnrolled) {
            viewModel.setWakeWordAlwaysOnEnabled(true)
        }
    }

    val builtInWakeWords = remember { MultiPersonWakeStateSnapshot.builtInWakeWords() }
    if (enrollmentUi.isDialogOpen) {
        MultiPersonEnrollmentDialog(
            uiState = enrollmentUi,
            wakeWords = builtInWakeWords,
            onDismiss = multiPersonViewModel::dismissEnrollmentDialog,
            onNameChange = multiPersonViewModel::updateDraftName,
            onLanguageChange = multiPersonViewModel::updateDraftLanguage,
            onVoiceChange = multiPersonViewModel::updateDraftVoice,
            onSpeakingSpeedChange = multiPersonViewModel::updateDraftSpeakingSpeed,
            onPersonalityChange = multiPersonViewModel::updateDraftPersonality,
            onCustomGreetingChange = multiPersonViewModel::updateDraftCustomGreeting,
            onPickAvatarUri = multiPersonViewModel::importAvatarUri,
            onClearAvatar = multiPersonViewModel::clearDraftAvatar,
            onSelectPromptIndex = multiPersonViewModel::selectEnrollmentPrompt,
            onRecordNextSample = multiPersonViewModel::recordNextSample,
            onRemoveSample = multiPersonViewModel::removeDraftSample,
            onSave = {
                val isFirstNewEnrollment = enrollmentUi.editingPersonId == null &&
                    multiState.persons.none { it.isEligibleForMatching } &&
                    wakeProfile?.isComplete != true
                multiPersonViewModel.savePersonProfile(
                    enableAlwaysOn = if (isFirstNewEnrollment) true else settings.wakeWordAlwaysOnEnabled
                )
            }
        )
    }

    if (showPinDialog) {
        SecurityPinSetupDialog(
            onDismiss = { showPinDialog = false },
            onSaveSecurityPin = multiPersonViewModel::setSecurityPin
        )
    }

    val hasAnyEnrolled = multiState.persons.any { it.isEligibleForMatching } || wakeProfile?.isComplete == true
    val activeSpeakerCount = multiState.persons.count { it.isEligibleForMatching }
    val activePhraseCount = builtInWakeWords.size
    val statusAccent = when (wakeListenerState) {
        WakeListenerState.ARMED, WakeListenerState.VERIFIED -> myra.success
        WakeListenerState.PAUSED_FOR_LIVE, WakeListenerState.PAUSED_FOR_ENROLLMENT -> myra.accentSecondary
        WakeListenerState.BOOT_STANDBY -> myra.accentPrimary
        WakeListenerState.BLOCKED_NO_MIC -> myra.danger
        WakeListenerState.OFF -> myra.warning
    }
    val hasSecurityPin = !multiState.securityPinHashHex.isNullOrBlank() && !multiState.securityPinSaltHex.isNullOrBlank()

    Column(modifier = modifier.fillMaxSize()) {
        Surface(
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
            tonalElevation = 1.dp
        ) {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    MyraFloatingCircleButton(
                        onClick = onBack,
                        icon = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back to settings",
                        size = 48.dp,
                        restingElevation = if (myra.isDark) 4.dp else 5.dp,
                        modifier = Modifier.testTag("wake_settings_back_button")
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp)
                    ) {
                        Text(
                            text = "Wake Word",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val activeWakeSubtitle = builtInWakeWords
                            .joinToString(", ") { "\"${it.phrase}\"" }
                        Text(
                            text = activeWakeSubtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    StatusBadgePill(
                        label = wakeListenerState.label.uppercase(),
                        accentColor = statusAccent
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val combinedError = multiError ?: uiState.errorMessage
            val combinedFeedback = multiFeedback ?: uiState.feedbackMessage
            if (!combinedError.isNullOrBlank()) {
                AuthErrorBanner(combinedError)
            }
            if (!combinedFeedback.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = myra.success.copy(alpha = 0.10f),
                    border = BorderStroke(1.dp, myra.success.copy(alpha = 0.30f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = combinedFeedback,
                        color = myra.success,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                    )
                }
            }

            // 1. Unified Always-On Engine & Live Voice Test Card
            MyraGlassCard(modifier = Modifier.fillMaxWidth(), highlighted = hasAnyEnrolled) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        WakeIconBox(icon = Icons.Rounded.GraphicEq, accent = statusAccent)
                        Column {
                            Text(
                                text = "Always-On Wake Word",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                            )
                            Text(
                                text = "$activeSpeakerCount speaker · $activePhraseCount active phrases",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Switch(
                        checked = settings.wakeWordAlwaysOnEnabled,
                        onCheckedChange = { enable ->
                            if (!enable) {
                                viewModel.setWakeWordAlwaysOnEnabled(false)
                            } else if (!hasAnyEnrolled) {
                                multiPersonViewModel.openAddNewPersonDialog()
                            } else if (!hasMicPermission) {
                                micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            } else {
                                viewModel.setWakeWordAlwaysOnEnabled(true)
                            }
                        },
                        modifier = Modifier.testTag("wake_always_on_switch")
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    MyraFloatingOutlinedButton(
                        text = if (liveTestUi.isRecordingTest) "Listening..." else "Test Voice",
                        icon = Icons.Rounded.Mic,
                        accentColor = myra.accentSecondary,
                        onClick = {
                            if (!hasMicPermission) {
                                micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            } else {
                                multiPersonViewModel.runLiveSpeakerIdentificationTest()
                            }
                        },
                        modifier = Modifier.testTag("live_speaker_test_button")
                    )

                    if (!hasMicPermission) {
                        MyraFloatingOutlinedButton(
                            text = "Grant Mic",
                            icon = Icons.Rounded.Mic,
                            accentColor = myra.danger,
                            onClick = { micPermLauncher.launch(Manifest.permission.RECORD_AUDIO) }
                        )
                    }

                    if (!isBatteryUnrestricted) {
                        MyraFloatingOutlinedButton(
                            text = "Battery Fix",
                            icon = Icons.Rounded.BatteryChargingFull,
                            accentColor = myra.warning,
                            onClick = {
                                val req = Intent(
                                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                    Uri.parse("package:${context.packageName}")
                                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                runCatching { context.startActivity(req) }
                            },
                            modifier = Modifier.testTag("battery_optimization_button")
                        )
                    }
                }

                LiveTestFeedbackPanel(
                    testState = liveTestUi,
                    modifier = Modifier.padding(top = 10.dp)
                )

                lastWakeVerification?.let { lastRes ->
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Last check: ${lastRes.reason}",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (lastRes.verified) myra.success else myra.warning
                    )
                }
            }

            // 2. Compact Multi-Person Voice Profiles
            MultiPersonProfilesSection(
                persons = multiState.persons,
                hasSecurityPin = hasSecurityPin,
                onAddNewPerson = multiPersonViewModel::openAddNewPersonDialog,
                onEditPerson = multiPersonViewModel::openEditPersonDialog,
                onToggleStatus = multiPersonViewModel::togglePersonStatus,
                onDeletePerson = multiPersonViewModel::deletePersonProfile,
                onVerifyPin = multiPersonViewModel::verifySecurityPin
            )

            if (wakeProfile?.isComplete == true && multiState.persons.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Legacy voiceprint active (10 samples)",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = viewModel::clearWakeProfile,
                            modifier = Modifier.testTag("clear_wake_profile_button")
                        ) {
                            Text("Clear", color = myra.danger)
                        }
                    }
                }
            }

            // 3. Unified Preferences & Security Card
            MyraGlassCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    WakeIconBox(icon = Icons.Rounded.Tune, accent = myra.accentTertiary)
                    Column {
                        Text(
                            text = "Preferences & Security",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                        )
                        Text(
                            text = "Orb, chimes, match strictness & PIN lock",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp)
                    ) {
                        val orbStatusLabel = when {
                            isOrbOverlayVisible -> "Live"
                            canDrawOverlay -> "Ready"
                            else -> "Permission needed"
                        }
                        Text("Floating MYRA Orb", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "Show glowing orb when active ($orbStatusLabel)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (!canDrawOverlay) {
                        TextButton(
                            onClick = {
                                PermissionInspector.openOverlaySettings(context)
                            }
                        ) {
                            Text("Allow")
                        }
                    }
                    Switch(
                        checked = settings.backgroundOrbEnabled && canDrawOverlay,
                        onCheckedChange = { enable ->
                            if (enable && !canDrawOverlay) {
                                viewModel.setBackgroundOrbEnabled(true)
                                PermissionInspector.openOverlaySettings(context)
                            } else {
                                viewModel.setBackgroundOrbEnabled(enable)
                            }
                        },
                        modifier = Modifier.testTag("wake_floating_orb_switch")
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                CompactToggleRow(
                    title = "Wake Sounds",
                    subtitle = "Play chime when wake connects & ends",
                    checked = settings.wakeWordSoundEffectsEnabled,
                    testTag = "wake_sound_effects_switch",
                    onCheckedChange = viewModel::setWakeWordSoundEffectsEnabled
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                CompactToggleRow(
                    title = "Strict Speaker Match",
                    subtitle = "Verify enrolled voice before responding",
                    checked = settings.requireSpeakerVerification,
                    testTag = "wake_speaker_verify_switch",
                    onCheckedChange = viewModel::setRequireSpeakerVerification
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                CompactToggleRow(
                    title = "Unknown Speaker Greeting",
                    subtitle = "Greet unrecognized voices politely",
                    checked = multiState.allowUnknownSpeakerPrompt,
                    testTag = "unknown_speaker_prompt_switch",
                    onCheckedChange = multiPersonViewModel::setAllowUnknownSpeakerPrompt
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Security PIN", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = if (hasSecurityPin) "PIN active for sensitive actions" else "Not configured",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(
                            onClick = { showPinDialog = true },
                            modifier = Modifier.testTag("configure_security_pin_button")
                        ) {
                            Text(if (hasSecurityPin) "Change" else "Set PIN")
                        }
                        if (hasSecurityPin) {
                            TextButton(onClick = multiPersonViewModel::clearSecurityPin) {
                                Text("Clear", color = myra.danger)
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}

@Composable
private fun WakeIconBox(icon: ImageVector, accent: Color) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = accent.copy(alpha = 0.12f),
        modifier = Modifier.size(38.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun CompactToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 10.dp)
        ) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}
