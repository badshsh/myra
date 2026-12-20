/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.voice

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.StickyNote2
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.VideocamOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import com.example.authentication.AuthErrorBanner
import com.example.chat.ChatPhotoViewerDialog
import com.example.core.ChatHapticCue
import com.example.core.performChatHaptic
import com.example.domain.model.OrbState
import com.example.presentation.components.MyraFloatingChip
import com.example.presentation.components.MyraFloatingCircleButton
import com.example.presentation.components.MyraGlassCard
import com.example.presentation.components.MyraPrimaryButton
import com.example.presentation.components.OfflineBanner
import com.example.presentation.components.QuickToolsAndRoutinesSheet
import com.example.presentation.components.StatusBadgePill
import com.example.ui.theme.myraColors
import com.example.videogen.ChatVideoViewerDialog
import com.example.videogen.InlineChatVideoCard
import com.example.vision.LiveCameraVisionCard
import com.example.voice.session.SpeakerVoiceGroup
import com.example.voice.session.VoiceSessionPhase
import java.util.Calendar

@Composable
fun VoiceScreen(
    viewModel: VoiceViewModel,
    onOpenVoiceSettings: () -> Unit,
    photoUrl: String? = null,
    onOpenProfile: () -> Unit = {},
    onOpenSidebar: () -> Unit = {},
    onOpenChat: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val view = LocalView.current
    val composeHaptic = LocalHapticFeedback.current
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val hapticEnabled by rememberUpdatedState(settings.hapticFeedback)
    val isOnline by viewModel.isOnline.collectAsStateWithLifecycle()
    val orbState by viewModel.orbState.collectAsStateWithLifecycle()
    val sessionPhase by viewModel.sessionPhase.collectAsStateWithLifecycle()
    val inactivitySecondsRemaining by viewModel.inactivitySecondsRemaining.collectAsStateWithLifecycle()
    val isMuted by viewModel.isMuted.collectAsStateWithLifecycle()
    val isConnected by viewModel.isConnected.collectAsStateWithLifecycle()
    val audioLevel by viewModel.audioLevel.collectAsStateWithLifecycle()
    val statusText by viewModel.statusText.collectAsStateWithLifecycle()
    val errorMessage by viewModel.errorMessage.collectAsStateWithLifecycle()
    val transcripts by viewModel.transcripts.collectAsStateWithLifecycle()
    val isForegroundActive by viewModel.isForegroundActive.collectAsStateWithLifecycle()
    val wakeListenerState by viewModel.wakeListenerState.collectAsStateWithLifecycle()
    val isOrbOverlayVisible by viewModel.isOrbOverlayVisible.collectAsStateWithLifecycle()
    val displayName by viewModel.currentDisplayName.collectAsStateWithLifecycle()
    val agentDigest by viewModel.agentDigest.collectAsStateWithLifecycle()
    val isCameraVisionActive by viewModel.isCameraVisionActive.collectAsStateWithLifecycle()
    val detectedSpeakerVoice by viewModel.detectedSpeakerVoice.collectAsStateWithLifecycle()
    val quickToolNote by viewModel.quickToolNote.collectAsStateWithLifecycle()
    val activeConversationTitle by viewModel.activeConversationTitle.collectAsStateWithLifecycle()
    val myra = MaterialTheme.myraColors

    var hasMicPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
        )
    }
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.CAMERA
            ) == PackageManager.PERMISSION_GRANTED
        )
    }
    var micDeniedOnce by remember { mutableStateOf(false) }
    var textTurnInput by remember { mutableStateOf("") }
    var showQuickToolsSheet by remember { mutableStateOf(false) }
    var fullscreenImagePair by remember { mutableStateOf<Pair<String, String>?>(null) }
    var fullscreenVideoPair by remember { mutableStateOf<Pair<String, String>?>(null) }
    var transcriptsInitialized by remember { mutableStateOf(false) }
    var lastTranscriptCount by remember { mutableIntStateOf(0) }
    val transcriptListState = rememberLazyListState()

    val greeting = remember(displayName, settings.callForYouName) {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val period = when {
            hour < 12 -> "Good Morning"
            hour < 17 -> "Good Afternoon"
            else -> "Good Evening"
        }
        val customCall = settings.callForYouName.trim()
        val targetName = customCall.ifBlank {
            displayName.trim().substringBefore(" ").ifBlank { "Explorer" }
        }
        "$period, $targetName"
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        hasMicPermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        hasCameraPermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasMicPermission = granted
        if (granted) {
            micDeniedOnce = false
            viewModel.startSession()
        } else {
            micDeniedOnce = true
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
        if (granted) {
            viewModel.setCameraVisionActive(true)
        }
    }

    val runtimeToolPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { }

    LaunchedEffect(viewModel) {
        viewModel.permissionRequests.collect { permissions ->
            val missing = permissions.filter {
                ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
            }
            if (missing.isNotEmpty()) {
                runtimeToolPermissionLauncher.launch(missing.toTypedArray())
            }
        }
    }

    LaunchedEffect(transcripts.size) {
        if (!transcriptsInitialized) {
            transcriptsInitialized = true
            lastTranscriptCount = transcripts.size
        } else if (transcripts.size > lastTranscriptCount) {
            val latest = transcripts.lastOrNull()
            if (latest != null && !latest.isUser) {
                val cue = if (latest.isToolNote) {
                    ChatHapticCue.LIGHT_TAP
                } else {
                    ChatHapticCue.RESPONSE_RECEIVED
                }
                performChatHaptic(view, composeHaptic, cue, hapticEnabled)
            }
            lastTranscriptCount = transcripts.size
        } else {
            lastTranscriptCount = transcripts.size
        }

        if (transcripts.isNotEmpty()) {
            transcriptListState.animateScrollToItem(transcripts.lastIndex)
        }
    }

    val activeVoice = settings.activeVoiceOption

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Crisp Glacier Sky-Blue Header Bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically
            ) {
                MyraFloatingCircleButton(
                    onClick = {
                        performChatHaptic(view, composeHaptic, ChatHapticCue.LIGHT_TAP, hapticEnabled)
                        onOpenSidebar()
                    },
                    icon = Icons.Rounded.Menu,
                    contentDescription = "Open MYRA sidebar",
                    size = 48.dp,
                    restingElevation = if (myra.isDark) 4.dp else 6.dp,
                    modifier = Modifier.testTag("voice_open_sidebar_button")
                )
                Spacer(modifier = Modifier.width(6.dp))
                com.example.presentation.components.MyraProfileAvatarChip(
                    photoUrl = photoUrl,
                    displayName = displayName,
                    onClick = {
                        performChatHaptic(view, composeHaptic, ChatHapticCue.LIGHT_TAP, hapticEnabled)
                        onOpenProfile()
                    },
                    size = 38.dp,
                    modifier = Modifier.testTag("voice_header_profile_button")
                )
                Spacer(modifier = Modifier.width(6.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = greeting,
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${activeVoice.displayName} · ${settings.voiceLanguageSettings.defaultLanguage} · ${settings.personalityMode.displayName}",
                        style = MaterialTheme.typography.labelSmall,
                        color = myra.accentPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            MyraFloatingCircleButton(
                onClick = {
                    performChatHaptic(view, composeHaptic, ChatHapticCue.LIGHT_TAP, hapticEnabled)
                    onOpenVoiceSettings()
                },
                icon = Icons.Rounded.Tune,
                contentDescription = "Voice & Audio Settings",
                size = 48.dp,
                restingElevation = if (myra.isDark) 4.dp else 6.dp,
                modifier = Modifier.testTag("voice_open_settings_button")
            )
        }

        OfflineBanner(isOnline = isOnline)

        Spacer(modifier = Modifier.height(6.dp))

        // Live Session Badge + Background Listening Chip + Inactivity Countdown
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val statusAccent = when {
                orbState == OrbState.ERROR -> myra.danger
                sessionPhase == VoiceSessionPhase.SPEAKING || sessionPhase == VoiceSessionPhase.ANNOUNCING -> myra.accentSecondary
                sessionPhase == VoiceSessionPhase.THINKING || sessionPhase == VoiceSessionPhase.PROCESSING -> myra.accentPrimary
                sessionPhase == VoiceSessionPhase.LISTENING ||
                    sessionPhase == VoiceSessionPhase.USER_SPEAKING ||
                    sessionPhase == VoiceSessionPhase.WAITING_FOR_USER -> myra.success
                orbState == OrbState.INTERRUPTED -> myra.warning
                !isConnected && (
                    wakeListenerState == com.example.voice.wakeword.WakeListenerState.ARMED ||
                        wakeListenerState == com.example.voice.wakeword.WakeListenerState.VERIFIED
                    ) -> myra.success
                !isConnected && (
                    wakeListenerState == com.example.voice.wakeword.WakeListenerState.BOOT_STANDBY ||
                        wakeListenerState == com.example.voice.wakeword.WakeListenerState.BLOCKED_NO_MIC
                    ) -> myra.warning
                else -> myra.accentPrimary
            }
            val badgeLabel = when {
                isConnected || sessionPhase.orbVisible -> "${sessionPhase.displayLabel.uppercase()} · LIVE"
                orbState == OrbState.ERROR -> "CONNECTION ISSUE · STANDBY"
                wakeListenerState == com.example.voice.wakeword.WakeListenerState.VERIFIED -> "WAKE VERIFIED · STARTING"
                wakeListenerState == com.example.voice.wakeword.WakeListenerState.ARMED -> "WAKE ARMED · STANDBY"
                wakeListenerState == com.example.voice.wakeword.WakeListenerState.BOOT_STANDBY -> "ORB READY · TAP TO ARM"
                wakeListenerState == com.example.voice.wakeword.WakeListenerState.BLOCKED_NO_MIC -> "MIC NEEDED · STANDBY"
                wakeListenerState == com.example.voice.wakeword.WakeListenerState.PAUSED_FOR_ENROLLMENT -> "ENROLLING · PAUSED"
                else -> "${orbState.label.uppercase()} · STANDBY"
            }
            StatusBadgePill(
                label = badgeLabel,
                accentColor = statusAccent
            )
            if (sessionPhase == VoiceSessionPhase.WAITING_FOR_USER && inactivitySecondsRemaining != null) {
                StatusBadgePill(
                    label = "IDLE ${inactivitySecondsRemaining}S",
                    accentColor = myra.warning,
                    modifier = Modifier.testTag("voice_inactivity_countdown_pill")
                )
            }
            MyraFloatingChip(
                selected = settings.backgroundListeningEnabled || settings.wakeWordAlwaysOnEnabled || isOrbOverlayVisible,
                onClick = {
                    performChatHaptic(view, composeHaptic, ChatHapticCue.LIGHT_TAP, hapticEnabled)
                    viewModel.setBackgroundListening(!settings.backgroundListeningEnabled)
                },
                label = when {
                    isOrbOverlayVisible && settings.wakeWordAlwaysOnEnabled -> "Orb + Wake"
                    wakeListenerState == com.example.voice.wakeword.WakeListenerState.ARMED -> "Wake Armed"
                    wakeListenerState == com.example.voice.wakeword.WakeListenerState.BOOT_STANDBY -> "Tap to Arm"
                    isForegroundActive -> "Bg Active"
                    settings.backgroundListeningEnabled -> "Bg Ready"
                    else -> "Bg Off"
                },
                leadingIcon = Icons.Rounded.Bolt,
                modifier = Modifier.testTag("voice_background_toggle_chip")
            )
            if (isConnected || detectedSpeakerVoice.shouldShowChip) {
                MyraFloatingChip(
                    selected = detectedSpeakerVoice.group != SpeakerVoiceGroup.UNKNOWN,
                    onClick = {
                        performChatHaptic(view, composeHaptic, ChatHapticCue.LIGHT_TAP, hapticEnabled)
                        viewModel.cycleSpeakerVoiceGroup()
                    },
                    label = when (detectedSpeakerVoice.group) {
                        SpeakerVoiceGroup.UNKNOWN -> "Auto Voice"
                        SpeakerVoiceGroup.ADULT_MALE -> "Boy/Man"
                        SpeakerVoiceGroup.ADULT_FEMALE -> "Girl/Woman"
                        SpeakerVoiceGroup.CHILD -> "Child · Safe"
                    },
                    accentColor = when (detectedSpeakerVoice.group) {
                        SpeakerVoiceGroup.CHILD -> myra.success
                        SpeakerVoiceGroup.ADULT_FEMALE -> myra.accentSecondary
                        SpeakerVoiceGroup.ADULT_MALE,
                        SpeakerVoiceGroup.UNKNOWN -> myra.accentPrimary
                    },
                    modifier = Modifier.testTag("voice_speaker_group_chip")
                )
            }
            MyraFloatingChip(
                selected = showQuickToolsSheet,
                onClick = {
                    performChatHaptic(view, composeHaptic, ChatHapticCue.LIGHT_TAP, hapticEnabled)
                    showQuickToolsSheet = true
                },
                label = "Routines",
                leadingIcon = Icons.Rounded.AutoAwesome,
                accentColor = myra.accentSecondary,
                modifier = Modifier.testTag("voice_quick_tools_chip")
            )
        }

        // Read-Only Personal Agent Digest Strip (Strictly non-interactive telemetry)
        Spacer(modifier = Modifier.height(6.dp))
        AgentPulseStrip(digest = agentDigest)

        Spacer(modifier = Modifier.height(6.dp))

        // Animated MYRA Voice Orb
        val visualOrbState = when (sessionPhase) {
            VoiceSessionPhase.ANNOUNCING, VoiceSessionPhase.SPEAKING -> OrbState.SPEAKING
            VoiceSessionPhase.PROCESSING, VoiceSessionPhase.THINKING -> OrbState.THINKING
            VoiceSessionPhase.LISTENING,
            VoiceSessionPhase.USER_SPEAKING,
            VoiceSessionPhase.WAITING_FOR_USER -> if (isMuted) OrbState.IDLE else OrbState.LISTENING
            VoiceSessionPhase.ACTIVATING -> OrbState.CONNECTING
            else -> orbState
        }
        MyraVoiceOrb(
            orbState = visualOrbState,
            audioLevel = audioLevel,
            wakeListenerState = wakeListenerState,
            onClick = {
                performChatHaptic(view, composeHaptic, ChatHapticCue.LIGHT_TAP, hapticEnabled)
                if (!hasMicPermission) {
                    micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                } else {
                    viewModel.startOrToggleSession()
                }
            },
            size = 196.dp
        )

        Spacer(modifier = Modifier.height(6.dp))
        val effectiveStatusTitle = when {
            isConnected || sessionPhase != VoiceSessionPhase.STANDBY -> statusText
            wakeListenerState == com.example.voice.wakeword.WakeListenerState.ARMED &&
                orbState == OrbState.IDLE -> "Standby · Say \"Myra\" or \"Hey Myra\""
            else -> statusText
        }
        val effectiveStatusSubtitle = when {
            sessionPhase == VoiceSessionPhase.WAITING_FOR_USER && inactivitySecondsRemaining != null ->
                "Listening for your next request · Standby in ${inactivitySecondsRemaining}s"
            sessionPhase != VoiceSessionPhase.STANDBY -> sessionPhase.displayLabel
            wakeListenerState == com.example.voice.wakeword.WakeListenerState.ARMED && orbState == OrbState.IDLE ->
                "Speaker-verified wake armed · Or tap the orb anytime"
            wakeListenerState == com.example.voice.wakeword.WakeListenerState.BOOT_STANDBY ->
                "Tap the orb once to arm hands-free wake detection"
            wakeListenerState == com.example.voice.wakeword.WakeListenerState.BLOCKED_NO_MIC ->
                "Microphone permission needed for wake word & live voice"
            else -> orbState.subtitle
        }
        Text(
            text = effectiveStatusTitle,
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center
        )
        Text(
            text = effectiveStatusSubtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )

        if (!errorMessage.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(8.dp))
            AuthErrorBanner(errorMessage.orEmpty())
        }

        AnimatedVisibility(visible = !quickToolNote.isNullOrBlank()) {
            quickToolNote?.takeIf { it.isNotBlank() }?.let { note ->
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, myra.accentSecondary.copy(alpha = 0.38f)),
                    shadowElevation = 3.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp)
                        .testTag("voice_quick_tool_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Bolt,
                            contentDescription = "Quick routine result",
                            tint = myra.accentSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = note,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = viewModel::clearQuickToolNote,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("voice_quick_tool_dismiss_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Dismiss routine note",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        }

        if (!hasMicPermission) {
            Spacer(modifier = Modifier.height(8.dp))
            MyraGlassCard(modifier = Modifier.fillMaxWidth(), highlighted = true) {
                Text(
                    text = if (micDeniedOnce) {
                        "Microphone access was denied. Grant microphone permission to speak directly with MYRA Live."
                    } else {
                        "Microphone permission is required for hands-free voice conversations, device commands, and reminders."
                    },
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(modifier = Modifier.height(10.dp))
                MyraPrimaryButton(
                    text = "Enable Microphone",
                    icon = Icons.Rounded.Mic,
                    onClick = { micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("voice_grant_mic_button")
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        if (isCameraVisionActive && hasCameraPermission) {
            LiveCameraVisionCard(
                onFrameCaptured = viewModel::sendLiveCameraFrame,
                onCloseVision = { viewModel.setCameraVisionActive(false) }
            )
            Spacer(modifier = Modifier.height(8.dp))
        }

        // Live Transcriptions & Verified Tool Activity Feed
        MyraGlassCard(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (transcripts.isEmpty()) "Ask MYRA By Voice" else "Live Conversation & Actions",
                        style = MaterialTheme.typography.labelLarge,
                        color = myra.accentPrimary
                    )
                    if (activeConversationTitle != "New Chat") {
                        Text(
                            text = "Linked thread: $activeConversationTitle",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else if (!agentDigest.nextAgendaLabel.isNullOrBlank() && transcripts.isEmpty()) {
                        Text(
                            text = agentDigest.nextAgendaLabel.orEmpty(),
                            style = MaterialTheme.typography.labelSmall,
                            color = myra.success,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                MyraFloatingChip(
                    selected = false,
                    onClick = {
                        performChatHaptic(view, composeHaptic, ChatHapticCue.LIGHT_TAP, hapticEnabled)
                        onOpenChat()
                    },
                    label = "In Chat",
                    leadingIcon = Icons.Rounded.ChatBubble,
                    accentColor = myra.accentPrimary,
                    modifier = Modifier.testTag("voice_continue_in_chat_chip")
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            if (transcripts.isEmpty()) {
                VoiceCapabilitiesShowcase(
                    language = settings.voiceLanguageSettings.defaultLanguage,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                LazyColumn(
                    state = transcriptListState,
                    contentPadding = PaddingValues(vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(transcripts, key = { it.id }) { item ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = if (item.isUser) Arrangement.End else Arrangement.Start
                        ) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = when {
                                    item.isToolNote -> myra.success.copy(alpha = 0.12f)
                                    item.isUser -> MaterialTheme.colorScheme.primaryContainer
                                    else -> MaterialTheme.colorScheme.surfaceContainerLow
                                },
                                border = if (item.isToolNote) BorderStroke(1.dp, myra.success.copy(alpha = 0.45f)) else null
                            ) {
                                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                                    Text(
                                        text = when {
                                            item.isToolNote -> "Verified Voice Action"
                                            item.isUser -> "You"
                                            else -> "MYRA"
                                        },
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontWeight = FontWeight.Bold
                                        ),
                                        color = when {
                                            item.isToolNote -> myra.success
                                            item.isUser -> myra.accentPrimary
                                            else -> myra.accentSecondary
                                        }
                                    )
                                    Text(
                                        text = item.text,
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                    if (item.mediaUri.isNotBlank()) {
                                        Spacer(modifier = Modifier.height(8.dp))
                                        if (item.isVideoMedia) {
                                            InlineChatVideoCard(
                                                videoUri = item.mediaUri,
                                                caption = item.text,
                                                onOpenFullscreen = {
                                                    fullscreenVideoPair = item.mediaUri to item.text
                                                },
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .testTag("voice_transcript_video_${item.id}")
                                            )
                                        } else {
                                            Surface(
                                                shape = RoundedCornerShape(12.dp),
                                                color = MaterialTheme.colorScheme.surfaceContainer,
                                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(180.dp)
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .clickable {
                                                        fullscreenImagePair = item.mediaUri to item.text
                                                    }
                                                    .testTag("voice_transcript_image_${item.id}")
                                            ) {
                                                SubcomposeAsyncImage(
                                                    model = ImageRequest.Builder(context)
                                                        .data(Uri.parse(item.mediaUri))
                                                        .crossfade(true)
                                                        .build(),
                                                    contentDescription = "Voice generated photo preview",
                                                    contentScale = ContentScale.Crop,
                                                    loading = {
                                                        Box(
                                                            modifier = Modifier.fillMaxSize(),
                                                            contentAlignment = Alignment.Center
                                                        ) {
                                                            CircularProgressIndicator(modifier = Modifier.size(22.dp))
                                                        }
                                                    },
                                                    modifier = Modifier.fillMaxSize()
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Optional inline text cue during active Live Voice session
        if (isConnected) {
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = textTurnInput,
                    onValueChange = { textTurnInput = it },
                    placeholder = { Text("Type a cue inside Voice Mode...") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.weight(1f)
                )
                MyraFloatingCircleButton(
                    onClick = {
                        if (textTurnInput.isNotBlank()) {
                            performChatHaptic(view, composeHaptic, ChatHapticCue.MESSAGE_SENT, hapticEnabled)
                            viewModel.sendTextInLiveSession(textTurnInput)
                            textTurnInput = ""
                        }
                    },
                    enabled = textTurnInput.isNotBlank(),
                    icon = Icons.AutoMirrored.Rounded.Send,
                    contentDescription = "Send cue to live voice session",
                    size = 48.dp,
                    iconSize = 20.dp,
                    containerBrush = Brush.linearGradient(listOf(myra.accentSecondary, myra.accentPrimary)),
                    contentColor = Color.White,
                    borderColor = Color.White.copy(alpha = 0.35f),
                    restingElevation = 6.dp
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Floating Control Dock: Mute, Primary Connect/End, Vision, Reconnect
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                MyraFloatingCircleButton(
                    onClick = {
                        if (isConnected) {
                            performChatHaptic(view, composeHaptic, ChatHapticCue.LIGHT_TAP, hapticEnabled)
                            viewModel.toggleMute()
                        }
                    },
                    enabled = isConnected,
                    icon = if (isMuted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                    contentDescription = if (isMuted) "Unmute microphone" else "Mute microphone",
                    size = 56.dp,
                    iconSize = 24.dp,
                    containerColor = if (isMuted) {
                        myra.warning.copy(alpha = 0.16f)
                    } else {
                        MaterialTheme.colorScheme.surface.copy(alpha = 0.96f)
                    },
                    contentColor = if (isMuted) myra.warning else MaterialTheme.colorScheme.onSurface,
                    borderColor = if (isMuted) myra.warning else MaterialTheme.colorScheme.outlineVariant,
                    restingElevation = 6.dp,
                    modifier = Modifier.testTag("voice_mute_button")
                )
                Spacer(modifier = Modifier.height(6.dp))
                FloatingDockCaptionPill(
                    text = if (isMuted) "Unmute" else "Mute",
                    accentColor = if (isMuted) myra.warning else MaterialTheme.colorScheme.onSurfaceVariant,
                    highlighted = isMuted
                )
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (!isConnected) {
                    val primaryEnabled = isOnline && orbState != OrbState.CONNECTING
                    MyraFloatingCircleButton(
                        onClick = {
                            performChatHaptic(view, composeHaptic, ChatHapticCue.LIGHT_TAP, hapticEnabled)
                            if (!hasMicPermission) {
                                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            } else if (orbState == OrbState.ERROR) {
                                viewModel.reconnect()
                            } else {
                                viewModel.startSession()
                            }
                        },
                        enabled = primaryEnabled,
                        icon = if (orbState == OrbState.ERROR) Icons.Rounded.Refresh else Icons.Rounded.Mic,
                        contentDescription = if (orbState == OrbState.ERROR) "Reconnect live voice" else "Start live voice",
                        size = 68.dp,
                        iconSize = 30.dp,
                        containerBrush = Brush.linearGradient(
                            listOf(myra.accentSecondary, myra.accentPrimary)
                        ),
                        contentColor = Color.White,
                        borderColor = Color.White.copy(alpha = 0.42f),
                        restingElevation = 10.dp,
                        pulseHalo = primaryEnabled,
                        modifier = Modifier.testTag("voice_start_reconnect_button")
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    FloatingDockCaptionPill(
                        text = if (orbState == OrbState.ERROR) "Retry" else "Speak",
                        accentColor = myra.accentPrimary,
                        highlighted = true
                    )
                } else {
                    MyraFloatingCircleButton(
                        onClick = {
                            performChatHaptic(view, composeHaptic, ChatHapticCue.LIGHT_TAP, hapticEnabled)
                            viewModel.endSessionAndArchiveIfEnabled()
                        },
                        icon = Icons.Rounded.CallEnd,
                        contentDescription = "End live voice session",
                        size = 68.dp,
                        iconSize = 30.dp,
                        containerColor = myra.danger,
                        contentColor = Color.White,
                        borderColor = Color.White.copy(alpha = 0.35f),
                        restingElevation = 9.dp,
                        pulseHalo = true,
                        modifier = Modifier.testTag("voice_end_button")
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    FloatingDockCaptionPill(
                        text = "End",
                        accentColor = myra.danger,
                        highlighted = true
                    )
                }
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                MyraFloatingCircleButton(
                    onClick = {
                        performChatHaptic(view, composeHaptic, ChatHapticCue.LIGHT_TAP, hapticEnabled)
                        if (isCameraVisionActive) {
                            viewModel.setCameraVisionActive(false)
                        } else if (!hasCameraPermission) {
                            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                        } else {
                            viewModel.setCameraVisionActive(true)
                        }
                    },
                    enabled = isOnline && hasMicPermission,
                    icon = if (isCameraVisionActive) Icons.Rounded.VideocamOff else Icons.Rounded.Videocam,
                    contentDescription = if (isCameraVisionActive) "Turn off Camera Vision" else "Turn on Camera Vision",
                    size = 56.dp,
                    iconSize = 24.dp,
                    containerColor = if (isCameraVisionActive) {
                        myra.accentSecondary.copy(alpha = 0.16f)
                    } else {
                        MaterialTheme.colorScheme.surface.copy(alpha = 0.96f)
                    },
                    contentColor = if (isCameraVisionActive) myra.accentSecondary else MaterialTheme.colorScheme.onSurface,
                    borderColor = if (isCameraVisionActive) myra.accentSecondary else MaterialTheme.colorScheme.outlineVariant,
                    restingElevation = 6.dp,
                    modifier = Modifier.testTag("voice_camera_vision_button")
                )
                Spacer(modifier = Modifier.height(6.dp))
                FloatingDockCaptionPill(
                    text = if (isCameraVisionActive) "Cam On" else "Vision",
                    accentColor = if (isCameraVisionActive) myra.accentSecondary else MaterialTheme.colorScheme.onSurfaceVariant,
                    highlighted = isCameraVisionActive
                )
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                MyraFloatingCircleButton(
                    onClick = {
                        if (hasMicPermission && isOnline) {
                            performChatHaptic(view, composeHaptic, ChatHapticCue.LIGHT_TAP, hapticEnabled)
                            viewModel.reconnect()
                        }
                    },
                    enabled = isOnline && hasMicPermission,
                    icon = Icons.Rounded.Refresh,
                    contentDescription = "Reconnect session",
                    size = 56.dp,
                    iconSize = 24.dp,
                    restingElevation = 6.dp,
                    modifier = Modifier.testTag("voice_reconnect_button")
                )
                Spacer(modifier = Modifier.height(6.dp))
                FloatingDockCaptionPill(
                    text = "Refresh",
                    accentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    highlighted = false
                )
            }
        }
    }

    if (showQuickToolsSheet) {
        QuickToolsAndRoutinesSheet(
            onDismiss = { showQuickToolsSheet = false },
            onRunTool = { toolName, args ->
                viewModel.runQuickTool(toolName, args)
            },
            onCopyMessage = { msg ->
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            }
        )
    }

    fullscreenImagePair?.let { (imgUri, caption) ->
        ChatPhotoViewerDialog(
            imageUri = imgUri,
            caption = caption,
            onSaveToGallery = { target -> viewModel.saveVoiceMediaToGallery(target, isVideo = false) },
            onResolveShareUri = { target -> viewModel.resolveVoiceShareUri(target) },
            onDismiss = { fullscreenImagePair = null }
        )
    }

    fullscreenVideoPair?.let { (vidUri, caption) ->
        ChatVideoViewerDialog(
            videoUri = vidUri,
            caption = caption,
            onSaveToGallery = { target -> viewModel.saveVoiceMediaToGallery(target, isVideo = true) },
            onResolveShareUri = { target -> viewModel.resolveVoiceShareUri(target) },
            onDismiss = { fullscreenVideoPair = null }
        )
    }
}

@Composable
private fun AgentPulseStrip(digest: AgentDigestSummary) {
    val myra = MaterialTheme.myraColors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AgentMetricChip(
            icon = Icons.Rounded.CheckCircleOutline,
            label = "${digest.pendingTasksCount} Tasks",
            accent = myra.accentSecondary
        )
        AgentMetricChip(
            icon = Icons.Rounded.StickyNote2,
            label = "${digest.notesCount} Notes",
            accent = myra.accentTertiary
        )
        AgentMetricChip(
            icon = Icons.Rounded.NotificationsActive,
            label = "${digest.activeRemindersCount} Reminders",
            accent = myra.success
        )
        AgentMetricChip(
            icon = Icons.Rounded.Alarm,
            label = "${digest.activeAlarmsCount} Alarms",
            accent = myra.warning
        )
        AgentMetricChip(
            icon = Icons.Rounded.Schedule,
            label = "${digest.enabledAutomationsCount} Rules",
            accent = myra.accentPrimary
        )
    }
}

@Composable
private fun FloatingDockCaptionPill(
    text: String,
    accentColor: Color,
    highlighted: Boolean
) {
    val isDark = MaterialTheme.myraColors.isDark
    val pillBg = when {
        highlighted -> lerp(
            if (isDark) MaterialTheme.colorScheme.surfaceContainerHigh else Color.White,
            accentColor,
            if (isDark) 0.22f else 0.13f
        )
        isDark -> MaterialTheme.colorScheme.surfaceContainer
        else -> Color.White
    }
    val crispAccent = if (isDark) {
        lerp(accentColor, Color.White, 0.20f)
    } else {
        lerp(accentColor, Color(0xFF0F172A), 0.28f)
    }
    Surface(
        shape = CircleShape,
        color = pillBg,
        shadowElevation = if (highlighted) 3.dp else 1.5.dp,
        border = BorderStroke(
            width = 1.dp,
            color = if (highlighted) accentColor.copy(alpha = 0.38f) else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = if (highlighted) FontWeight.Bold else FontWeight.SemiBold
            ),
            color = crispAccent,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
        )
    }
}

@Composable
private fun AgentMetricChip(
    icon: ImageVector,
    label: String,
    accent: Color
) {
    val isDark = MaterialTheme.myraColors.isDark
    val chipBg = lerp(
        if (isDark) MaterialTheme.colorScheme.surfaceContainerHigh else Color.White,
        accent,
        if (isDark) 0.18f else 0.08f
    )
    val crispAccent = if (isDark) {
        lerp(accent, Color.White, 0.20f)
    } else {
        lerp(accent, Color(0xFF0F172A), 0.26f)
    }
    Surface(
        shape = CircleShape,
        color = chipBg,
        shadowElevation = if (isDark) 2.dp else 3.dp,
        border = BorderStroke(1.dp, accent.copy(alpha = if (isDark) 0.42f else 0.30f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = crispAccent,
                modifier = Modifier.size(13.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun VoiceCapabilitiesShowcase(
    language: String,
    modifier: Modifier = Modifier
) {
    val myra = MaterialTheme.myraColors
    Column(
        modifier = modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = "Speak naturally in $language — hands-free personal agent actions:",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        VoiceCapabilityHintTile(
            icon = Icons.Rounded.AutoAwesome,
            accent = myra.accentSecondary,
            title = "Daily Briefing, Tasks & Notes",
            example = "\"Give me my daily briefing\" or \"Add a task to review designs\""
        )
        VoiceCapabilityHintTile(
            icon = Icons.Rounded.Call,
            accent = myra.success,
            title = "Calls, Messages & Email",
            example = "\"Message Rahul on WhatsApp\" or \"Draft an email to HR\""
        )
        VoiceCapabilityHintTile(
            icon = Icons.Rounded.CalendarMonth,
            accent = myra.accentPrimary,
            title = "Calendar, Reminders & Alarms",
            example = "\"Schedule team sync tomorrow at 10 AM\" or \"Set a 15-min timer\""
        )
        VoiceCapabilityHintTile(
            icon = Icons.Rounded.PhotoCamera,
            accent = myra.accentTertiary,
            title = "Camera Vision & Screen Analysis",
            example = "\"What's in front of my camera?\" or \"Analyze my screen\""
        )
        VoiceCapabilityHintTile(
            icon = Icons.Rounded.Explore,
            accent = myra.warning,
            title = "Navigation, YouTube & Voice Control",
            example = "\"Navigate to airport\" or \"Play lofi music on YouTube\""
        )
    }
}

@Composable
private fun VoiceCapabilityHintTile(
    icon: ImageVector,
    accent: Color,
    title: String,
    example: String
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = accent.copy(alpha = 0.12f),
                modifier = Modifier.size(34.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                )
                Text(
                    text = example,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
