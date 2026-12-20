package com.example.settings

import android.text.format.DateUtils
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.authentication.AuthErrorBanner
import com.example.domain.model.ApiRoutingMode
import com.example.domain.model.KeyHealthStatus
import com.example.presentation.components.MyraFloatingChip
import com.example.presentation.components.MyraFloatingCircleButton
import com.example.presentation.components.MyraFloatingOutlinedButton
import com.example.presentation.components.MyraGlassCard
import com.example.presentation.components.MyraPrimaryButton
import com.example.presentation.components.StatusBadgePill
import com.example.security.ApiKeyCloudSyncPhase
import com.example.security.ApiKeySyncUiStatus
import com.example.ui.theme.myraColors

@Composable
fun ApiKeySettingsSubScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val syncStatus by viewModel.apiKeySyncStatus.collectAsStateWithLifecycle()
    val isGuest by viewModel.isGuest.collectAsStateWithLifecycle()
    val userProfile by viewModel.userProfile.collectAsStateWithLifecycle()
    val myra = MaterialTheme.myraColors

    var textKeyInput by remember { mutableStateOf("") }
    var voiceKeyInput by remember { mutableStateOf("") }
    var showTextKey by remember { mutableStateOf(false) }
    var showVoiceKey by remember { mutableStateOf(false) }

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
                        modifier = Modifier.testTag("api_keys_back_button")
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "API Keys & Routing",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                        )
                        Text(
                            text = "Android Keystore encrypted BYOK & Cloud AI routing",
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
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (!uiState.errorMessage.isNullOrBlank()) {
                AuthErrorBanner(uiState.errorMessage.orEmpty())
            }
            if (!uiState.feedbackMessage.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = myra.success.copy(alpha = 0.10f),
                    border = BorderStroke(1.dp, myra.success.copy(alpha = 0.30f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = "Status",
                            tint = myra.success
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = uiState.feedbackMessage.orEmpty(),
                            color = myra.success,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }

            // SECURITY OVERVIEW CARD
            MyraGlassCard(modifier = Modifier.fillMaxWidth(), highlighted = true) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Lock, contentDescription = null, tint = myra.accentPrimary)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Hardware-Backed Vault", style = MaterialTheme.typography.titleMedium)
                    }
                    StatusBadgePill(
                        label = "AES-256 KEYSTORE",
                        accentColor = myra.success
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "MYRA works out of the box with Firebase AI Logic (App Check). Optionally add your own Gemini ('AIza...') or OpenRouter ('sk-or-...') key for Text Chat, or a Gemini key for Live Voice.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // FIREBASE CLOUD KEY SYNC CARD
            FirebaseApiKeySyncCard(
                syncEnabled = settings.apiKeyCloudSyncEnabled,
                syncStatus = syncStatus,
                isGuest = isGuest,
                accountEmail = userProfile?.email.orEmpty(),
                onToggleSync = viewModel::setApiKeyCloudSyncEnabled,
                onSyncNow = viewModel::syncApiKeysNow,
                onDeleteCloudBackup = viewModel::deleteCloudApiKeyBackup
            )

            // TEXT CHAT API KEY SECTION
            ApiKeySectionCard(
                title = "Text Chat API Key",
                subtitle = "Supports Gemini ('AIza...') or OpenRouter ('sk-or-...') keys for Text Chat.",
                icon = Icons.Rounded.Memory,
                routingMode = settings.textRoutingMode,
                keyHealthStatus = settings.textKeyStatus,
                hasSavedKey = uiState.hasTextKey,
                maskedKey = uiState.maskedTextKey,
                keyInput = textKeyInput,
                onKeyInputChange = { textKeyInput = it },
                showKey = showTextKey,
                onToggleShowKey = { showTextKey = !showTextKey },
                isTesting = uiState.isTestingTextModel,
                testResult = uiState.textTestResult,
                testSuccess = uiState.textTestSuccess,
                placeholder = "Paste AIza... or sk-or-... key",
                onSelectRouting = viewModel::setTextRoutingMode,
                onSaveKey = {
                    viewModel.saveTextApiKey(textKeyInput)
                    textKeyInput = ""
                },
                onTestKey = viewModel::testStoredTextKey,
                onRemoveKey = {
                    viewModel.removeTextApiKey()
                    textKeyInput = ""
                },
                inputTag = "api_text_key_input",
                saveButtonTag = "api_save_text_key_button",
                testButtonTag = "api_test_text_key_button",
                removeButtonTag = "api_remove_text_key_button",
                cloudChipTag = "api_text_routing_cloud",
                byokChipTag = "api_text_routing_byok"
            )

            // LIVE VOICE API KEY SECTION
            ApiKeySectionCard(
                title = "Live Voice API Key",
                subtitle = "Optional Gemini key ('AIza...') for Live Voice diagnostics & custom routing.",
                icon = Icons.Rounded.GraphicEq,
                routingMode = settings.voiceRoutingMode,
                keyHealthStatus = settings.voiceKeyStatus,
                hasSavedKey = uiState.hasVoiceKey,
                maskedKey = uiState.maskedVoiceKey,
                keyInput = voiceKeyInput,
                onKeyInputChange = { voiceKeyInput = it },
                showKey = showVoiceKey,
                onToggleShowKey = { showVoiceKey = !showVoiceKey },
                isTesting = uiState.isTestingVoiceModel,
                testResult = uiState.voiceTestResult,
                testSuccess = uiState.voiceTestSuccess,
                placeholder = "Paste AIza... Gemini key",
                onSelectRouting = viewModel::setVoiceRoutingMode,
                onSaveKey = {
                    viewModel.saveVoiceApiKey(voiceKeyInput)
                    voiceKeyInput = ""
                },
                onTestKey = viewModel::testStoredVoiceKey,
                onRemoveKey = {
                    viewModel.removeVoiceApiKey()
                    voiceKeyInput = ""
                },
                inputTag = "api_voice_key_input",
                saveButtonTag = "api_save_voice_key_button",
                testButtonTag = "api_test_voice_key_button",
                removeButtonTag = "api_remove_voice_key_button",
                cloudChipTag = "api_voice_routing_cloud",
                byokChipTag = "api_voice_routing_byok"
            )

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ApiKeySectionCard(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    routingMode: ApiRoutingMode,
    keyHealthStatus: KeyHealthStatus,
    hasSavedKey: Boolean,
    maskedKey: String,
    keyInput: String,
    onKeyInputChange: (String) -> Unit,
    showKey: Boolean,
    onToggleShowKey: () -> Unit,
    isTesting: Boolean,
    testResult: String?,
    testSuccess: Boolean?,
    placeholder: String,
    onSelectRouting: (ApiRoutingMode) -> Unit,
    onSaveKey: () -> Unit,
    onTestKey: () -> Unit,
    onRemoveKey: () -> Unit,
    inputTag: String,
    saveButtonTag: String,
    testButtonTag: String,
    removeButtonTag: String,
    cloudChipTag: String,
    byokChipTag: String
) {
    val myra = MaterialTheme.myraColors
    val badgeColor = when (keyHealthStatus) {
        KeyHealthStatus.VERIFIED -> myra.success
        KeyHealthStatus.VALID_FORMAT -> myra.accentSecondary
        KeyHealthStatus.INVALID -> myra.danger
        KeyHealthStatus.NOT_CONFIGURED -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    MyraGlassCard(
        modifier = Modifier.fillMaxWidth(),
        highlighted = routingMode == ApiRoutingMode.CUSTOM_USER_KEY
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Icon(icon, contentDescription = null, tint = myra.accentSecondary)
                Spacer(modifier = Modifier.width(8.dp))
                Text(title, style = MaterialTheme.typography.titleLarge)
            }
            StatusBadgePill(
                label = keyHealthStatus.label.uppercase(),
                accentColor = badgeColor
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = "Routing Mode",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(modifier = Modifier.height(6.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            MyraFloatingChip(
                label = "Cloud AI (Default)",
                selected = routingMode == ApiRoutingMode.FIREBASE_AI_LOGIC,
                onClick = { onSelectRouting(ApiRoutingMode.FIREBASE_AI_LOGIC) },
                modifier = Modifier.testTag(cloudChipTag)
            )
            MyraFloatingChip(
                label = "Personal Key (BYOK)",
                selected = routingMode == ApiRoutingMode.CUSTOM_USER_KEY,
                onClick = { onSelectRouting(ApiRoutingMode.CUSTOM_USER_KEY) },
                modifier = Modifier.testTag(byokChipTag)
            )
        }

        Spacer(modifier = Modifier.height(12.dp))
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.Key,
                    contentDescription = null,
                    tint = if (hasSavedKey) myra.accentPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Stored Key",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = if (hasSavedKey) maskedKey else "No personal key saved",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))
        OutlinedTextField(
            value = keyInput,
            onValueChange = onKeyInputChange,
            label = { Text("Enter API Key") },
            placeholder = { Text(placeholder) },
            singleLine = true,
            visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                IconButton(onClick = onToggleShowKey) {
                    Icon(
                        imageVector = if (showKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                        contentDescription = if (showKey) "Hide API key" else "Show API key"
                    )
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .testTag(inputTag)
        )

        Spacer(modifier = Modifier.height(10.dp))
        MyraPrimaryButton(
            text = if (hasSavedKey) "Update Encrypted Key" else "Save Encrypted Key",
            onClick = onSaveKey,
            enabled = keyInput.isNotBlank(),
            modifier = Modifier
                .fillMaxWidth()
                .testTag(saveButtonTag)
        )

        if (hasSavedKey) {
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MyraFloatingOutlinedButton(
                    text = "Verify Saved Key",
                    onClick = onTestKey,
                    enabled = !isTesting,
                    isLoading = isTesting,
                    modifier = Modifier
                        .weight(1f)
                        .testTag(testButtonTag)
                )
                MyraFloatingOutlinedButton(
                    text = "Remove Key",
                    icon = Icons.Rounded.DeleteOutline,
                    accentColor = myra.danger,
                    onClick = onRemoveKey,
                    modifier = Modifier
                        .weight(1f)
                        .testTag(removeButtonTag)
                )
            }
        }

        testResult?.let { result ->
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = result,
                style = MaterialTheme.typography.bodyMedium,
                color = if (testSuccess == true) myra.success else myra.danger
            )
        }
    }
}

@Composable
private fun FirebaseApiKeySyncCard(
    syncEnabled: Boolean,
    syncStatus: ApiKeySyncUiStatus,
    isGuest: Boolean,
    accountEmail: String,
    onToggleSync: (Boolean) -> Unit,
    onSyncNow: () -> Unit,
    onDeleteCloudBackup: () -> Unit
) {
    val myra = MaterialTheme.myraColors
    val badgeLabel = when {
        isGuest -> "LOCAL ONLY"
        syncStatus.phase == ApiKeyCloudSyncPhase.SYNCING -> "SYNCING"
        syncStatus.phase == ApiKeyCloudSyncPhase.SYNCED -> "FIREBASE SYNCED"
        syncStatus.phase == ApiKeyCloudSyncPhase.OFFLINE -> "OFFLINE"
        syncStatus.phase == ApiKeyCloudSyncPhase.ERROR -> "SYNC ISSUE"
        syncStatus.phase == ApiKeyCloudSyncPhase.DISABLED || !syncEnabled -> "PAUSED"
        else -> "READY"
    }
    val badgeColor = when {
        isGuest -> MaterialTheme.colorScheme.onSurfaceVariant
        syncStatus.phase == ApiKeyCloudSyncPhase.SYNCED -> myra.success
        syncStatus.phase == ApiKeyCloudSyncPhase.SYNCING -> myra.accentPrimary
        syncStatus.phase == ApiKeyCloudSyncPhase.ERROR -> myra.danger
        else -> myra.accentSecondary
    }
    val statusIcon = when {
        isGuest || !syncEnabled || syncStatus.phase == ApiKeyCloudSyncPhase.DISABLED -> Icons.Rounded.CloudOff
        syncStatus.phase == ApiKeyCloudSyncPhase.SYNCED -> Icons.Rounded.CloudDone
        else -> Icons.Rounded.CloudSync
    }

    val lastSyncedLabel = remember(syncStatus.lastSyncedAtMillis) {
        if (syncStatus.lastSyncedAtMillis > 0L) {
            DateUtils.getRelativeTimeSpanString(
                syncStatus.lastSyncedAtMillis,
                System.currentTimeMillis(),
                DateUtils.MINUTE_IN_MILLIS
            ).toString()
        } else {
            null
        }
    }

    MyraGlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("api_key_firebase_sync_card"),
        highlighted = !isGuest && syncEnabled
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Icon(statusIcon, contentDescription = null, tint = badgeColor)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Firebase Key Sync", style = MaterialTheme.typography.titleMedium)
            }
            StatusBadgePill(
                label = badgeLabel,
                accentColor = badgeColor
            )
        }

        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = when {
                isGuest -> "Guest sessions keep keys encrypted on this device only. Sign in with Google to back up and restore API keys across devices."
                accountEmail.isNotBlank() -> "Encrypted client-side (AES-256-GCM) and synced exclusively to $accountEmail's Firebase vault."
                else -> "Encrypted client-side (AES-256-GCM) before syncing to your signed-in Firebase account."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        if (!isGuest) {
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Auto-sync API keys",
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = buildString {
                            append(
                                syncStatus.statusDetail.ifBlank {
                                    if (syncEnabled) "Automatically backs up and restores keys on sign-in." else "Sync paused."
                                }
                            )
                            if (lastSyncedLabel != null) {
                                append(" · Last synced $lastSyncedLabel")
                            }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Switch(
                    checked = syncEnabled,
                    onCheckedChange = onToggleSync,
                    modifier = Modifier.testTag("api_key_firebase_sync_toggle")
                )
            }

            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MyraFloatingOutlinedButton(
                    text = "Sync Now",
                    icon = Icons.Rounded.Sync,
                    onClick = onSyncNow,
                    enabled = syncStatus.phase != ApiKeyCloudSyncPhase.SYNCING,
                    isLoading = syncStatus.phase == ApiKeyCloudSyncPhase.SYNCING,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("api_key_sync_now_button")
                )
                if (syncStatus.hasCloudBackup) {
                    MyraFloatingOutlinedButton(
                        text = "Delete Cloud",
                        icon = Icons.Rounded.DeleteOutline,
                        accentColor = myra.danger,
                        onClick = onDeleteCloudBackup,
                        enabled = syncStatus.phase != ApiKeyCloudSyncPhase.SYNCING,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("api_key_delete_cloud_button")
                    )
                }
            }
        }
    }
}

