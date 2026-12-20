/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.navigation

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.UnfoldMore
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.BuildConfig
import com.example.core.ChatHapticCue
import com.example.core.UiState
import com.example.core.performChatHaptic
import com.example.domain.model.AppSettings
import com.example.domain.model.Conversation
import com.example.domain.model.ModelCatalog
import com.example.domain.model.ThemeMode
import com.example.presentation.components.MyraFloatingChip
import com.example.presentation.components.MyraFloatingCircleButton
import com.example.presentation.components.MyraSparkleOrbBadge
import com.example.presentation.components.rememberFloatingScale
import com.example.settings.SettingsSection
import com.example.ui.theme.myraColors
import java.text.SimpleDateFormat
import java.util.Locale

private enum class SidebarHistoryFilter(val label: String) {
    ALL("All"),
    VOICE("Voice"),
    TEXT("Text")
}

// Single optical vertical alignment system (matching ReUI side-menu rule):
// Highlight pill begins at SidebarHighlightInset (12.dp) and extends past the icon edge.
// Every group title AND every row icon begins strictly at SidebarContentEdge (24.dp) — 0.dp offset.
private val SidebarHighlightInset = 12.dp
private val SidebarRowInnerPadding = 12.dp
private val SidebarContentEdge = SidebarHighlightInset + SidebarRowInnerPadding // 24.dp
private val SidebarIconSize = 20.dp
private val SidebarIconTextGap = 12.dp
private val SidebarRowShape = RoundedCornerShape(10.dp)

