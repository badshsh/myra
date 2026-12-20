package com.example.settings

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.model.ModelCatalog
import com.example.presentation.components.MyraFloatingActionPill
import com.example.presentation.components.MyraFloatingCircleButton
import com.example.presentation.components.MyraFloatingOutlinedButton
import com.example.presentation.components.MyraGlassCard
import com.example.presentation.components.MyraPrimaryButton
import com.example.presentation.components.StatusBadgePill
import com.example.ui.theme.myraColors
import kotlin.math.roundToInt

@Composable
fun AiModelSettingsScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit,
    onOpenVoiceSettings: () -> Unit,
    onOpenLanguageSettings: () -> Unit,
    onOpenApiKeySettings: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val myra = MaterialTheme.myraColors

    var selectedTextModel by remember(settings.textModelId) { mutableStateOf(settings.textModelId) }
    var customTextModel by remember(settings.customTextModelId) { mutableStateOf(settings.customTextModelId) }
    var useCustomText by remember(settings.useCustomTextModel) { mutableStateOf(settings.useCustomTextModel) }
    var temperature by remember(settings.temperature) { mutableFloatStateOf(settings.temperature) }
    var maxTokens by remember(settings.maxOutputTokens) { mutableIntStateOf(settings.maxOutputTokens) }

    var selectedVoiceModel by remember(settings.voiceModelId) { mutableStateOf(settings.voiceModelId) }
    var customVoiceModel by remember(settings.customVoiceModelId) { mutableStateOf(settings.customVoiceModelId) }
    var useCustomVoice by remember(settings.useCustomVoiceModel) { mutableStateOf(settings.useCustomVoiceModel) }

    Column(modifier = modifier.fillMaxSize()) {
        Surface(
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
            tonalElevation = 0.dp
        ) {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    MyraFloatingCircleButton(
                        onClick = onBack,
                        icon = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back to settings",
                        size = 48.dp,
                        restingElevation = if (myra.isDark) 4.dp else 5.dp,
                        modifier = Modifier.testTag("ai_models_back_button")
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "AI Model Settings",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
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
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // TEXT MODEL SECTION
            MyraGlassCard(modifier = Modifier.fillMaxWidth(), highlighted = true) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp)
                    ) {
                        Icon(Icons.Rounded.Memory, contentDescription = null, tint = myra.accentSecondary)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Text Chat Model",
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    StatusBadgePill(
                        label = when (uiState.textTestSuccess) {
                            true -> "CONNECTED"
                            false -> "CHECK FAILED"
                            null -> "ACTIVE"
                        },
                        accentColor = when (uiState.textTestSuccess) {
                            true -> myra.success
                            false -> myra.danger
                            null -> myra.accentSecondary
                        }
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Configured independently from MYRA Live Voice. Default low-latency model: ${ModelCatalog.displayLabelForModel(ModelCatalog.DEFAULT_TEXT_MODEL)}.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(modifier = Modifier.height(12.dp))
                ModelCatalog.textModels.forEach { option ->
                    val active = !useCustomText && selectedTextModel == option.id
                    MyraGlassCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        highlighted = active,
                        onClick = {
                            selectedTextModel = option.id
                            useCustomText = false
                        }
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "${option.displayName} · ${option.badge}",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                                )
                                Text(
                                    if (option.supportsImages) "Vision + Text · Cloud AI" else "Text Only · Cloud AI",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = myra.accentSecondary
                                )
                                Text(
                                    option.description,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (active) {
                                Icon(Icons.Rounded.CheckCircle, contentDescription = "Selected", tint = myra.accentSecondary)
                            }
                        }
                    }
                }

            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Use Custom Text Model ID",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp)
                )
                Switch(checked = useCustomText, onCheckedChange = { useCustomText = it })
            }
            if (useCustomText) {
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = customTextModel,
                    onValueChange = { customTextModel = it },
                    label = { Text("Custom MYRA Model ID") },
                    placeholder = { Text("e.g. myra-3.1-flash-lite") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "Temperature: ${"%.2f".format(temperature)}",
                style = MaterialTheme.typography.titleMedium
            )
            Slider(
                value = temperature,
                onValueChange = { temperature = it },
                valueRange = 0f..2f
            )

            Text(
                text = "Maximum Output Tokens: $maxTokens",
                style = MaterialTheme.typography.titleMedium
            )
            Slider(
                value = maxTokens.toFloat(),
                onValueChange = { maxTokens = (it / 128f).roundToInt() * 128 },
                valueRange = 256f..8192f
            )

            Spacer(modifier = Modifier.height(10.dp))
            MyraPrimaryButton(
                text = "Save Text Model Settings",
                onClick = {
                    viewModel.updateTextModelConfig(
                        modelId = selectedTextModel,
                        customModelId = customTextModel,
                        useCustomModel = useCustomText,
                        temperature = temperature,
                        maxOutputTokens = maxTokens
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("save_text_model_button")
            )

            Spacer(modifier = Modifier.height(8.dp))
            MyraFloatingOutlinedButton(
                text = "Test Text Model",
                onClick = {
                    viewModel.updateTextModelConfig(
                        selectedTextModel,
                        customTextModel,
                        useCustomText,
                        temperature,
                        maxTokens
                    )
                    viewModel.testTextConnection()
                },
                enabled = !uiState.isTestingTextModel,
                isLoading = uiState.isTestingTextModel,
                accentColor = myra.accentSecondary,
                modifier = Modifier.fillMaxWidth()
            )

            uiState.textTestResult?.let { msg ->
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = msg,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (uiState.textTestSuccess == true) myra.success else myra.danger
                )
            }
        }

        // VOICE MODEL SECTION
        MyraGlassCard(modifier = Modifier.fillMaxWidth(), highlighted = true) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp)
                ) {
                    Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = myra.accentPrimary)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "MYRA Live Voice Model",
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                StatusBadgePill(
                    label = when (uiState.voiceTestSuccess) {
                        true -> "LIVE READY"
                        false -> "CHECK FAILED"
                        null -> "INDEPENDENT"
                    },
                    accentColor = when (uiState.voiceTestSuccess) {
                        true -> myra.success
                        false -> myra.danger
                        null -> myra.accentPrimary
                    }
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Choose from ${ModelCatalog.voiceModels.size} free voice & speech models (${ModelCatalog.liveVoiceModels.size} Live Duplex + ${ModelCatalog.ttsVoiceModels.size} Flash TTS) across all ${com.example.voice.selection.VoiceCatalog.allVoices.size} studio voices.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "REAL-TIME LIVE VOICE MODELS (FREE)",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                color = myra.accentPrimary
            )
            Spacer(modifier = Modifier.height(4.dp))
            ModelCatalog.liveVoiceModels.forEach { option ->
                val active = !useCustomVoice && selectedVoiceModel == option.id
                MyraGlassCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .testTag("voice_model_${option.id}"),
                    highlighted = active,
                    onClick = {
                        selectedVoiceModel = option.id
                        useCustomVoice = false
                    }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "${option.displayName} · ${option.badge}",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                            )
                            Text(
                                "Bidirectional Native Audio · Live Tools · Free Tier",
                                style = MaterialTheme.typography.labelSmall,
                                color = myra.accentPrimary
                            )
                            Text(
                                option.description,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (active) {
                            Icon(Icons.Rounded.CheckCircle, contentDescription = "Selected", tint = myra.accentPrimary)
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "FREE SPEECH & FLASH TTS MODELS (NO BILLING)",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                color = myra.success
            )
            Spacer(modifier = Modifier.height(4.dp))
            ModelCatalog.ttsVoiceModels.forEach { option ->
                val active = !useCustomVoice && selectedVoiceModel == option.id
                MyraGlassCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .testTag("voice_model_${option.id}"),
                    highlighted = active,
                    onClick = {
                        selectedVoiceModel = option.id
                        useCustomVoice = false
                    }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "${option.displayName} · ${option.badge}",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                            )
                            Text(
                                "Expressive Speech & Alerts · Billing Not Required",
                                style = MaterialTheme.typography.labelSmall,
                                color = myra.success
                            )
                            Text(
                                option.description,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (active) {
                            Icon(Icons.Rounded.CheckCircle, contentDescription = "Selected", tint = myra.accentPrimary)
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Use Custom Live Model ID",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp)
                )
                Switch(checked = useCustomVoice, onCheckedChange = { useCustomVoice = it })
            }
            if (useCustomVoice) {
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = customVoiceModel,
                    onValueChange = { customVoiceModel = it },
                    label = { Text("Custom MYRA Live Model ID") },
                    placeholder = { Text("e.g. myra-3.1-live-voice") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Spacer(modifier = Modifier.height(12.dp))
            MyraPrimaryButton(
                text = "Save Live Voice Model",
                onClick = {
                    viewModel.updateVoiceModelConfig(
                        voiceModelId = selectedVoiceModel,
                        customVoiceModelId = customVoiceModel,
                        useCustomVoiceModel = useCustomVoice,
                        voicePreset = settings.voicePreset,
                        vadSensitivity = settings.vadSensitivity,
                        interruptionEnabled = settings.interruptionEnabled,
                        autoGainControl = settings.autoGainControl
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("save_voice_model_button")
            )

            Spacer(modifier = Modifier.height(8.dp))
            MyraFloatingOutlinedButton(
                text = "Test MYRA Live Connection",
                onClick = {
                    viewModel.updateVoiceModelConfig(
                        selectedVoiceModel,
                        customVoiceModel,
                        useCustomVoice,
                        settings.voicePreset,
                        settings.vadSensitivity,
                        settings.interruptionEnabled,
                        settings.autoGainControl
                    )
                    viewModel.testVoiceConnection()
                },
                enabled = !uiState.isTestingVoiceModel,
                isLoading = uiState.isTestingVoiceModel,
                modifier = Modifier.fillMaxWidth()
            )

            uiState.voiceTestResult?.let { msg ->
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = msg,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (uiState.voiceTestSuccess == true) myra.success else myra.danger
                )
            }

            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MyraFloatingActionPill(
                    label = settings.activeVoiceOption.displayName,
                    icon = Icons.Rounded.GraphicEq,
                    trailingIcon = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    onClick = onOpenVoiceSettings,
                    modifier = Modifier.weight(1f)
                )
                MyraFloatingActionPill(
                    label = settings.voiceLanguageSettings.defaultLanguage,
                    icon = Icons.Rounded.Language,
                    trailingIcon = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    accentColor = myra.accentSecondary,
                    onClick = onOpenLanguageSettings,
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            MyraFloatingActionPill(
                label = "API Keys & BYOK Routing",
                icon = Icons.Rounded.Key,
                trailingIcon = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                accentColor = myra.accentPrimary,
                onClick = onOpenApiKeySettings,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("ai_models_open_api_keys_button")
            )
        }

        // NANO BANANA IMAGE MODEL SECTION (LINKED TO PROFILE)
        MyraGlassCard(modifier = Modifier.fillMaxWidth(), highlighted = true) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp)
                ) {
                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = myra.accentTertiary)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Nano Banana Image AI",
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                StatusBadgePill(label = "LINKED TO PROFILE", accentColor = myra.success)
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Synced across Text Chat, Photo Editing & Profile preferences.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(10.dp))
            ModelCatalog.imageModels.forEach { option ->
                val active = settings.imageModelId == option.id
                MyraGlassCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .testTag("image_model_${option.id}"),
                    highlighted = active,
                    onClick = { viewModel.setImageModelId(option.id) }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "${option.displayName} · ${option.badge}",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                            )
                            Text(
                                option.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (active) {
                            Icon(Icons.Rounded.CheckCircle, contentDescription = "Selected", tint = myra.accentTertiary)
                        }
                    }
                }
            }
        }

        uiState.feedbackMessage?.let { msg ->
            Box(modifier = Modifier.padding(bottom = 8.dp)) {
                Text(msg, color = myra.success, style = MaterialTheme.typography.bodyMedium)
            }
        }
        }
    }
}
