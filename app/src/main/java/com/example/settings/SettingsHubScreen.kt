/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.ManageAccounts
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.domain.model.ApiRoutingMode
import com.example.domain.model.AppSettings
import com.example.domain.model.ModelCatalog
import com.example.domain.model.UserProfile
import com.example.presentation.components.MyraFloatingActionPill
import com.example.presentation.components.MyraFloatingCircleButton
import com.example.presentation.components.MyraGlassCard
import com.example.presentation.components.MyraSparkleOrbBadge
import com.example.presentation.components.StatusBadgePill
import com.example.ui.theme.myraColors
import com.example.voice.wakeword.WakeListenerState

enum class SettingsSection {
    ACCOUNT,
    PROFILE,
    BEHAVIOR,
    CALL_FOR_YOU,
    WAKE_WORD,
    BACKGROUND_MONITORING,
    AI_MODELS,
    AI_BRAIN_TOOLS,
    API_KEYS,
    VOICE_SETTINGS,
    LANGUAGE,
    APPEARANCE,
    CHAT_SETTINGS,
    PRIVACY_SECURITY,
    PERMISSIONS,
    ABOUT
}

private data class SettingsMenuEntry(
    val section: SettingsSection,
    val group: String,
    val icon: ImageVector,
    val title: String,
    val subtitle: String,
    val accent: Color,
    val testTag: String,
    val keywords: String,
    val badgeLabel: String? = null
)

@Composable
fun SettingsHubScreen(
    viewModel: SettingsViewModel,
    onOpenSection: (SettingsSection) -> Unit,
    onOpenSidebar: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val isGuest by viewModel.isGuest.collectAsStateWithLifecycle()
    val profile by viewModel.userProfile.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val wakeProfile by viewModel.wakeProfile.collectAsStateWithLifecycle()
    val wakeListenerState by viewModel.wakeListenerState.collectAsStateWithLifecycle()
    val isOrbOverlayVisible by viewModel.isOrbOverlayVisible.collectAsStateWithLifecycle()

    SettingsHubContent(
        isGuest = isGuest,
        profile = profile,
        settings = settings,
        wakeEnrolled = wakeProfile?.isComplete == true,
        wakeListenerState = wakeListenerState,
        isOrbOverlayVisible = isOrbOverlayVisible,
        onOpenSection = onOpenSection,
        onOpenSidebar = onOpenSidebar,
        modifier = modifier
    )
}

