package com.example.onboarding

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.model.ModelCatalog
import com.example.personality.PersonalityMode
import com.example.presentation.components.MyraFloatingChip
import com.example.presentation.components.MyraFloatingCircleButton
import com.example.presentation.components.MyraFloatingOutlinedButton
import com.example.presentation.components.MyraGlassCard
import com.example.presentation.components.MyraLogoBadge
import com.example.presentation.components.StatusBadgePill
import com.example.ui.theme.myraColors
import com.example.voice.selection.VoiceCatalog
import com.example.voice.selection.VoiceCategory
import com.example.voice.selection.VoiceOption
import com.example.voice.selection.VoicePreviewState

@Composable
internal fun StepWelcomeProfile(
    displayName: String,
    email: String,
    onNameChange: (String) -> Unit
) {
    val myra = MaterialTheme.myraColors
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        MyraLogoBadge(size = 64.dp, pulse = true)
        Text("Welcome to MYRA", style = MaterialTheme.typography.headlineLarge)
        Text(
            text = "Let's personalize your profile and calibrate MYRA as your voice-first AI companion.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        MyraGlassCard(modifier = Modifier.fillMaxWidth(), highlighted = true) {
            Text("Your Identity", style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedTextField(
                value = displayName,
                onValueChange = onNameChange,
                label = { Text("How should MYRA call you?") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("onboarding_name_input")
            )
            if (email.isNotBlank()) {
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "Signed in as $email",
                    style = MaterialTheme.typography.labelSmall,
                    color = myra.accentSecondary
                )
            }
        }
    }
}

