package com.example.settings

import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.authentication.AuthErrorBanner
import com.example.domain.model.ModelCatalog
import com.example.domain.model.VadSensitivityLevel
import com.example.presentation.components.MyraFloatingChip
import com.example.presentation.components.MyraFloatingCircleButton
import com.example.presentation.components.MyraGlassCard
import com.example.presentation.components.StatusBadgePill
import com.example.ui.theme.myraColors
import com.example.voice.selection.AudioQualityPreference
import com.example.voice.selection.VoiceCatalog
import com.example.voice.selection.VoiceCategory

private enum class VoiceSettingsTab(val label: String) {
    VOICE("Voice"),
    LANGUAGE("Language"),
    AUDIO("Speed & Audio")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VoiceSettingsSubScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit,
    onOpenWakeWordSettings: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val myra = MaterialTheme.myraColors
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val previewState by viewModel.voicePreviewState.collectAsStateWithLifecycle()
    val wakeProfile by viewModel.wakeProfile.collectAsStateWithLifecycle()
    val enrolledSpeakerCount by viewModel.enrolledSpeakerCount.collectAsStateWithLifecycle()

    var selectedTab by remember { mutableStateOf(VoiceSettingsTab.VOICE) }
    var voiceCategoryFilter by remember {
        mutableStateOf<VoiceCategory?>(settings.activeVoiceOption.category)
    }
    var voiceSearchQuery by remember { mutableStateOf("") }
    var selectedStyleFilter by remember { mutableStateOf("All Styles") }

