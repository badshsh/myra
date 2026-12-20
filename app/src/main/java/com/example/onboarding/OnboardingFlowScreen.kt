package com.example.onboarding

import android.Manifest
import android.app.Activity
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.authentication.AuthErrorBanner
import com.example.device.permissions.PermissionInspector
import com.example.domain.model.UserProfile
import com.example.presentation.components.MyraBackdrop
import com.example.presentation.components.MyraFloatingActionPill
import com.example.presentation.components.MyraFloatingCircleButton
import com.example.presentation.components.MyraPrimaryButton
import com.example.presentation.components.StatusBadgePill
import com.example.ui.theme.myraColors

@Composable
fun OnboardingFlowScreen(
    userId: String,
    userProfile: UserProfile?,
    onSetupCompleted: () -> Unit,
    viewModel: OnboardingViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val previewState by viewModel.previewState.collectAsStateWithLifecycle()
    val myra = MaterialTheme.myraColors

    LaunchedEffect(userId, userProfile?.userId) {
        viewModel.seedFromProfile(userProfile, userId)
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refreshOsPermissions()
    }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        viewModel.refreshOsPermissions()
    }

    val multiPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.refreshOsPermissions()
    }

    val roleLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        viewModel.refreshOsPermissions()
        if (result.resultCode != Activity.RESULT_OK && !PermissionInspector.isDefaultAssistant(context)) {
            if (!PermissionInspector.openDefaultAssistantFallbackSettings(context)) {
                Toast.makeText(
                    context,
                    "Open Android Settings -> Apps -> Default apps -> Digital assistant app.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    val batteryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        viewModel.refreshOsPermissions()
    }

    val specialAccessLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        viewModel.refreshOsPermissions()
    }

    BackHandler(enabled = state.currentStep > 0) {
        viewModel.previousStep()
    }

    MyraBackdrop {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 580.dp)
                    .padding(horizontal = 20.dp, vertical = 14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    if (state.currentStep > 0) {
                        MyraFloatingCircleButton(
                            onClick = { viewModel.previousStep() },
                            icon = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Previous step",
                            size = 48.dp,
                            restingElevation = if (myra.isDark) 4.dp else 5.dp,
                            modifier = Modifier.testTag("onboarding_back_button")
                        )
                    } else {
                        Spacer(modifier = Modifier.size(48.dp))
                    }

                    StatusBadgePill(
                        label = "Setup ${state.currentStep + 1} of ${state.totalSteps}",
                        accentColor = myra.accentPrimary
                    )

                    if (state.currentStep < 15) {
                        MyraFloatingActionPill(
                            label = "Skip to App",
                            onClick = {
                                if (!state.isSaving) {
                                    viewModel.completeSetup(userId, onSetupCompleted)
                                }
                            },
                            modifier = Modifier.testTag("onboarding_skip_all_button")
                        )
                    } else {
                        Spacer(modifier = Modifier.size(48.dp))
                    }
                }

                LinearProgressIndicator(
                    progress = { (state.currentStep + 1) / state.totalSteps.toFloat() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp),
                    color = myra.accentPrimary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant
                )

                Spacer(modifier = Modifier.height(16.dp))

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    AnimatedContent(
                        targetState = state.currentStep,
                        label = "onboardingStep"
                    ) { step ->
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(bottom = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            when (step) {
                                0 -> StepWelcomeProfile(
                                    displayName = state.displayName,
                                    email = userProfile?.email.orEmpty(),
                                    onNameChange = viewModel::updateDisplayName
                                )
                                1 -> StepVoiceIntro()
                                2 -> StepVoiceLanguage(
                                    selected = state.preferredLanguage,
                                    autoDetect = state.autoDetectLanguage,
                                    banglaEnglishMixed = state.banglaEnglishMixedSpeech,
                                    onSelect = viewModel::updateLanguage,
                                    onAutoDetectChange = viewModel::updateAutoDetectLanguage,
                                    onMixedChange = viewModel::updateBanglaEnglishMixed
                                )
                                3 -> StepVoiceSelection(
                                    category = state.selectedVoiceCategory,
                                    selectedVoice = state.selectedVoice,
                                    previewState = previewState,
                                    onCategorySelect = viewModel::selectVoiceCategory,
                                    onVoiceSelect = viewModel::selectVoice,
                                    onPreviewVoice = viewModel::previewVoice,
                                    onClearPreviewError = viewModel::clearVoicePreviewError
                                )
                                4 -> StepVoicePersonality(
                                    selectedMode = state.selectedPersonalityMode,
                                    onModeSelect = viewModel::updatePersonalityMode
                                )
                                5 -> StepTextModelSetup(
                                    selectedModelId = state.textModelId,
                                    optionalKey = state.optionalApiKeyInput,
                                    isTesting = state.isTestingText,
                                    testMessage = state.textTestMessage,
                                    onSelectModel = viewModel::updateTextModel,
                                    onKeyChange = viewModel::updateOptionalApiKey,
                                    onTestConnection = viewModel::testTextModelConnection
                                )
                                6 -> StepVoiceModelSetup(
                                    selectedModelId = state.voiceModelId,
                                    isTesting = state.isTestingLive,
                                    testMessage = state.liveTestMessage,
                                    onSelectModel = viewModel::updateVoiceModel,
                                    onTestConnection = viewModel::testLiveVoiceConnection
                                )
                                7 -> StepMicPermission(
                                    granted = state.micGranted,
                                    onRequest = { permLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                                    onOpenAppSettings = { runCatching { context.startActivity(PermissionInspector.buildAppDetailsIntent(context)) } }
                                )
                                8 -> StepNotifPermission(
                                    granted = state.notificationsGranted,
                                    onRequest = {
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                            permLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                        }
                                    }
                                )
                                9 -> StepDeviceAndAlarmPermissions(
                                    bluetoothGranted = state.bluetoothGranted,
                                    exactAlarmsGranted = state.exactAlarmsGranted,
                                    deviceAdminGranted = state.deviceAdminGranted,
                                    dndAccessGranted = state.dndAccessGranted,
                                    locationGranted = state.locationGranted,
                                    onRequestBluetooth = {
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                            permLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
                                        }
                                    },
                                    onOpenExactAlarmSettings = {
                                        runCatching {
                                            specialAccessLauncher.launch(
                                                PermissionInspector.prepareForActivityLauncher(
                                                    context,
                                                    PermissionInspector.buildExactAlarmSettingsIntent(context)
                                                )
                                            )
                                        }.onFailure {
                                            PermissionInspector.openExactAlarmSettings(context)
                                        }
                                    },
                                    onActivateDeviceAdmin = {
                                        runCatching {
                                            specialAccessLauncher.launch(
                                                PermissionInspector.prepareForActivityLauncher(
                                                    context,
                                                    PermissionInspector.buildDeviceAdminIntent(context)
                                                )
                                            )
                                        }.onFailure {
                                            PermissionInspector.openDeviceAdminSettings(context)
                                        }
                                    },
                                    onOpenDndSettings = {
                                        runCatching {
                                            specialAccessLauncher.launch(
                                                PermissionInspector.prepareForActivityLauncher(
                                                    context,
                                                    PermissionInspector.buildDndPolicySettingsIntent()
                                                )
                                            )
                                        }.onFailure {
                                            PermissionInspector.openDndPolicySettings(context)
                                        }
                                    },
                                    onRequestLocation = {
                                        multiPermLauncher.launch(
                                            arrayOf(
                                                Manifest.permission.ACCESS_FINE_LOCATION,
                                                Manifest.permission.ACCESS_COARSE_LOCATION
                                            )
                                        )
                                    }
                                )
                                10 -> StepSpecialAccessAndBackground(
                                    defaultAssistantGranted = state.defaultAssistantGranted,
                                    accessibilityGranted = state.accessibilityGranted,
                                    writeSettingsGranted = state.writeSettingsGranted,
                                    allFilesGranted = state.allFilesGranted,
                                    batteryUnrestricted = state.batteryUnrestricted,
                                    backgroundOptIn = state.backgroundListeningOptIn,
                                    onBackgroundOptInChange = viewModel::setBackgroundListeningOptIn,
                                    onSetDefaultAssistant = {
                                        runCatching {
                                            roleLauncher.launch(
                                                PermissionInspector.prepareForActivityLauncher(
                                                    context,
                                                    PermissionInspector.buildDefaultAssistantIntent(context)
                                                )
                                            )
                                        }.onFailure {
                                            PermissionInspector.openDefaultAssistantFallbackSettings(context)
                                        }
                                    },
                                    onOpenAccessibilitySettings = {
                                        PermissionInspector.openAccessibilitySettings(context)
                                    },
                                    onOpenAppInfoForRestricted = {
                                        runCatching { context.startActivity(PermissionInspector.buildAppDetailsIntent(context)) }
                                    },
                                    onOpenWriteSettings = {
                                        runCatching {
                                            specialAccessLauncher.launch(
                                                PermissionInspector.prepareForActivityLauncher(
                                                    context,
                                                    PermissionInspector.buildWriteSettingsIntent(context)
                                                )
                                            )
                                        }.onFailure {
                                            PermissionInspector.openWriteSettings(context)
                                        }
                                    },
                                    onOpenAllFilesAccess = {
                                        runCatching {
                                            specialAccessLauncher.launch(
                                                PermissionInspector.prepareForActivityLauncher(
                                                    context,
                                                    PermissionInspector.buildAllFilesAccessIntent(context)
                                                )
                                            )
                                        }.onFailure {
                                            PermissionInspector.openAllFilesAccessSettings(context)
                                        }
                                    },
                                    onOpenBatterySettings = {
                                        runCatching {
                                            batteryLauncher.launch(
                                                PermissionInspector.prepareForActivityLauncher(
                                                    context,
                                                    PermissionInspector.buildBatterySettingsIntent(context)
                                                )
                                            )
                                        }.onFailure {
                                            PermissionInspector.openBatteryOptimizationSettings(context)
                                        }
                                    }
                                )
                                11 -> StepPrivacyPreferences(
                                    saveTranscripts = state.saveVoiceTranscripts,
                                    wakePhraseEnabled = state.wakePhraseEnabled,
                                    onSaveTranscriptsChange = viewModel::setSaveVoiceTranscripts,
                                    onWakePhraseChange = viewModel::setWakePhraseEnabled
                                )
                                12 -> StepTipsVoiceAndDevice()
                                13 -> StepTipsRemindersAndAutomation()
                                14 -> StepReviewAllSettings(state = state)
                                15 -> StepFinalConfirmation(state = state)
                            }
                        }
                    }
                }

                if (!state.errorMessage.isNullOrBlank()) {
                    AuthErrorBanner(state.errorMessage.orEmpty())
                    Spacer(modifier = Modifier.height(10.dp))
                }

                if (state.currentStep < 15) {
                    MyraPrimaryButton(
                        text = if (state.currentStep == 0) "Begin Setup" else "Continue",
                        onClick = { viewModel.nextStep() },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("onboarding_continue_button")
                    )
                } else {
                    MyraPrimaryButton(
                        text = if (state.isSaving) "Finalizing MYRA..." else "Enter Voice Assistant",
                        onClick = { viewModel.completeSetup(userId, onSetupCompleted) },
                        enabled = !state.isSaving,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("onboarding_finish_button")
                    )
                }
            }
        }
    }
}