@Composable
internal fun StepVoiceIntro() {
    val myra = MaterialTheme.myraColors
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(Icons.Rounded.RecordVoiceOver, contentDescription = null, tint = myra.accentPrimary, modifier = Modifier.size(36.dp))
        Text("Voice-First Assistant", style = MaterialTheme.typography.headlineLarge)
        Text(
            text = "MYRA places real-time MYRA Live voice at the center of your experience while keeping Text Chat cleanly separated.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        MyraGlassCard(modifier = Modifier.fillMaxWidth(), highlighted = true) {
            Text("Voice Mode Capabilities", style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "• Natural two-way voice conversation with instant interruption\n" +
                    "• Real Android device actions (flashlight, Wi-Fi/Bluetooth checks, volume, apps)\n" +
                    "• Persistent reminders, alarms, timers & voice-managed automations\n" +
                    "• Independent Text Chat stays strictly text-only with zero hardware control",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StepVoiceLanguage(
    selected: String,
    autoDetect: Boolean,
    banglaEnglishMixed: Boolean,
    onSelect: (String) -> Unit,
    onAutoDetectChange: (Boolean) -> Unit,
    onMixedChange: (Boolean) -> Unit
) {
    val myra = MaterialTheme.myraColors
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(Icons.Rounded.Language, contentDescription = null, tint = myra.accentSecondary, modifier = Modifier.size(36.dp))
        Text("Voice & Companion Language", style = MaterialTheme.typography.headlineLarge)
        Text(
            text = "Choose your default voice language. MYRA natively supports Bangla, English, and Hindi.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            VoiceCatalog.primaryVoiceLanguages.forEach { lang ->
                MyraFloatingChip(
                    selected = lang.id.equals(selected, ignoreCase = true),
                    onClick = { onSelect(lang.id) },
                    label = lang.nativeLabel
                )
            }
        }
        MyraGlassCard(modifier = Modifier.fillMaxWidth()) {
            OnboardingToggleRow(
                title = "Auto-Detect Spoken Language",
                subtitle = "Switch naturally when you speak in another supported language",
                checked = autoDetect,
                onCheckedChange = onAutoDetectChange
            )
            OnboardingToggleRow(
                title = "Bangla-English Mixed Speech",
                subtitle = "Understand Banglish phrasing seamlessly during voice sessions",
                checked = banglaEnglishMixed,
                onCheckedChange = onMixedChange
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StepVoiceSelection(
    category: VoiceCategory,
    selectedVoice: VoiceOption,
    previewState: VoicePreviewState,
    onCategorySelect: (VoiceCategory) -> Unit,
    onVoiceSelect: (VoiceOption) -> Unit,
    onPreviewVoice: (VoiceOption) -> Unit,
    onClearPreviewError: () -> Unit = {}
) {
    val myra = MaterialTheme.myraColors
    val voices = if (category == VoiceCategory.MALE) VoiceCatalog.maleVoices else VoiceCatalog.femaleVoices
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = myra.accentPrimary, modifier = Modifier.size(36.dp))
        Text("Choose MYRA's Free Voice", style = MaterialTheme.typography.headlineLarge)
        Text(
            text = "Pick from ${VoiceCatalog.allVoices.size} free MYRA Live & Studio voices (${VoiceCatalog.maleVoices.size} Male · ${VoiceCatalog.femaleVoices.size} Female). Tap play to hear a sample.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            VoiceCategory.entries.forEach { cat ->
                val count = if (cat == VoiceCategory.MALE) VoiceCatalog.maleVoices.size else VoiceCatalog.femaleVoices.size
                MyraFloatingChip(
                    selected = category == cat,
                    onClick = { onCategorySelect(cat) },
                    label = "${cat.label} ($count)"
                )
            }
        }
        previewState.errorMessage?.let { err ->
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("onboarding_voice_preview_error"),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.errorContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onClearPreviewError) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Dismiss preview error",
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
        voices.forEach { voice ->
            val selected = voice.id == selectedVoice.id
            val isThisPreviewing = previewState.activeVoiceId == voice.id
            val isLoading = isThisPreviewing && previewState.isLoading
            val isPlaying = isThisPreviewing && previewState.isPlaying
            MyraGlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("onboarding_voice_option_${voice.id}"),
                highlighted = selected,
                onClick = { onVoiceSelect(voice) }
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
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = voice.slotLabel,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (selected) {
                            Icon(Icons.Rounded.CheckCircle, contentDescription = "Selected", tint = myra.accentPrimary)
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
                            modifier = Modifier.weight(1f).padding(end = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            StatusBadgePill(label = "FREE", accentColor = myra.success)
                            StatusBadgePill(label = voice.styleTag.uppercase(), accentColor = myra.accentPrimary)
                        }
                        Surface(
                            onClick = { onPreviewVoice(voice) },
                            shape = CircleShape,
                            color = if (isLoading || isPlaying) {
                                myra.accentPrimary.copy(alpha = if (myra.isDark) 0.24f else 0.14f)
                            } else if (myra.isDark) {
                                MaterialTheme.colorScheme.surfaceContainer
                            } else {
                                Color.White
                            },
                            border = BorderStroke(
                                1.dp,
                                if (isLoading || isPlaying) myra.accentPrimary.copy(alpha = 0.6f)
                                else MaterialTheme.colorScheme.outlineVariant
                            ),
                            shadowElevation = if (isLoading || isPlaying) 5.dp else 3.dp,
                            modifier = Modifier
                                .defaultMinSize(minWidth = 96.dp)
                                .minimumInteractiveComponentSize()
                                .testTag("onboarding_preview_${voice.id}")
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
                                        color = myra.accentPrimary
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "Stop",
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                        color = myra.accentPrimary,
                                        maxLines = 1
                                    )
                                } else {
                                    Icon(
                                        imageVector = if (isPlaying) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                                        contentDescription = if (isPlaying) "Stop preview" else "Preview ${voice.displayName}",
                                        tint = myra.accentPrimary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(5.dp))
                                    Text(
                                        text = if (isPlaying) "Stop" else "Preview",
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                        color = if (isPlaying) myra.accentPrimary else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1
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

@Composable
internal fun StepVoicePersonality(
    selectedMode: PersonalityMode,
    onModeSelect: (PersonalityMode) -> Unit
) {
    val myra = MaterialTheme.myraColors
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(Icons.Rounded.Psychology, contentDescription = null, tint = myra.accentPrimary, modifier = Modifier.size(36.dp))
        Text("MYRA Personality Mode", style = MaterialTheme.typography.headlineLarge)
        Text(
            text = "Choose one personality mode—MYRA automatically calibrates communication style, emotion, and voice delivery across Text Chat & Live Voice.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        PersonalityMode.entries.forEach { mode ->
            val selected = mode == selectedMode
            MyraGlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("onboarding_personality_${mode.name.lowercase()}"),
                highlighted = selected,
                onClick = { onModeSelect(mode) }
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = mode.displayName,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            StatusBadgePill(
                                label = if (selected) "LOCKED" else mode.shortBadge,
                                accentColor = if (selected) myra.accentPrimary else myra.accentSecondary
                            )
                        }
                        Text(
                            text = mode.modeDescription,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "${mode.communicationStyle} · ${mode.voiceStyle}",
                            style = MaterialTheme.typography.labelSmall,
                            color = myra.accentPrimary
                        )
                    }
                    if (selected) {
                        Icon(Icons.Rounded.CheckCircle, contentDescription = "Selected", tint = myra.accentPrimary)
                    }
                }
            }
        }
    }
}

@Composable
internal fun StepTextModelSetup(
    selectedModelId: String,
    optionalKey: String,
    isTesting: Boolean,
    testMessage: String?,
    onSelectModel: (String) -> Unit,
    onKeyChange: (String) -> Unit,
    onTestConnection: () -> Unit
) {
    val myra = MaterialTheme.myraColors
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(Icons.Rounded.Memory, contentDescription = null, tint = myra.accentSecondary, modifier = Modifier.size(36.dp))
        Text("Text Chat Model Setup", style = MaterialTheme.typography.headlineLarge)
        Text(
            text = "Firebase AI Logic + App Check powers Text Chat automatically without requiring an API key.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        ModelCatalog.textModels.forEach { model ->
            MyraGlassCard(
                modifier = Modifier.fillMaxWidth(),
                highlighted = model.id == selectedModelId,
                onClick = { onSelectModel(model.id) }
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("${model.displayName} · ${model.badge}", style = MaterialTheme.typography.titleMedium)
                        Text(model.description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (model.id == selectedModelId) {
                        Icon(Icons.Rounded.CheckCircle, contentDescription = "Selected", tint = myra.accentSecondary)
                    }
                }
            }
        }
        MyraGlassCard(modifier = Modifier.fillMaxWidth()) {
            StatusBadgePill(label = "FIREBASE AI LOGIC · READY", accentColor = myra.success)
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedTextField(
                value = optionalKey,
                onValueChange = onKeyChange,
                label = { Text("Optional Personal MYRA API Key (BYOK)") },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(10.dp))
            MyraFloatingOutlinedButton(
                text = "Test Text Model Connection",
                onClick = onTestConnection,
                enabled = !isTesting,
                isLoading = isTesting,
                accentColor = myra.accentSecondary,
                modifier = Modifier.fillMaxWidth()
            )
            if (!testMessage.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(testMessage, style = MaterialTheme.typography.bodyMedium, color = myra.accentSecondary)
            }
        }
    }
}

@Composable
internal fun StepVoiceModelSetup(
    selectedModelId: String,
    isTesting: Boolean,
    testMessage: String?,
    onSelectModel: (String) -> Unit,
    onTestConnection: () -> Unit
) {
    val myra = MaterialTheme.myraColors
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(Icons.Rounded.Key, contentDescription = null, tint = myra.accentPrimary, modifier = Modifier.size(36.dp))
        Text("Live Voice Model Setup", style = MaterialTheme.typography.headlineLarge)
        Text(
            text = "MYRA Live runs independently from Text Chat for real-time audio and tool execution.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        ModelCatalog.voiceModels.forEach { model ->
            MyraGlassCard(
                modifier = Modifier.fillMaxWidth(),
                highlighted = model.id == selectedModelId,
                onClick = { onSelectModel(model.id) }
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("${model.displayName} · ${model.badge}", style = MaterialTheme.typography.titleMedium)
                        Text(model.description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (model.id == selectedModelId) {
                        Icon(Icons.Rounded.CheckCircle, contentDescription = "Selected", tint = myra.accentPrimary)
                    }
                }
            }
        }
        MyraFloatingOutlinedButton(
            text = "Verify MYRA Live Voice Channel",
            onClick = onTestConnection,
            enabled = !isTesting,
            isLoading = isTesting,
            modifier = Modifier.fillMaxWidth()
        )
        if (!testMessage.isNullOrBlank()) {
            Text(testMessage, style = MaterialTheme.typography.bodyMedium, color = myra.accentSecondary)
        }
    }
}

@Composable
internal fun OnboardingToggleRow(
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