    DisposableEffect(Unit) {
        onDispose { viewModel.stopVoicePreview() }
    }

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
                        contentDescription = "Back",
                        size = 48.dp,
                        restingElevation = if (myra.isDark) 4.dp else 5.dp
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text("Voice & Audio Studio", style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold))
                        Text(
                            text = "${settings.activeVoiceOption.displayName} · ${settings.voiceLanguageSettings.defaultLanguage}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (!uiState.errorMessage.isNullOrBlank()) {
                AuthErrorBanner(uiState.errorMessage.orEmpty())
            }
            if (!uiState.feedbackMessage.isNullOrBlank()) {
                Text(uiState.feedbackMessage.orEmpty(), color = myra.success, style = MaterialTheme.typography.bodyMedium)
            }

            // Shortcut Banner to Dedicated Wake Word & Floating Orb Settings
            MyraGlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("voice_settings_to_wake_card"),
                onClick = onOpenWakeWordSettings
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = myra.accentPrimary.copy(alpha = 0.12f),
                        modifier = Modifier.size(38.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.RecordVoiceOver,
                                contentDescription = null,
                                tint = myra.accentPrimary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Wake Word & Floating Orb", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
                        val wakeSummary = when {
                            enrolledSpeakerCount > 0 ->
                                "$enrolledSpeakerCount speaker profile${if (enrolledSpeakerCount == 1) "" else "s"} enrolled · Manage wake & orb"
                            wakeProfile?.isComplete == true ->
                                "Voiceprint enrolled (10/10) · Manage wake & orb in Settings"
                            else ->
                                "Add voice profile & configure wake word & floating orb"
                        }
                        Text(
                            text = wakeSummary,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    StatusBadgePill(
                        label = if (settings.wakeWordAlwaysOnEnabled) "ON" else "OPEN",
                        accentColor = if (settings.wakeWordAlwaysOnEnabled) myra.success else myra.accentPrimary
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = "Open Wake Word Settings",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                VoiceSettingsTab.entries.forEach { tab ->
                    MyraFloatingChip(
                        selected = selectedTab == tab,
                        onClick = { selectedTab = tab },
                        label = tab.label,
                        modifier = Modifier.testTag("voice_tab_${tab.name.lowercase()}")
                    )
                }
            }

            when (selectedTab) {
                VoiceSettingsTab.VOICE -> {
                    val voices = remember(voiceCategoryFilter, voiceSearchQuery, selectedStyleFilter) {
                        VoiceCatalog.filterVoices(
                            category = voiceCategoryFilter,
                            query = voiceSearchQuery,
                            styleTag = selectedStyleFilter
                        )
                    }
                    MyraGlassCard(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("MYRA Free Voice Library", style = MaterialTheme.typography.titleMedium)
                            StatusBadgePill(
                                label = "${VoiceCatalog.allVoices.size} FREE",
                                accentColor = myra.success
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "All ${VoiceCatalog.allVoices.size} studio voices (${VoiceCatalog.maleVoices.size} Male · ${VoiceCatalog.femaleVoices.size} Female) work free with ${ModelCatalog.displayLabelForModel(settings.activeVoiceModel)}. Say 'Change to Male Voice 12' in Voice Mode.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        OutlinedTextField(
                            value = voiceSearchQuery,
                            onValueChange = { voiceSearchQuery = it },
                            placeholder = { Text("Search ${VoiceCatalog.allVoices.size} free voices by name or tone...") },
                            leadingIcon = {
                                Icon(Icons.Rounded.Search, contentDescription = null)
                            },
                            trailingIcon = {
                                if (voiceSearchQuery.isNotEmpty()) {
                                    IconButton(onClick = { voiceSearchQuery = "" }) {
                                        Icon(Icons.Rounded.Close, contentDescription = "Clear search")
                                    }
                                }
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(24.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("voice_search_input")
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            MyraFloatingChip(
                                selected = voiceCategoryFilter == null,
                                onClick = { voiceCategoryFilter = null },
                                label = "All (${VoiceCatalog.allVoices.size})",
                                modifier = Modifier.testTag("voice_cat_all")
                            )
                            VoiceCategory.entries.forEach { category ->
                                val count = if (category == VoiceCategory.MALE) {
                                    VoiceCatalog.maleVoices.size
                                } else {
                                    VoiceCatalog.femaleVoices.size
                                }
                                MyraFloatingChip(
                                    selected = voiceCategoryFilter == category,
                                    onClick = { voiceCategoryFilter = category },
                                    label = "${category.label} ($count)",
                                    modifier = Modifier.testTag("voice_cat_${category.name.lowercase()}")
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            VoiceCatalog.styleFilterOptions.forEach { styleOpt ->
                                MyraFloatingChip(
                                    selected = selectedStyleFilter == styleOpt,
                                    onClick = { selectedStyleFilter = styleOpt },
                                    label = styleOpt,
                                    modifier = Modifier.testTag("voice_style_${styleOpt.lowercase().replace(" ", "_")}")
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "Showing ${voices.size} of ${VoiceCatalog.allVoices.size} free voices",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    previewState.errorMessage?.let { err ->
                        VoicePreviewErrorBanner(
                            message = err,
                            onDismiss = { viewModel.clearVoicePreviewError() },
                            modifier = Modifier.testTag("voice_preview_error_banner")
                        )
                    }

                    if (voices.isEmpty()) {
                        MyraGlassCard(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = "No voices matched \"$voiceSearchQuery\". Clear search or style filter to view all ${VoiceCatalog.allVoices.size} free voices.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        voices.forEach { voice ->
                            val active = settings.activeVoiceOption.id == voice.id
                            val isPreviewing = previewState.activeVoiceId == voice.id
                            VoiceOptionPreviewCard(
                                voice = voice,
                                selected = active,
                                isLoading = isPreviewing && previewState.isLoading,
                                isPlaying = isPreviewing && previewState.isPlaying,
                                inlineError = if (isPreviewing) previewState.errorMessage else null,
                                onSelect = { viewModel.selectVoiceOption(voice) },
                                onPreviewClick = {
                                    if (isPreviewing && previewState.isLoading) {
                                        viewModel.stopVoicePreview()
                                    } else {
                                        viewModel.previewVoiceOption(voice)
                                    }
                                }
                            )
                        }
                    }
                }

                VoiceSettingsTab.LANGUAGE -> {
                    val langCfg = settings.voiceLanguageSettings
                    MyraGlassCard(modifier = Modifier.fillMaxWidth()) {
                        Text("Voice Language", style = MaterialTheme.typography.titleMedium)
                        Spacer(modifier = Modifier.height(8.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            VoiceCatalog.primaryVoiceLanguages.forEach { opt ->
                                MyraFloatingChip(
                                    selected = langCfg.defaultLanguage.equals(opt.id, ignoreCase = true),
                                    onClick = { viewModel.updateVoiceLanguageSettings(langCfg.copy(defaultLanguage = opt.id)) },
                                    label = opt.nativeLabel
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        VoiceToggleRow(
                            title = "Auto-Detect Spoken Language",
                            subtitle = "Match whichever supported language you speak in",
                            checked = langCfg.autoDetectLanguage,
                            onCheckedChange = { viewModel.updateVoiceLanguageSettings(langCfg.copy(autoDetectLanguage = it)) }
                        )
                        VoiceToggleRow(
                            title = "Multilingual Conversation",
                            subtitle = "Allow switching smoothly across Bangla, English, and Hindi",
                            checked = langCfg.multilingualConversation,
                            onCheckedChange = { viewModel.updateVoiceLanguageSettings(langCfg.copy(multilingualConversation = it)) }
                        )
                        VoiceToggleRow(
                            title = "Bangla-English Mixed Speech",
                            subtitle = "Understand mixed Banglish queries naturally",
                            checked = langCfg.banglaEnglishMixedSpeech,
                            onCheckedChange = { viewModel.updateVoiceLanguageSettings(langCfg.copy(banglaEnglishMixedSpeech = it)) }
                        )
                        VoiceToggleRow(
                            title = "Regional Pronunciation & Response Boost",
                            subtitle = "Prefer localized pronunciation for Bangla and Hindi names",
                            checked = langCfg.regionalPronunciationBoost,
                            onCheckedChange = { viewModel.updateVoiceLanguageSettings(langCfg.copy(regionalPronunciationBoost = it)) }
                        )
                    }
                }

                VoiceSettingsTab.AUDIO -> {
                    var speed by remember(settings.speakingSpeed) { mutableFloatStateOf(settings.speakingSpeed) }
                    var volume by remember(settings.voiceOutputVolume) { mutableFloatStateOf(settings.voiceOutputVolume) }
                    var micGain by remember(settings.micSensitivityGain) { mutableFloatStateOf(settings.micSensitivityGain) }
                    val nsSupported = remember { NoiseSuppressor.isAvailable() }
                    val aecSupported = remember { AcousticEchoCanceler.isAvailable() }
                    val agcSupported = remember { AutomaticGainControl.isAvailable() }

                    MyraGlassCard(modifier = Modifier.fillMaxWidth()) {
                        Text("Speaking Speed & Audio Output", style = MaterialTheme.typography.titleMedium)
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("Speaking Speed: ${"%.2f".format(speed)}x", style = MaterialTheme.typography.bodyMedium)
                        Slider(
                            value = speed,
                            onValueChange = { speed = it },
                            onValueChangeFinished = {
                                viewModel.updateVoiceAudioPreferences(
                                    speed, volume, micGain, settings.audioQuality,
                                    settings.vadSensitivity, settings.interruptionEnabled,
                                    settings.autoGainControl, settings.noiseSuppressionEnabled,
                                    settings.echoCancellationEnabled, settings.backgroundListeningEnabled,
                                    settings.wakePhraseEnabled
                                )
                            },
                            valueRange = 0.75f..1.5f
                        )

                        Text("Audio Response Volume: ${(volume * 100).toInt()}%", style = MaterialTheme.typography.bodyMedium)
                        Slider(
                            value = volume,
                            onValueChange = { volume = it },
                            onValueChangeFinished = {
                                viewModel.updateVoiceAudioPreferences(
                                    speed, volume, micGain, settings.audioQuality,
                                    settings.vadSensitivity, settings.interruptionEnabled,
                                    settings.autoGainControl, settings.noiseSuppressionEnabled,
                                    settings.echoCancellationEnabled, settings.backgroundListeningEnabled,
                                    settings.wakePhraseEnabled
                                )
                            },
                            valueRange = 0.1f..1.5f
                        )

                        Text("Microphone Sensitivity Gain: ${"%.2f".format(micGain)}x", style = MaterialTheme.typography.bodyMedium)
                        Slider(
                            value = micGain,
                            onValueChange = { micGain = it },
                            onValueChangeFinished = {
                                viewModel.updateVoiceAudioPreferences(
                                    speed, volume, micGain, settings.audioQuality,
                                    settings.vadSensitivity, settings.interruptionEnabled,
                                    settings.autoGainControl, settings.noiseSuppressionEnabled,
                                    settings.echoCancellationEnabled, settings.backgroundListeningEnabled,
                                    settings.wakePhraseEnabled
                                )
                            },
                            valueRange = 0.5f..2.0f
                        )
                    }

                    MyraGlassCard(modifier = Modifier.fillMaxWidth()) {
                        Text("Audio Quality & Speech Detection", style = MaterialTheme.typography.titleMedium)
                        Spacer(modifier = Modifier.height(8.dp))
                        AudioQualityPreference.entries.forEach { q ->
                            val active = settings.audioQuality == q
                            MyraGlassCard(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 3.dp),
                                highlighted = active,
                                onClick = {
                                    viewModel.updateVoiceAudioPreferences(
                                        speed, volume, micGain, q,
                                        settings.vadSensitivity, settings.interruptionEnabled,
                                        settings.autoGainControl, settings.noiseSuppressionEnabled,
                                        settings.echoCancellationEnabled, settings.backgroundListeningEnabled,
                                        settings.wakePhraseEnabled
                                    )
                                }
                            ) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(q.label, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                                        Text(q.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    if (active) Icon(Icons.Rounded.CheckCircle, contentDescription = "Selected", tint = myra.accentPrimary)
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            VadSensitivityLevel.entries.forEach { level ->
                                val active = settings.vadSensitivity == level
                                MyraFloatingChip(
                                    selected = active,
                                    onClick = {
                                        viewModel.updateVoiceAudioPreferences(
                                            speed, volume, micGain, settings.audioQuality,
                                            level, settings.interruptionEnabled,
                                            settings.autoGainControl, settings.noiseSuppressionEnabled,
                                            settings.echoCancellationEnabled, settings.backgroundListeningEnabled,
                                            settings.wakePhraseEnabled
                                        )
                                    },
                                    label = level.label
                                )
                            }
                        }

                        VoiceToggleRow(
                            title = "Interrupt Response (Barge-In)",
                            subtitle = "Interrupt MYRA immediately when you begin speaking",
                            checked = settings.interruptionEnabled,
                            onCheckedChange = {
                                viewModel.updateVoiceAudioPreferences(
                                    speed, volume, micGain, settings.audioQuality,
                                    settings.vadSensitivity, it,
                                    settings.autoGainControl, settings.noiseSuppressionEnabled,
                                    settings.echoCancellationEnabled, settings.backgroundListeningEnabled,
                                    settings.wakePhraseEnabled
                                )
                            }
                        )
                        if (nsSupported) {
                            VoiceToggleRow(
                                title = "Hardware Noise Suppression",
                                subtitle = "Reduce ambient background noise during capture",
                                checked = settings.noiseSuppressionEnabled,
                                onCheckedChange = {
                                    viewModel.updateVoiceAudioPreferences(
                                        speed, volume, micGain, settings.audioQuality,
                                        settings.vadSensitivity, settings.interruptionEnabled,
                                        settings.autoGainControl, it,
                                        settings.echoCancellationEnabled, settings.backgroundListeningEnabled,
                                        settings.wakePhraseEnabled
                                    )
                                }
                            )
                        }
                        if (aecSupported) {
                            VoiceToggleRow(
                                title = "Hardware Echo Cancellation",
                                subtitle = "Prevent speaker output from feeding back into microphone",
                                checked = settings.echoCancellationEnabled,
                                onCheckedChange = {
                                    viewModel.updateVoiceAudioPreferences(
                                        speed, volume, micGain, settings.audioQuality,
                                        settings.vadSensitivity, settings.interruptionEnabled,
                                        settings.autoGainControl, settings.noiseSuppressionEnabled,
                                        it, settings.backgroundListeningEnabled,
                                        settings.wakePhraseEnabled
                                    )
                                }
                            )
                        }
                        if (agcSupported) {
                            VoiceToggleRow(
                                title = "Automatic Gain Control (AGC)",
                                subtitle = "Hardware mic level normalization",
                                checked = settings.autoGainControl,
                                onCheckedChange = {
                                    viewModel.updateVoiceAudioPreferences(
                                        speed, volume, micGain, settings.audioQuality,
                                        settings.vadSensitivity, settings.interruptionEnabled,
                                        it, settings.noiseSuppressionEnabled,
                                        settings.echoCancellationEnabled, settings.backgroundListeningEnabled,
                                        settings.wakePhraseEnabled
                                    )
                                }
                            )
                        }
                        VoiceToggleRow(
                            title = "Background Voice Service",
                            subtitle = "Keep Live Voice active with foreground microphone notification",
                            checked = settings.backgroundListeningEnabled,
                            onCheckedChange = {
                                viewModel.updateVoiceAudioPreferences(
                                    speed, volume, micGain, settings.audioQuality,
                                    settings.vadSensitivity, settings.interruptionEnabled,
                                    settings.autoGainControl, settings.noiseSuppressionEnabled,
                                    settings.echoCancellationEnabled, it,
                                    settings.wakePhraseEnabled
                                )
                            }
                        )
                    }

                    MyraGlassCard(modifier = Modifier.fillMaxWidth()) {
                        Text("Voice Action Authorization Policy", style = MaterialTheme.typography.titleMedium)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Control whether voice commands can auto-publish posts or require confirmation before public comments and shares. Say 'Myra Stop' anytime to cancel.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        VoiceToggleRow(
                            title = "Automatic Social Publishing",
                            subtitle = "Allow MYRA voice commands to click Publish automatically on prepared posts",
                            checked = settings.socialAutoPublishEnabled,
                            onCheckedChange = {
                                viewModel.setSocialAutomationPolicy(autoPublishEnabled = it)
                            }
                        )
                        VoiceToggleRow(
                            title = "Confirm Public Actions",
                            subtitle = "Ask voice confirmation before publishing public posts, comments, or shares",
                            checked = settings.socialConfirmPublicActions,
                            onCheckedChange = {
                                viewModel.setSocialAutomationPolicy(confirmPublicActions = it)
                            }
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun VoiceToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun VoiceOptionPreviewCard(
    voice: com.example.voice.selection.VoiceOption,
    selected: Boolean,
    isLoading: Boolean,
    isPlaying: Boolean,
    inlineError: String?,
    onSelect: () -> Unit,
    onPreviewClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val myra = MaterialTheme.myraColors
    val crispAccent = if (myra.isDark) {
        lerp(myra.accentPrimary, Color.White, 0.18f)
    } else {
        lerp(myra.accentPrimary, Color(0xFF075985), 0.52f)
    }
    val previewActive = isLoading || isPlaying
    val pillBg = if (previewActive) {
        if (myra.isDark) {
            lerp(MaterialTheme.colorScheme.surfaceContainer, myra.accentPrimary, 0.24f)
        } else {
            lerp(Color.White, myra.accentPrimary, 0.14f)
        }
    } else {
        if (myra.isDark) MaterialTheme.colorScheme.surfaceContainer else Color.White
    }

    MyraGlassCard(
        modifier = modifier
            .fillMaxWidth()
            .testTag("voice_option_${voice.id}"),
        highlighted = selected || previewActive,
        onClick = onSelect
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = voice.displayName,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${voice.slotLabel} · ${voice.category.label}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (selected) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = "Active voice",
                        tint = myra.accentPrimary,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            Text(
                text = voice.toneDescription,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                FlowRow(
                    modifier = Modifier.weight(1f).padding(end = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    StatusBadgePill(
                        label = "FREE",
                        accentColor = myra.success
                    )
                    StatusBadgePill(
                        label = voice.styleTag.uppercase(),
                        accentColor = myra.accentPrimary
                    )
                }

                Surface(
                    onClick = onPreviewClick,
                    shape = CircleShape,
                    color = pillBg,
                    border = BorderStroke(
                        1.dp,
                        if (previewActive) crispAccent.copy(alpha = 0.58f) else MaterialTheme.colorScheme.outlineVariant
                    ),
                    shadowElevation = if (previewActive) 5.dp else 3.dp,
                    modifier = Modifier
                        .defaultMinSize(minWidth = 104.dp)
                        .minimumInteractiveComponentSize()
                        .testTag("preview_${voice.id}")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        if (isLoading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = crispAccent
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Stop",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = crispAccent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        } else {
                            Icon(
                                imageVector = if (isPlaying) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                                contentDescription = if (isPlaying) "Stop preview" else "Preview ${voice.displayName}",
                                tint = crispAccent,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (isPlaying) "Stop" else "Preview",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = if (isPlaying) crispAccent else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            if (!inlineError.isNullOrBlank()) {
                Text(
                    text = inlineError,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

@Composable
internal fun VoicePreviewErrorBanner(
    message: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onDismiss) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Dismiss preview error",
                    tint = MaterialTheme.colorScheme.onErrorContainer
                )
            }
        }
    }
}