@Composable
internal fun SettingsHubContent(
    isGuest: Boolean,
    profile: UserProfile?,
    settings: AppSettings,
    wakeEnrolled: Boolean,
    wakeListenerState: WakeListenerState,
    isOrbOverlayVisible: Boolean,
    onOpenSection: (SettingsSection) -> Unit,
    onOpenSidebar: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val myra = MaterialTheme.myraColors
    var searchQuery by remember { mutableStateOf("") }

    val wakeBadge = when {
        settings.wakeWordAlwaysOnEnabled && wakeEnrolled -> "ARMED"
        wakeEnrolled -> "10/10 READY"
        else -> "SETUP"
    }
    val wakeSubtitle = when {
        settings.wakeWordAlwaysOnEnabled && isOrbOverlayVisible ->
            "Multi-person \"Hey Myra\" / \"মায়রা\" · Floating orb visible"
        settings.wakeWordAlwaysOnEnabled ->
            "${wakeListenerState.label} · Multi-person Voice ID ${if (settings.requireSpeakerVerification) "on" else "off"}"
        wakeEnrolled ->
            "Multi-person Voice ID ready · Tap to manage people & wake words"
        else ->
            "Multi-person Voice ID, \"Hey Myra\" / \"মায়রা\" wake & orb"
    }

    val entries = listOf(
        SettingsMenuEntry(
            section = SettingsSection.WAKE_WORD,
            group = "VOICE & WAKE ENGINE",
            icon = Icons.Rounded.RecordVoiceOver,
            title = "Wake Word & Voice ID",
            subtitle = wakeSubtitle,
            accent = myra.accentPrimary,
            testTag = "settings_wake_word",
            keywords = "wake word myra hey myra মায়রা ও মায়রা multi person speaker identification biometric pin floating orb boot always on",
            badgeLabel = wakeBadge
        ),
        SettingsMenuEntry(
            section = SettingsSection.BACKGROUND_MONITORING,
            group = "VOICE & WAKE ENGINE",
            icon = Icons.Rounded.NotificationsActive,
            title = "Background Voice Monitor",
            subtitle = "Always-active battery, USB, OTG & charger voice announcements",
            accent = myra.accentSecondary,
            testTag = "settings_background_monitoring",
            keywords = "background monitor voice announcement usb otg charger charging battery fast wireless ai",
            badgeLabel = "ACTIVE"
        ),
        SettingsMenuEntry(
            section = SettingsSection.BEHAVIOR,
            group = "PERSONALIZATION",
            icon = Icons.Rounded.Psychology,
            title = "Behavior",
            subtitle = "${settings.personalityMode.displayName} · ${settings.personalityMode.communicationStyle}",
            accent = myra.accentPrimary,
            testTag = "settings_behavior",
            keywords = "behavior personality mode caring friendly funny dramatic professional assistant teacher motivational calm sci fi affectionate",
            badgeLabel = settings.personalityMode.shortBadge
        ),
        SettingsMenuEntry(
            section = SettingsSection.CALL_FOR_YOU,
            group = "PERSONALIZATION",
            icon = Icons.Rounded.Badge,
            title = "Call for you",
            subtitle = "MYRA calls you \"${settings.effectiveCallForYou}\" across wake, voice & chat",
            accent = myra.accentSecondary,
            testTag = "settings_call_for_you",
            keywords = "call for you nickname greet greeting title boss sir friend bhai name wake profile",
            badgeLabel = settings.effectiveCallForYou.take(12).uppercase()
        ),
        SettingsMenuEntry(
            section = SettingsSection.VOICE_SETTINGS,
            group = "VOICE & WAKE ENGINE",
            icon = Icons.Rounded.GraphicEq,
            title = "Voice & Audio Studio",
            subtitle = "${settings.activeVoiceOption.displayName} · ${settings.voiceLanguageSettings.defaultLanguage} · Speed ${"%.2f".format(settings.speakingSpeed)}x",
            accent = myra.success,
            testTag = "settings_voice",
            keywords = "voice audio speed volume male female barge in mic studio"
        ),
        SettingsMenuEntry(
            section = SettingsSection.AI_MODELS,
            group = "VOICE & WAKE ENGINE",
            icon = Icons.Rounded.Memory,
            title = "AI Models & Engine",
            subtitle = "Chat: ${ModelCatalog.displayLabelForModel(settings.activeTextModel)} · Live: ${ModelCatalog.displayLabelForModel(settings.activeVoiceModel)} · Image: ${ModelCatalog.displayLabelForModel(settings.imageModelId)}",
            accent = myra.accentSecondary,
            testTag = "settings_ai_models",
            keywords = "ai model temperature tokens flash custom model openrouter image nano banana profile"
        ),
        SettingsMenuEntry(
            section = SettingsSection.AI_BRAIN_TOOLS,
            group = "VOICE & WAKE ENGINE",
            icon = Icons.Rounded.Psychology,
            title = "AI Brain, Auto Tools & Memory",
            subtitle = "Dynamic tool registry, auto tool creator, self-improvement & memory",
            accent = myra.accentPrimary,
            testTag = "settings_ai_brain_tools",
            keywords = "ai brain tools auto creator registry self improvement audit memory intent gemini",
            badgeLabel = "ENGINE"
        ),
        SettingsMenuEntry(
            section = SettingsSection.API_KEYS,
            group = "VOICE & WAKE ENGINE",
            icon = Icons.Rounded.Key,
            title = "API Keys & Routing",
            subtitle = if (settings.textRoutingMode == ApiRoutingMode.CUSTOM_USER_KEY ||
                settings.voiceRoutingMode == ApiRoutingMode.CUSTOM_USER_KEY
            ) {
                "Personal BYOK key active · Keystore encrypted"
            } else {
                "Manage Gemini / OpenRouter API keys & BYOK routing"
            },
            accent = myra.accentPrimary,
            testTag = "settings_api_keys",
            keywords = "api key byok gemini openrouter token keystore secret routing",
            badgeLabel = if (settings.textRoutingMode == ApiRoutingMode.CUSTOM_USER_KEY ||
                settings.voiceRoutingMode == ApiRoutingMode.CUSTOM_USER_KEY
            ) {
                "BYOK ACTIVE"
            } else {
                "CLOUD AI"
            }
        ),
        SettingsMenuEntry(
            section = SettingsSection.APPEARANCE,
            group = "PERSONALIZATION",
            icon = Icons.Rounded.Palette,
            title = "Appearance & Theme",
            subtitle = "${settings.themeMode.label} color theme",
            accent = myra.accentTertiary,
            testTag = "settings_appearance",
            keywords = "theme light dark system colors appearance",
            badgeLabel = settings.themeMode.name
        ),
        SettingsMenuEntry(
            section = SettingsSection.LANGUAGE,
            group = "PERSONALIZATION",
            icon = Icons.Rounded.Language,
            title = "Language",
            subtitle = "Primary companion language: ${settings.preferredLanguage}",
            accent = myra.accentSecondary,
            testTag = "settings_language",
            keywords = "language bangla english hindi spanish"
        ),
        SettingsMenuEntry(
            section = SettingsSection.CHAT_SETTINGS,
            group = "PERSONALIZATION",
            icon = Icons.AutoMirrored.Rounded.Chat,
            title = "Chat & Notifications",
            subtitle = "Streaming ${if (settings.streamingEnabled) "On" else "Off"} · Markdown & battery alerts",
            accent = myra.accentPrimary,
            testTag = "settings_chat",
            keywords = "chat streaming markdown haptic briefing battery alerts notifications"
        ),
        SettingsMenuEntry(
            section = SettingsSection.ACCOUNT,
            group = "ACCOUNT & SAFETY",
            icon = Icons.Rounded.ManageAccounts,
            title = "Account & Sync",
            subtitle = if (isGuest) "Guest Mode · Switch to Google Sync anytime" else "Google Account · Active sync",
            accent = myra.success,
            testTag = "settings_account",
            keywords = "account google sign in logout guest sync"
        ),
        SettingsMenuEntry(
            section = SettingsSection.PERMISSIONS,
            group = "ACCOUNT & SAFETY",
            icon = Icons.Rounded.AdminPanelSettings,
            title = "Permissions Center",
            subtitle = "Microphone, default assistant, overlay orb & accessibility",
            accent = myra.accentPrimary,
            testTag = "settings_permissions",
            keywords = "permissions mic camera accessibility overlay default assistant battery"
        ),
        SettingsMenuEntry(
            section = SettingsSection.PRIVACY_SECURITY,
            group = "ACCOUNT & SAFETY",
            icon = Icons.Rounded.Security,
            title = "Privacy & Security",
            subtitle = "Data isolation & conversation history cleanup",
            accent = myra.warning,
            testTag = "settings_privacy",
            keywords = "privacy security delete history cleanup"
        ),
        SettingsMenuEntry(
            section = SettingsSection.ABOUT,
            group = "ACCOUNT & SAFETY",
            icon = Icons.Rounded.Info,
            title = "About TOLBD & Legal",
            subtitle = "Owned by Sabbir Khan · Copyright, privacy, licenses & version",
            accent = myra.accentSecondary,
            testTag = "settings_about",
            keywords = "about tolbd myra sabbir khan owner copyright legal terms privacy licenses contact version",
            badgeLabel = "TOLBD"
        )
    )

    val normalizedQuery = searchQuery.trim().lowercase()
    val filteredEntries = remember(entries, normalizedQuery) {
        if (normalizedQuery.isEmpty()) {
            entries
        } else {
            entries.filter {
                it.title.lowercase().contains(normalizedQuery) ||
                    it.subtitle.lowercase().contains(normalizedQuery) ||
                    it.keywords.contains(normalizedQuery)
            }
        }
    }
    val groupedEntries = remember(filteredEntries) {
        filteredEntries.groupBy { it.group }
    }

    val listState = rememberLazyListState()
    val isScrolled by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 8
        }
    }
    val focusManager = LocalFocusManager.current
    val searchInteraction = remember { MutableInteractionSource() }
    val isSearchFocused by searchInteraction.collectIsFocusedAsState()

    val searchElevation = 0.dp
    val searchScale by animateFloatAsState(
        targetValue = 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "settingsSearchScale"
    )
    val searchBorderColor by animateColorAsState(
        targetValue = if (isSearchFocused || normalizedQuery.isNotEmpty()) {
            myra.accentPrimary
        } else {
            MaterialTheme.colorScheme.outlineVariant
        },
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "settingsSearchBorder"
    )
    val headerElevation = 0.dp

    Column(modifier = modifier.fillMaxSize()) {
        // Pinned Settings Header + Pinned Floating Search Bar
        Surface(
            color = if (isScrolled) {
                MaterialTheme.colorScheme.surface
            } else {
                Color.Transparent
            },
            shadowElevation = headerElevation,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Pinned Floating Settings Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_pinned_header"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        MyraFloatingCircleButton(
                            onClick = onOpenSidebar,
                            icon = Icons.Rounded.Menu,
                            contentDescription = "Open MYRA sidebar",
                            size = 48.dp,
                            restingElevation = if (myra.isDark) 4.dp else 6.dp,
                            modifier = Modifier.testTag("settings_open_sidebar_button")
                        )
                        MyraSparkleOrbBadge(size = 38.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Settings",
                                style = MaterialTheme.typography.headlineLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Personalize MYRA voice, wake & theme",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    StatusBadgePill(
                        label = if (myra.isDark) "DARK" else "LIGHT",
                        accentColor = myra.accentPrimary
                    )
                }

                // Pinned Search Bar
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (myra.isDark) {
                        MaterialTheme.colorScheme.surfaceContainer
                    } else {
                        MaterialTheme.colorScheme.surface
                    },
                    shadowElevation = searchElevation,
                    border = BorderStroke(
                        width = if (isSearchFocused) 1.5.dp else 1.dp,
                        color = searchBorderColor
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            scaleX = searchScale
                            scaleY = searchScale
                        }
                        .testTag("settings_floating_search_bar")
                ) {
                    TextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        interactionSource = searchInteraction,
                        placeholder = {
                            Text(
                                text = "Search settings (Wake, Voice, Background...)",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        leadingIcon = {
                            Surface(
                                shape = CircleShape,
                                color = myra.accentPrimary.copy(
                                    alpha = if (isSearchFocused || normalizedQuery.isNotEmpty()) 0.16f else 0.09f
                                ),
                                modifier = Modifier.size(34.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.Search,
                                        contentDescription = "Search settings",
                                        tint = if (isSearchFocused || normalizedQuery.isNotEmpty()) {
                                            myra.accentPrimary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        },
                        trailingIcon = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.padding(end = 4.dp)
                            ) {
                                AnimatedVisibility(
                                    visible = normalizedQuery.isNotEmpty(),
                                    enter = fadeIn() + scaleIn(initialScale = 0.85f),
                                    exit = fadeOut() + scaleOut(targetScale = 0.85f)
                                ) {
                                    StatusBadgePill(
                                        label = "${filteredEntries.size} found",
                                        accentColor = if (filteredEntries.isEmpty()) myra.warning else myra.accentPrimary
                                    )
                                }
                                AnimatedVisibility(
                                    visible = searchQuery.isNotEmpty(),
                                    enter = fadeIn() + scaleIn(initialScale = 0.8f),
                                    exit = fadeOut() + scaleOut(targetScale = 0.8f)
                                ) {
                                    IconButton(
                                        onClick = { searchQuery = "" },
                                        modifier = Modifier.testTag("settings_clear_search_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = "Clear search",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                            disabledContainerColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent,
                            disabledIndicatorColor = Color.Transparent,
                            cursorColor = myra.accentPrimary
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_search_input")
                    )
                }
            }
        }

        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .testTag("settings_list"),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {

        if (normalizedQuery.isEmpty()) {
            // Profile Spotlight Header Card
            item {
                MyraGlassCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_profile_header_card"),
                    highlighted = true,
                    onClick = { onOpenSection(SettingsSection.PROFILE) }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (!profile?.photoUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = profile.photoUrl,
                                contentDescription = "Profile photo",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(CircleShape)
                            )
                        } else {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier.size(56.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.AccountCircle,
                                        contentDescription = "Default avatar",
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.size(34.dp)
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (isGuest) settings.guestDisplayName else profile?.effectiveFullName?.ifBlank { "MYRA Explorer" } ?: "MYRA Explorer",
                                style = MaterialTheme.typography.titleLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (isGuest) "Guest Session · Tap to customize profile" else profile?.email.orEmpty().ifBlank { "Signed in with Google" },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                StatusBadgePill(
                                    label = settings.personalityMode.shortBadge,
                                    accentColor = myra.accentPrimary
                                )
                                StatusBadgePill(
                                    label = if (wakeEnrolled) "VOICEPRINT 10/10" else "WAKE SETUP",
                                    accentColor = if (wakeEnrolled) myra.success else myra.warning
                                )
                            }
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = "Edit profile",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        if (filteredEntries.isEmpty()) {
            item {
                MyraGlassCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(36.dp)
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("No matching settings", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Try \"Wake Word\", \"Background\", \"Theme\", or \"Voice\".",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        MyraFloatingActionPill(
                            label = "Reset Search",
                            icon = Icons.Rounded.Close,
                            onClick = { searchQuery = "" },
                            highlighted = true,
                            modifier = Modifier.testTag("settings_empty_reset_search")
                        )
                    }
                }
            }
        } else {
            groupedEntries.forEach { (groupTitle, items) ->
                item(key = "group_$groupTitle") {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = groupTitle,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 4.dp)
                        )
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            shadowElevation = 0.dp,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column {
                                items.forEachIndexed { index, item ->
                                    GroupedSettingsRow(
                                        entry = item,
                                        onClick = { onOpenSection(item.section) }
                                    )
                                    if (index < items.lastIndex) {
                                        HorizontalDivider(
                                            modifier = Modifier.padding(start = 68.dp, end = 16.dp),
                                            color = MaterialTheme.colorScheme.outlineVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(12.dp)) }
        }
    }
}

@Composable
private fun GroupedSettingsRow(
    entry: SettingsMenuEntry,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .testTag(entry.testTag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = entry.accent.copy(alpha = 0.12f),
            modifier = Modifier.size(40.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = entry.icon,
                    contentDescription = null,
                    tint = entry.accent,
                    modifier = Modifier.size(21.dp)
                )
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = entry.title,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                entry.badgeLabel?.let { badge ->
                    StatusBadgePill(label = badge, accentColor = entry.accent)
                }
            }
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = entry.subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.width(6.dp))
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = "Open ${entry.title}",
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