@Composable
fun MyraNavigationSidebar(
    userName: String,
    userEmail: String?,
    photoUrl: String?,
    isGuest: Boolean,
    settings: AppSettings,
    conversationsState: UiState<List<Conversation>>,
    activeConversationId: String?,
    isVoiceConnected: Boolean,
    isOrbOverlayVisible: Boolean,
    onClose: () -> Unit,
    onNewChat: () -> Unit,
    onSelectConversation: (Conversation) -> Unit,
    onOpenFullHistory: () -> Unit,
    onOpenVoiceLive: () -> Unit,
    onOpenProfile: () -> Unit,
    onOpenAllSettings: () -> Unit,
    onOpenSettingsSection: (SettingsSection) -> Unit,
    onOpenAboutTolbd: () -> Unit,
    onToggleTheme: (ThemeMode) -> Unit,
    onOpenImageStudio: () -> Unit = {},
    onOpenCodingAgent: () -> Unit = {},
    onOpenMuseAgent: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val myra = MaterialTheme.myraColors
    val view = LocalView.current
    val composeHaptic = LocalHapticFeedback.current
    val hapticsEnabled = settings.hapticFeedback

    var searchQuery by rememberSaveable { mutableStateOf("") }
    var selectedFilter by rememberSaveable { mutableStateOf(SidebarHistoryFilter.ALL) }
    var showAllRecent by rememberSaveable { mutableStateOf(false) }

    val formatter = remember {
        SimpleDateFormat("MMM d", Locale.getDefault())
    }

    val allConversations = when (conversationsState) {
        is UiState.Success -> conversationsState.data
        else -> emptyList()
    }
    val normalizedQuery = searchQuery.trim()
    val filteredConversations = remember(allConversations, normalizedQuery, selectedFilter) {
        allConversations.filter { conv ->
            val isVoiceSession = conv.modelName.contains("live", ignoreCase = true) ||
                conv.modelName.contains("audio", ignoreCase = true) ||
                conv.title.startsWith("Voice Session", ignoreCase = true)
            val matchesFilter = when (selectedFilter) {
                SidebarHistoryFilter.ALL -> true
                SidebarHistoryFilter.VOICE -> isVoiceSession
                SidebarHistoryFilter.TEXT -> !isVoiceSession
            }
            val matchesQuery = normalizedQuery.isEmpty() ||
                conv.title.contains(normalizedQuery, ignoreCase = true) ||
                conv.modelName.contains(normalizedQuery, ignoreCase = true)
            matchesFilter && matchesQuery
        }
    }

    val visibleLimit = if (normalizedQuery.isNotEmpty() || showAllRecent) filteredConversations.size else 8
    val visibleConversations = remember(filteredConversations, visibleLimit) {
        filteredConversations.take(visibleLimit)
    }

    fun triggerTap() {
        performChatHaptic(view, composeHaptic, ChatHapticCue.LIGHT_TAP, hapticsEnabled)
    }

    ModalDrawerSheet(
        drawerShape = RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp),
        drawerContainerColor = MaterialTheme.colorScheme.surface,
        drawerContentColor = MaterialTheme.colorScheme.onSurface,
        windowInsets = WindowInsets(0, 0, 0, 0),
        modifier = modifier
            .widthIn(min = 288.dp, max = 332.dp)
            .fillMaxHeight()
            .testTag("myra_navigation_sidebar")
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
        ) {
            // 1. Pinned Minimal Brand & Profile Header (aligned precisely to SidebarContentEdge)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // Brand row — badge left edge sits on SidebarContentEdge (24.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = SidebarContentEdge, end = SidebarHighlightInset),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        MyraSparkleOrbBadge(size = 34.dp)
                        Column {
                            Text(
                                text = "MYRA",
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.Bold
                                ),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "v${BuildConfig.VERSION_NAME} · TOLBD",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    MyraFloatingCircleButton(
                        onClick = {
                            triggerTap()
                            onClose()
                        },
                        icon = Icons.Rounded.Close,
                        contentDescription = "Close sidebar",
                        size = 48.dp,
                        restingElevation = if (myra.isDark) 2.dp else 3.dp,
                        modifier = Modifier.testTag("sidebar_close_button")
                    )
                }

                // Clean Profile Switcher row (highlight starts at 12.dp, avatar starts at 24.dp)
                SidebarHighlightRow(
                    isHighlighted = false,
                    onClick = {
                        triggerTap()
                        onOpenProfile()
                        onClose()
                    },
                    modifier = Modifier.testTag("sidebar_profile_card")
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .border(
                                width = 1.dp,
                                color = MaterialTheme.colorScheme.outlineVariant,
                                shape = RoundedCornerShape(10.dp)
                            )
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)),
                        contentAlignment = Alignment.Center
                    ) {
                        if (!isGuest && !photoUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = photoUrl,
                                contentDescription = "Profile avatar for $userName",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.AccountCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(SidebarIconTextGap))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = userName,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (isGuest) {
                                "Guest · Local session"
                            } else {
                                userEmail?.takeIf { it.isNotBlank() } ?: "Synced account"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.UnfoldMore,
                        contentDescription = "Open profile",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }

                // Clean Primary Action Row ("New Chat") — highlight starts at 12.dp, icon at 24.dp
                Surface(
                    onClick = {
                        triggerTap()
                        onNewChat()
                        onClose()
                    },
                    shape = SidebarRowShape,
                    color = MaterialTheme.colorScheme.primaryContainer.copy(
                        alpha = if (myra.isDark) 0.55f else 0.72f
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = SidebarHighlightInset)
                        .heightIn(min = 48.dp)
                        .testTag("sidebar_new_chat_button")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = SidebarRowInnerPadding, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.EditNote,
                            contentDescription = null,
                            tint = myra.accentPrimary,
                            modifier = Modifier.size(SidebarIconSize)
                        )
                        Spacer(modifier = Modifier.width(SidebarIconTextGap))
                        Text(
                            text = "New Chat",
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                modifier = Modifier.padding(horizontal = SidebarHighlightInset)
            )

            // 2. Scrollable ReUI Grouped Navigation Body
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .testTag("sidebar_content_list"),
                contentPadding = PaddingValues(top = 12.dp, bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                // GROUP: Core AI (aligned strictly to SidebarContentEdge = 24.dp)
                item {
                    SidebarGroupHeader(
                        title = "Core AI",
                        modifier = Modifier.testTag("sidebar_section_workspace")
                    )
                }

                item {
                    SidebarNavRow(
                        icon = Icons.Rounded.GraphicEq,
                        title = "Voice Live Mode",
                        trailingLabel = if (isVoiceConnected) "LIVE" else "VOICE",
                        trailingTint = if (isVoiceConnected) myra.success else MaterialTheme.colorScheme.onSurfaceVariant,
                        iconTag = "sidebar_icon_voice",
                        onClick = {
                            triggerTap()
                            onOpenVoiceLive()
                            onClose()
                        },
                        modifier = Modifier.testTag("sidebar_more_voice")
                    )
                }

                item {
                    SidebarNavRow(
                        icon = Icons.Rounded.AutoAwesome,
                        title = "MYRA Agent",
                        trailingLabel = "AUTO",
                        trailingTint = myra.accentPrimary,
                        onClick = {
                            triggerTap()
                            onOpenMuseAgent()
                            onClose()
                        },
                        modifier = Modifier.testTag("sidebar_more_muse_agent")
                    )
                }

                item {
                    Spacer(modifier = Modifier.height(6.dp))
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                        modifier = Modifier.padding(horizontal = SidebarContentEdge)
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                }

                // GROUP: Studios & Tools
                item {
                    SidebarGroupHeader(
                        title = "Studios & Tools",
                        modifier = Modifier.testTag("sidebar_section_studios")
                    )
                }

                item {
                    SidebarNavRow(
                        icon = Icons.Rounded.Brush,
                        title = "AI Image Studio",
                        trailingLabel = "FREE",
                        onClick = {
                            triggerTap()
                            onOpenImageStudio()
                            onClose()
                        },
                        modifier = Modifier.testTag("sidebar_more_image_studio")
                    )
                }

                item {
                    SidebarNavRow(
                        icon = Icons.Rounded.Android,
                        title = "Android App Builder",
                        trailingLabel = "BUILD",
                        onClick = {
                            triggerTap()
                            onOpenCodingAgent()
                            onClose()
                        },
                        modifier = Modifier.testTag("sidebar_more_coding_agent")
                    )
                }

                item {
                    SidebarNavRow(
                        icon = Icons.Rounded.Psychology,
                        title = "AI Brain & Tools",
                        trailingLabel = "TOOLS",
                        onClick = {
                            triggerTap()
                            onOpenSettingsSection(SettingsSection.AI_BRAIN_TOOLS)
                            onClose()
                        },
                        modifier = Modifier.testTag("sidebar_more_ai_brain_tools")
                    )
                }

                // Hairline divider between groups
                item {
                    Spacer(modifier = Modifier.height(6.dp))
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                        modifier = Modifier.padding(horizontal = SidebarContentEdge)
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                }

                // GROUP: Chat History (title aligned to 24.dp — 0.dp offset from icons below!)
                item {
                    SidebarGroupHeader(
                        title = "Chat History",
                        countText = if (allConversations.isNotEmpty()) "${allConversations.size}" else null,
                        trailingActionLabel = "See All",
                        trailingActionTag = "sidebar_see_all_history_button",
                        onTrailingAction = {
                            triggerTap()
                            onOpenFullHistory()
                            onClose()
                        },
                        modifier = Modifier.testTag("sidebar_section_history")
                    )
                }

                // Search input & filter chips (aligned cleanly to 24.dp rail)
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(
                                start = SidebarHighlightInset,
                                end = SidebarHighlightInset,
                                top = 2.dp,
                                bottom = 6.dp
                            ),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = {
                                Text(
                                    text = "Search chats...",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Search,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            },
                            trailingIcon = {
                                if (searchQuery.isNotEmpty()) {
                                    IconButton(onClick = { searchQuery = "" }) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = "Clear chat search",
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            },
                            singleLine = true,
                            shape = SidebarRowShape,
                            textStyle = MaterialTheme.typography.bodyMedium,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f),
                                focusedBorderColor = MaterialTheme.colorScheme.outline,
                                unfocusedBorderColor = Color.Transparent
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("sidebar_history_search_input")
                        )

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = SidebarRowInnerPadding)
                        ) {
                            SidebarHistoryFilter.entries.forEach { filter ->
                                MyraFloatingChip(
                                    selected = selectedFilter == filter,
                                    onClick = {
                                        triggerTap()
                                        selectedFilter = filter
                                    },
                                    label = filter.label,
                                    modifier = Modifier.testTag("sidebar_filter_${filter.name.lowercase()}")
                                )
                            }
                        }
                    }
                }

                // Conversation rows body
                when (conversationsState) {
                    is UiState.Loading -> {
                        item {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = SidebarContentEdge, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "Loading recent chats...",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    is UiState.Error -> {
                        item {
                            Text(
                                text = conversationsState.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(horizontal = SidebarContentEdge, vertical = 8.dp)
                            )
                        }
                    }

                    is UiState.Success -> {
                        if (visibleConversations.isEmpty()) {
                            item {
                                Surface(
                                    shape = SidebarRowShape,
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = SidebarHighlightInset, vertical = 4.dp)
                                        .testTag("sidebar_empty_history_card")
                                ) {
                                    Text(
                                        text = if (normalizedQuery.isNotEmpty() || selectedFilter != SidebarHistoryFilter.ALL) {
                                            "No matching conversations found."
                                        } else {
                                            "No chats yet. Tap \"New Chat\" above to start."
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(
                                            horizontal = SidebarRowInnerPadding,
                                            vertical = 12.dp
                                        )
                                    )
                                }
                            }
                        } else {
                            items(visibleConversations, key = { it.id }) { conversation ->
                                val isVoice = conversation.modelName.contains("live", ignoreCase = true) ||
                                    conversation.modelName.contains("audio", ignoreCase = true) ||
                                    conversation.title.startsWith("Voice Session", ignoreCase = true)
                                val isActive = conversation.id == activeConversationId
                                val dateText = conversation.updatedAt?.toDate()?.let { formatter.format(it) }
                                    ?: "Now"
                                SidebarConversationItem(
                                    conversation = conversation,
                                    dateText = dateText,
                                    isVoice = isVoice,
                                    isActive = isActive,
                                    onClick = {
                                        triggerTap()
                                        onSelectConversation(conversation)
                                        onClose()
                                    },
                                    modifier = Modifier.testTag("sidebar_conversation_${conversation.id}")
                                )
                            }

                            if (filteredConversations.size > visibleLimit && normalizedQuery.isEmpty()) {
                                item {
                                    SidebarNavRow(
                                        icon = Icons.Rounded.History,
                                        title = "Show All ${filteredConversations.size} Chats",
                                        onClick = {
                                            triggerTap()
                                            showAllRecent = true
                                        },
                                        modifier = Modifier.testTag("sidebar_expand_history_button")
                                    )
                                }
                            }
                        }
                    }
                }

                // Hairline divider between groups
                item {
                    Spacer(modifier = Modifier.height(6.dp))
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                        modifier = Modifier.padding(horizontal = SidebarContentEdge)
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                }

                // GROUP: Settings (title aligned to 24.dp — 0.dp offset from icons below!)
                item {
                    SidebarGroupHeader(
                        title = "Settings",
                        modifier = Modifier.testTag("sidebar_section_settings")
                    )
                }

                item {
                    SidebarNavRow(
                        icon = Icons.Rounded.Psychology,
                        title = "Behavior & Personality",
                        trailingLabel = settings.personalityMode.shortBadge,
                        onClick = {
                            triggerTap()
                            onOpenSettingsSection(SettingsSection.BEHAVIOR)
                            onClose()
                        },
                        modifier = Modifier.testTag("sidebar_more_behavior")
                    )
                }

                item {
                    SidebarNavRow(
                        icon = Icons.Rounded.Memory,
                        title = "AI Models & Engine",
                        trailingLabel = ModelCatalog.displayLabelForModel(settings.activeTextModel)
                            .substringBefore(" "),
                        onClick = {
                            triggerTap()
                            onOpenSettingsSection(SettingsSection.AI_MODELS)
                            onClose()
                        },
                        modifier = Modifier.testTag("sidebar_more_models")
                    )
                }

                item {
                    SidebarNavRow(
                        icon = Icons.Rounded.Key,
                        title = "API Keys & Routing",
                        onClick = {
                            triggerTap()
                            onOpenSettingsSection(SettingsSection.API_KEYS)
                            onClose()
                        },
                        modifier = Modifier.testTag("sidebar_more_api_keys")
                    )
                }

                item {
                    val wakeBadge = when {
                        settings.wakeWordAlwaysOnEnabled && isOrbOverlayVisible -> "ORB"
                        settings.wakeWordAlwaysOnEnabled -> "ON"
                        else -> "OFF"
                    }
                    SidebarNavRow(
                        icon = Icons.Rounded.RecordVoiceOver,
                        title = "Wake Word & Orb",
                        trailingLabel = wakeBadge,
                        trailingTint = if (settings.wakeWordAlwaysOnEnabled) myra.success else null,
                        onClick = {
                            triggerTap()
                            onOpenSettingsSection(SettingsSection.WAKE_WORD)
                            onClose()
                        },
                        modifier = Modifier.testTag("sidebar_more_wake_word")
                    )
                }

                item {
                    SidebarNavRow(
                        icon = Icons.Rounded.NotificationsActive,
                        title = "Background Monitor",
                        onClick = {
                            triggerTap()
                            onOpenSettingsSection(SettingsSection.BACKGROUND_MONITORING)
                            onClose()
                        },
                        modifier = Modifier.testTag("sidebar_more_background_monitor")
                    )
                }

                item {
                    SidebarNavRow(
                        icon = Icons.Rounded.Palette,
                        title = "Appearance & Theme",
                        trailingLabel = settings.themeMode.label,
                        onClick = {
                            triggerTap()
                            onOpenSettingsSection(SettingsSection.APPEARANCE)
                            onClose()
                        },
                        modifier = Modifier.testTag("sidebar_more_appearance")
                    )
                }

                item {
                    SidebarNavRow(
                        icon = Icons.Rounded.AdminPanelSettings,
                        title = "Permissions Center",
                        onClick = {
                            triggerTap()
                            onOpenSettingsSection(SettingsSection.PERMISSIONS)
                            onClose()
                        },
                        modifier = Modifier.testTag("sidebar_more_permissions")
                    )
                }

                item {
                    SidebarNavRow(
                        icon = Icons.Rounded.Settings,
                        title = "All Settings",
                        onClick = {
                            triggerTap()
                            onOpenAllSettings()
                            onClose()
                        },
                        modifier = Modifier.testTag("sidebar_more_settings")
                    )
                }

                item {
                    SidebarNavRow(
                        icon = Icons.Rounded.Info,
                        title = "About TOLBD & Legal",
                        trailingLabel = "TOLBD",
                        onClick = {
                            triggerTap()
                            onOpenAboutTolbd()
                            onClose()
                        },
                        modifier = Modifier.testTag("sidebar_more_about_tolbd")
                    )
                }
            }

            // 3. Minimal Sticky Footer (aligned cleanly to SidebarContentEdge = 24.dp)
            HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(horizontal = SidebarContentEdge, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val nextTheme = if (myra.isDark) ThemeMode.LIGHT else ThemeMode.DARK
                MyraFloatingChip(
                    selected = myra.isDark,
                    onClick = {
                        triggerTap()
                        onToggleTheme(nextTheme)
                    },
                    label = if (myra.isDark) "Dark Mode" else "Paper Light",
                    leadingIcon = if (myra.isDark) Icons.Rounded.DarkMode else Icons.Rounded.LightMode,
                    modifier = Modifier.testTag("sidebar_theme_toggle_chip")
                )
                Text(
                    text = "© 2026 TOLBD · v${BuildConfig.VERSION_NAME}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/**
 * ReUI Group Header:
 * Starts at exactly [SidebarContentEdge] (24.dp) — 0.dp horizontal offset from every icon below.
 * Ignores where the rounded highlight box begins (12.dp).
 */
@Composable
private fun SidebarGroupHeader(
    title: String,
    countText: String? = null,
    trailingActionLabel: String? = null,
    trailingActionTag: String? = null,
    onTrailingAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = SidebarContentEdge,
                end = SidebarContentEdge,
                top = 6.dp,
                bottom = 4.dp
            ),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = FontWeight.Medium
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = modifier
            )
            if (!countText.isNullOrBlank()) {
                Text(
                    text = countText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                )
            }
        }
        if (onTrailingAction != null && !trailingActionLabel.isNullOrBlank()) {
            Surface(
                onClick = onTrailingAction,
                shape = RoundedCornerShape(8.dp),
                color = Color.Transparent,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .let { base -> if (trailingActionTag != null) base.testTag(trailingActionTag) else base }
            ) {
                Box(
                    contentAlignment = Alignment.CenterEnd,
                    modifier = Modifier.padding(horizontal = 4.dp)
                ) {
                    Text(
                        text = trailingActionLabel,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

/**
 * Flat ReUI-style row wrapper where the highlight rectangle starts at [SidebarHighlightInset] (12.dp)
 * and the inner content (icon) starts at [SidebarRowInnerPadding] (12.dp) inside = exact 24.dp guide.
 */
@Composable
private fun SidebarHighlightRow(
    isHighlighted: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit
) {
    val myra = MaterialTheme.myraColors
    val interactionSource = remember { MutableInteractionSource() }
    val scale = rememberFloatingScale(interactionSource, pressedScale = 0.985f)
    val bgColor = if (isHighlighted) {
        if (myra.isDark) {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f)
        }
    } else {
        Color.Transparent
    }

    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        shape = SidebarRowShape,
        color = bgColor,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = SidebarHighlightInset)
            .heightIn(min = 48.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = SidebarRowInnerPadding, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = content
        )
    }
}

@Composable
private fun SidebarConversationItem(
    conversation: Conversation,
    dateText: String,
    isVoice: Boolean,
    isActive: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val myra = MaterialTheme.myraColors
    val iconColor = when {
        isActive -> MaterialTheme.colorScheme.onSurface
        isVoice -> myra.success
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    SidebarHighlightRow(
        isHighlighted = isActive,
        onClick = onClick,
        modifier = modifier
    ) {
        Icon(
            imageVector = if (isVoice) Icons.Rounded.GraphicEq else Icons.AutoMirrored.Rounded.Chat,
            contentDescription = null,
            tint = iconColor,
            modifier = Modifier
                .size(SidebarIconSize)
                .testTag("sidebar_conversation_icon_${conversation.id}")
        )
        Spacer(modifier = Modifier.width(SidebarIconTextGap))
        Text(
            text = conversation.title.ifBlank { "Untitled Chat" },
            style = MaterialTheme.typography.bodyMedium.copy(
                fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal
            ),
            color = if (isActive) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.88f)
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = dateText,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
    }
}

@Composable
private fun SidebarNavRow(
    icon: ImageVector,
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isSelected: Boolean = false,
    trailingLabel: String? = null,
    trailingTint: Color? = null,
    iconTag: String? = null
) {
    SidebarHighlightRow(
        isHighlighted = isSelected,
        onClick = onClick,
        modifier = modifier
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (isSelected) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier
                .size(SidebarIconSize)
                .let { base -> if (iconTag != null) base.testTag(iconTag) else base }
        )
        Spacer(modifier = Modifier.width(SidebarIconTextGap))
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
            ),
            color = if (isSelected) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.88f)
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (!trailingLabel.isNullOrBlank()) {
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = trailingLabel,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = if (trailingTint != null) FontWeight.SemiBold else FontWeight.Normal
                ),
                color = trailingTint ?: MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}
