/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.SettingsBrightness
import androidx.compose.material.icons.rounded.Shield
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.authentication.AuthErrorBanner
import com.example.domain.model.ModelCatalog
import com.example.domain.model.ThemeMode
import com.example.legal.AboutTolbdScreen
import com.example.legal.LegalSection
import com.example.legal.LegalViewModel
import com.example.presentation.components.MyraFloatingButton
import com.example.presentation.components.MyraFloatingChip
import com.example.presentation.components.MyraFloatingCircleButton
import com.example.presentation.components.MyraFloatingOutlinedButton
import com.example.presentation.components.MyraGlassCard
import com.example.presentation.components.MyraPrimaryButton
import com.example.presentation.components.StatusBadgePill
import com.example.ui.theme.myraColors

@Composable
fun SettingsDetailHost(
    section: SettingsSection,
    viewModel: SettingsViewModel,
    profileViewModel: ProfileViewModel,
    legalViewModel: LegalViewModel,
    onBack: () -> Unit,
    onOpenSection: (SettingsSection) -> Unit,
    onOpenLegalSection: (LegalSection) -> Unit,
    onSignedOut: () -> Unit,
    modifier: Modifier = Modifier
) {
    when (section) {
        SettingsSection.BEHAVIOR -> BehaviorSettingsSubScreen(
            viewModel = viewModel,
            onBack = onBack,
            modifier = modifier
        )
        SettingsSection.CALL_FOR_YOU -> CallForYouSettingsSubScreen(
            viewModel = viewModel,
            onBack = onBack,
            modifier = modifier
        )
        SettingsSection.WAKE_WORD -> WakeWordSettingsSubScreen(
            viewModel = viewModel,
            onBack = onBack,
            modifier = modifier
        )
        SettingsSection.BACKGROUND_MONITORING -> BackgroundSettingsScreen(
            onBack = onBack,
            modifier = modifier
        )
        SettingsSection.AI_MODELS -> AiModelSettingsScreen(
            viewModel = viewModel,
            onBack = onBack,
            onOpenVoiceSettings = { onOpenSection(SettingsSection.VOICE_SETTINGS) },
            onOpenLanguageSettings = { onOpenSection(SettingsSection.LANGUAGE) },
            onOpenApiKeySettings = { onOpenSection(SettingsSection.API_KEYS) },
            modifier = modifier
        )
        SettingsSection.API_KEYS -> ApiKeySettingsSubScreen(
            viewModel = viewModel,
            onBack = onBack,
            modifier = modifier
        )
        SettingsSection.ACCOUNT -> AccountSettingsScreen(
            viewModel = viewModel,
            onBack = onBack,
            onSignedOut = onSignedOut,
            modifier = modifier
        )
        SettingsSection.PROFILE -> EditProfileScreen(
            profileViewModel = profileViewModel,
            onBack = onBack,
            modifier = modifier
        )
        SettingsSection.VOICE_SETTINGS -> VoiceSettingsSubScreen(
            viewModel = viewModel,
            onBack = onBack,
            onOpenWakeWordSettings = { onOpenSection(SettingsSection.WAKE_WORD) },
            modifier = modifier
        )
        SettingsSection.LANGUAGE -> LanguageSettingsSubScreen(
            viewModel = viewModel,
            onBack = onBack,
            modifier = modifier
        )
        SettingsSection.APPEARANCE -> AppearanceSettingsSubScreen(
            viewModel = viewModel,
            onBack = onBack,
            modifier = modifier
        )
        SettingsSection.CHAT_SETTINGS -> ChatSettingsSubScreen(
            viewModel = viewModel,
            onBack = onBack,
            modifier = modifier
        )
        SettingsSection.PRIVACY_SECURITY -> PrivacySecuritySubScreen(
            viewModel = viewModel,
            onBack = onBack,
            modifier = modifier
        )
        SettingsSection.PERMISSIONS -> PermissionsSubScreen(
            viewModel = viewModel,
            onBack = onBack,
            modifier = modifier
        )
        SettingsSection.ABOUT -> AboutTolbdScreen(
            viewModel = legalViewModel,
            onBack = onBack,
            onOpenLegalPage = onOpenLegalSection,
            modifier = modifier
        )
        SettingsSection.AI_BRAIN_TOOLS -> com.example.brain.AiBrainToolsScreen(
            onBack = onBack,
            modifier = modifier
        )
    }
}

@Composable
private fun DetailScaffold(
    title: String,
    subtitle: String? = null,
    onBack: () -> Unit,
    viewModel: SettingsViewModel? = null,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val myra = MaterialTheme.myraColors
    val uiState = viewModel?.uiState?.collectAsStateWithLifecycle()?.value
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
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                        )
                        subtitle?.let { sub ->
                            Text(
                                text = sub,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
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
            if (uiState != null) {
                if (!uiState.errorMessage.isNullOrBlank()) {
                    AuthErrorBanner(uiState.errorMessage)
                }
                if (!uiState.feedbackMessage.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = myra.success.copy(alpha = 0.10f),
                        border = BorderStroke(1.dp, myra.success.copy(alpha = 0.30f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = uiState.feedbackMessage,
                            color = myra.success,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                        )
                    }
                }
            }
            content()
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun AccountSettingsScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit,
    onSignedOut: () -> Unit,
    modifier: Modifier = Modifier
) {
    val myra = MaterialTheme.myraColors
    val context = LocalContext.current
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val isGuest by viewModel.isGuest.collectAsStateWithLifecycle()
    val profile by viewModel.userProfile.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()

    DetailScaffold(
        title = "Account & Sync",
        subtitle = if (isGuest) "Local Guest session" else "Google Credential Manager",
        onBack = onBack,
        viewModel = viewModel,
        modifier = modifier
    ) {
        MyraGlassCard(modifier = Modifier.fillMaxWidth(), highlighted = true) {
            StatusBadgePill(
                label = if (isGuest) "GUEST MODE · ON-DEVICE SESSION" else "GOOGLE ACCOUNT · ACTIVE",
                accentColor = if (isGuest) myra.accentSecondary else myra.success
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = if (isGuest) settings.guestDisplayName else profile?.effectiveFullName?.ifBlank { "MYRA User" } ?: "MYRA User",
                style = MaterialTheme.typography.titleLarge
            )
            Text(
                text = if (isGuest) "Local guest session (no Google account linked)" else profile?.email.orEmpty(),
                style = MaterialTheme.typography.bodyMedium,
                color = myra.accentPrimary
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = if (isGuest) {
                    "You are using MYRA in Guest Mode with on-device conversation storage. Sign in with Google anytime to sync chats and preferences across devices."
                } else {
                    "Signed in securely via Google Identity & Jetpack Credential Manager. Sessions persist automatically across app launches."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        val settingsUiState by viewModel.uiState.collectAsStateWithLifecycle()
        if (isGuest) {
            MyraPrimaryButton(
                text = if (settingsUiState.isBusy) "Signing in..." else "Sign in with Google",
                onClick = { viewModel.upgradeGuestWithGoogle(context, credentialManager) },
                enabled = !settingsUiState.isBusy,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_google_sign_in_button")
            )
        }

        MyraFloatingButton(
            text = if (isGuest) "Exit Guest Mode" else "Sign Out",
            icon = Icons.AutoMirrored.Rounded.Logout,
            onClick = { viewModel.signOutUser(credentialManager, onSignedOut) },
            containerColor = myra.danger,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("settings_logout_button")
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LanguageSettingsSubScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    DetailScaffold(
        title = "Language",
        subtitle = "Active: ${settings.preferredLanguage}",
        onBack = onBack,
        viewModel = viewModel,
        modifier = modifier
    ) {
        MyraGlassCard(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = "Choose MYRA's primary language for both Text Chat and MYRA Live Voice.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(12.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ModelCatalog.supportedLanguages.forEach { lang ->
                    MyraFloatingChip(
                        selected = settings.preferredLanguage == lang,
                        onClick = { viewModel.setPreferredLanguage(lang) },
                        label = lang
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CallForYouSettingsSubScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val myra = MaterialTheme.myraColors
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val profile by viewModel.userProfile.collectAsStateWithLifecycle()
    val firstName = profile?.effectiveFullName?.trim()?.substringBefore(" ")?.takeIf { it.isNotBlank() }
    var draftName by remember(settings.callForYouName) {
        mutableStateOf(settings.callForYouName)
    }
    val previewCall = draftName.trim().ifBlank { "Boss" }
    val presets = buildList {
        addAll(listOf("Boss", "Sir", "Bhai", "Friend", "Chief"))
        if (firstName != null && none { it.equals(firstName, ignoreCase = true) }) {
            add(firstName)
        }
    }

    DetailScaffold(
        title = "Call for you",
        subtitle = "Active name: \"${settings.effectiveCallForYou}\"",
        onBack = onBack,
        viewModel = viewModel,
        modifier = modifier
    ) {
        MyraGlassCard(modifier = Modifier.fillMaxWidth(), highlighted = true) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Badge, contentDescription = null, tint = myra.accentPrimary)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("How MYRA Addresses You", style = MaterialTheme.typography.titleMedium)
                }
                StatusBadgePill(label = "SYNCED TO PROFILE", accentColor = myra.success)
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Set the name or title MYRA uses when responding to your wake word, speaking in Live Voice, and replying in Text Chat.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(10.dp))
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = myra.accentPrimary.copy(alpha = 0.08f),
                border = BorderStroke(1.dp, myra.accentPrimary.copy(alpha = 0.24f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        text = "LIVE GREETING PREVIEW",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = myra.accentPrimary
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "\"Hey $previewCall, I'm listening! What should we build or check today?\"",
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium)
                    )
                }
            }
        }

        MyraGlassCard(modifier = Modifier.fillMaxWidth()) {
            Text("Quick Presets", style = MaterialTheme.typography.titleSmall)
            Spacer(modifier = Modifier.height(8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                presets.forEach { preset ->
                    MyraFloatingChip(
                        selected = previewCall.equals(preset, ignoreCase = true),
                        onClick = { draftName = preset },
                        label = preset
                    )
                }
            }
            Spacer(modifier = Modifier.height(14.dp))
            OutlinedTextField(
                value = draftName,
                onValueChange = { if (it.length <= 40) draftName = it },
                label = { Text("Custom Call Name") },
                placeholder = { Text("e.g. Boss, Sabbir, Captain") },
                supportingText = { Text("${draftName.length}/40 chars · Leave empty for Boss") },
                trailingIcon = {
                    if (draftName.isNotEmpty()) {
                        IconButton(onClick = { draftName = "" }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Clear call name")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("call_for_you_input")
            )
            Spacer(modifier = Modifier.height(12.dp))
            MyraPrimaryButton(
                text = "Save \"Call for you\"",
                onClick = { viewModel.setCallForYouName(draftName) },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("call_for_you_save_button")
            )
            Spacer(modifier = Modifier.height(8.dp))
            MyraFloatingOutlinedButton(
                text = "Reset to Default (Boss)",
                onClick = {
                    draftName = ""
                    viewModel.setCallForYouName("")
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("call_for_you_reset_button")
            )
        }
    }
}

@Composable
private fun AppearanceSettingsSubScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val myra = MaterialTheme.myraColors
    val settings by viewModel.settings.collectAsStateWithLifecycle()

    DetailScaffold(
        title = "Appearance & Theme",
        subtitle = "Clean Light UI enabled by default",
        onBack = onBack,
        viewModel = viewModel,
        modifier = modifier
    ) {
        ThemeMode.entries.forEach { mode ->
            val selected = settings.themeMode == mode
            val (icon, description, previewBg, previewCard, previewAccent) = when (mode) {
                ThemeMode.LIGHT -> ThemePreviewSpec(
                    icon = Icons.Rounded.LightMode,
                    description = "Crisp daylight porcelain surfaces with high-contrast indigo accents",
                    previewBg = Color(0xFFF6F8FC),
                    previewCard = Color(0xFFFFFFFF),
                    previewAccent = Color(0xFF4F46E5)
                )
                ThemeMode.DARK -> ThemePreviewSpec(
                    icon = Icons.Rounded.DarkMode,
                    description = "Deep cosmic slate backdrop for low-light environments",
                    previewBg = Color(0xFF080B18),
                    previewCard = Color(0xFF161D38),
                    previewAccent = Color(0xFF9B7BFF)
                )
                ThemeMode.SYSTEM -> ThemePreviewSpec(
                    icon = Icons.Rounded.SettingsBrightness,
                    description = "Automatically match your Android system Light/Dark schedule",
                    previewBg = Color(0xFFE7ECF6),
                    previewCard = Color(0xFFFFFFFF),
                    previewAccent = Color(0xFF0284C7)
                )
            }

            MyraGlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("theme_mode_${mode.name.lowercase()}"),
                highlighted = selected,
                onClick = { viewModel.setThemeMode(mode) }
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Miniature Color Swatch Preview
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = previewBg,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier.size(width = 56.dp, height = 48.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(6.dp),
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(14.dp)
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(previewCard)
                            )
                            Box(
                                modifier = Modifier
                                    .width(26.dp)
                                    .height(8.dp)
                                    .clip(CircleShape)
                                    .background(previewAccent)
                            )
                        }
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = if (selected) myra.accentPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(mode.label, style = MaterialTheme.typography.titleMedium)
                        }
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if (selected) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = "Active theme",
                            tint = myra.accentPrimary
                        )
                    }
                }
            }
        }
    }
}

private data class ThemePreviewSpec(
    val icon: ImageVector,
    val description: String,
    val previewBg: Color,
    val previewCard: Color,
    val previewAccent: Color
)

@Composable
private fun ChatSettingsSubScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val myra = MaterialTheme.myraColors
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    DetailScaffold(
        title = "Chat & Notifications",
        subtitle = "Formatting, transcripts & proactive alerts",
        onBack = onBack,
        viewModel = viewModel,
        modifier = modifier
    ) {
        MyraGlassCard(modifier = Modifier.fillMaxWidth()) {
            SettingToggleRow(
                title = "Streaming AI Responses",
                subtitle = "Show tokens live as MYRA generates replies",
                checked = settings.streamingEnabled,
                onCheckedChange = {
                    viewModel.updateChatBehavior(it, settings.markdownEnabled, settings.hapticFeedback, settings.saveVoiceTranscripts)
                }
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SettingToggleRow(
                title = "Markdown & Code Blocks",
                subtitle = "Format headings, bullets, inline code, and copyable code cards",
                checked = settings.markdownEnabled,
                onCheckedChange = {
                    viewModel.updateChatBehavior(settings.streamingEnabled, it, settings.hapticFeedback, settings.saveVoiceTranscripts)
                }
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SettingToggleRow(
                title = "Haptic Feedback",
                subtitle = "Tactile vibration when sending messages and receiving responses",
                checked = settings.hapticFeedback,
                onCheckedChange = {
                    viewModel.updateChatBehavior(settings.streamingEnabled, settings.markdownEnabled, it, settings.saveVoiceTranscripts)
                }
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SettingToggleRow(
                title = "Archive Voice Transcripts",
                subtitle = "Save finished MYRA Live sessions into Chat History",
                checked = settings.saveVoiceTranscripts,
                onCheckedChange = {
                    viewModel.updateChatBehavior(settings.streamingEnabled, settings.markdownEnabled, settings.hapticFeedback, it)
                }
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SettingToggleRow(
                title = "Morning Agenda Briefing",
                subtitle = "Daily 8:30 AM notification when you have pending tasks, reminders, or alarms",
                checked = settings.dailyBriefingNotificationsEnabled,
                onCheckedChange = viewModel::setDailyBriefingNotificationsEnabled
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SettingToggleRow(
                title = "Low Battery Alerts",
                subtitle = "Background monitor alerts you when unplugged battery drops to ${settings.lowBatteryThresholdPercent}% or below",
                checked = settings.lowBatteryAlertsEnabled,
                onCheckedChange = viewModel::setLowBatteryAlertsEnabled
            )
        }
    }
}

@Composable
private fun PrivacySecuritySubScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val myra = MaterialTheme.myraColors
    val isGuest by viewModel.isGuest.collectAsStateWithLifecycle()
    var confirmClearHistory by remember { mutableStateOf(false) }

    DetailScaffold(
        title = "Privacy & Security",
        subtitle = "Data protection & cleanup",
        onBack = onBack,
        viewModel = viewModel,
        modifier = modifier
    ) {
        MyraGlassCard(modifier = Modifier.fillMaxWidth(), highlighted = true) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Shield, contentDescription = null, tint = myra.success)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Private & Protected Data", style = MaterialTheme.typography.titleMedium)
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "• Your chats and preferences remain private to your Google account or local Guest session.\n" +
                    "• Enrolled wake voiceprints stay encrypted/local on your device.\n" +
                    "• Device permissions are requested only when needed in Permissions Center.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        MyraFloatingOutlinedButton(
            text = if (isGuest) "Delete All Guest Conversations" else "Delete All Cloud Conversations",
            icon = Icons.Rounded.DeleteForever,
            accentColor = myra.danger,
            onClick = { confirmClearHistory = true },
            modifier = Modifier.fillMaxWidth()
        )
    }

    if (confirmClearHistory) {
        AlertDialog(
            onDismissRequest = { confirmClearHistory = false },
            title = { Text("Delete All Conversations?") },
            text = {
                Text(
                    if (isGuest) {
                        "This permanently deletes every local guest chat and voice transcript on this device."
                    } else {
                        "This permanently deletes every chat and voice transcript stored in your MYRA cloud history."
                    }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.clearAllChatHistory()
                        confirmClearHistory = false
                    }
                ) {
                    Text("Delete All", color = myra.danger)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearHistory = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
