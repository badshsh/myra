/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.history

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.authentication.AuthErrorBanner
import com.example.core.ChatHapticCue
import com.example.core.UiState
import com.example.core.performChatHaptic
import com.example.domain.model.Conversation
import com.example.presentation.components.MyraFloatingActionPill
import com.example.presentation.components.MyraFloatingChip
import com.example.presentation.components.MyraFloatingCircleButton
import com.example.presentation.components.MyraGlassCard
import com.example.presentation.components.MyraScreenHeaderBar
import com.example.presentation.components.MyraSparkleOrbBadge
import com.example.presentation.components.rememberFloatingScale
import com.example.ui.theme.myraColors
import java.text.SimpleDateFormat
import java.util.Locale

private enum class HistoryFilter(val label: String) {
    ALL("All"),
    VOICE("Voice"),
    TEXT("Text")
}

@Composable
fun HistoryScreen(
    viewModel: HistoryViewModel,
    onSelectConversation: (Conversation) -> Unit,
    onNewConversation: () -> Unit,
    onOpenVoice: () -> Unit = {},
    onOpenModels: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onOpenWakeWord: () -> Unit = {},
    onOpenProfile: () -> Unit = {},
    onOpenSidebar: () -> Unit = {},
    userName: String = "Explorer",
    photoUrl: String? = null,
    modifier: Modifier = Modifier
) {
    val view = LocalView.current
    val composeHaptic = LocalHapticFeedback.current
    val uiState by viewModel.conversationsState.collectAsStateWithLifecycle()
    val query by viewModel.searchQuery.collectAsStateWithLifecycle()
    val actionError by viewModel.actionError.collectAsStateWithLifecycle()
    val myra = MaterialTheme.myraColors

    var selectedFilter by remember { mutableStateOf(HistoryFilter.ALL) }
    var showSearchBar by remember { mutableStateOf(false) }
    var renamingConv by remember { mutableStateOf<Conversation?>(null) }
    var renameText by remember { mutableStateOf("") }
    var deletingConv by remember { mutableStateOf<Conversation?>(null) }
    val formatter = remember {
        SimpleDateFormat("MMM d, yyyy · hh:mm a", Locale.getDefault())
    }

    Column(modifier = modifier.fillMaxSize()) {
        // Reference Screen 1 Top Bar: Menu circle | MYRA ⌄ | Compose circle
        MyraScreenHeaderBar(
            title = "MYRA",
            showDropdownChevron = true,
            onTitleClick = onOpenModels,
            leftIcon = Icons.Rounded.Menu,
            leftContentDescription = "Open MYRA sidebar",
            onLeftClick = {
                performChatHaptic(view, composeHaptic, ChatHapticCue.LIGHT_TAP, enabled = true)
                onOpenSidebar()
            },
            leftTestTag = "history_open_sidebar_button",
            rightIcon = Icons.Rounded.EditNote,
            rightContentDescription = "Start new conversation",
            onRightClick = {
                performChatHaptic(view, composeHaptic, ChatHapticCue.LIGHT_TAP, enabled = true)
                onNewConversation()
            },
            rightTestTag = "history_new_chat_fab",
            trailingContent = {
                com.example.presentation.components.MyraProfileAvatarChip(
                    photoUrl = photoUrl,
                    displayName = userName,
                    onClick = {
                        performChatHaptic(view, composeHaptic, ChatHapticCue.LIGHT_TAP, enabled = true)
                        onOpenProfile()
                    },
                    size = 38.dp,
                    modifier = Modifier.testTag("history_header_profile_button")
                )
            }
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Spotlight Card matching top hero card in Reference Screen 1
            item {
                MyraGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    highlighted = true,
                    onClick = onOpenWakeWord
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        MyraSparkleOrbBadge(size = 44.dp)
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "MYRA Wake & Live Agent",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                            )
                            Text(
                                text = "Hands-free voice, camera vision & orb ready.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = "Open Wake Word settings",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // 3 Square Glossy Orb Shortcut Cards matching Screen 1 (AI Bots / AI Models / Library)
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    HubFeatureSquareCard(
                        title = "Voice Live",
                        icon = Icons.Rounded.GraphicEq,
                        orbTopColor = Color(0xFF6EE7B7),
                        orbBottomColor = Color(0xFF059669),
                        onClick = onOpenVoice,
                        modifier = Modifier.weight(1f)
                    )
                    HubFeatureSquareCard(
                        title = "AI Models",
                        icon = Icons.Rounded.Memory,
                        orbTopColor = Color(0xFFFDBA74),
                        orbBottomColor = Color(0xFFEA580C),
                        onClick = onOpenModels,
                        modifier = Modifier.weight(1f)
                    )
                    HubFeatureSquareCard(
                        title = "Settings",
                        icon = Icons.Rounded.Tune,
                        orbTopColor = Color(0xFFD8B4FE),
                        orbBottomColor = Color(0xFF7C3AED),
                        onClick = onOpenSettings,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // "Your chat history" header + See All / Search toggle
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Your chat history",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            MyraFloatingCircleButton(
                                onClick = { showSearchBar = !showSearchBar },
                                icon = if (showSearchBar) Icons.Rounded.Close else Icons.Rounded.Search,
                                contentDescription = "Search chat history",
                                size = 48.dp,
                                iconSize = 20.dp,
                                contentColor = myra.accentPrimary,
                                restingElevation = 4.dp
                            )
                            MyraFloatingActionPill(
                                label = if (showSearchBar) "Done" else "See All",
                                highlighted = showSearchBar,
                                onClick = {
                                    selectedFilter = HistoryFilter.ALL
                                    showSearchBar = !showSearchBar
                                }
                            )
                        }
                    }

                    AnimatedVisibility(visible = showSearchBar || query.isNotBlank()) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = query,
                                onValueChange = viewModel::onSearchQueryChanged,
                                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                                placeholder = { Text("Search conversations or models...") },
                                singleLine = true,
                                shape = RoundedCornerShape(20.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedContainerColor = MaterialTheme.colorScheme.surface,
                                    unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                                    focusedBorderColor = myra.accentPrimary,
                                    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("history_search_input")
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                HistoryFilter.entries.forEach { filter ->
                                    MyraFloatingChip(
                                        selected = selectedFilter == filter,
                                        onClick = { selectedFilter = filter },
                                        label = filter.label
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (!actionError.isNullOrBlank()) {
                item {
                    AuthErrorBanner(actionError.orEmpty())
                }
            }

            when (val state = uiState) {
                is UiState.Loading -> {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 48.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(color = myra.accentPrimary)
                        }
                    }
                }
                is UiState.Error -> {
                    item { AuthErrorBanner(state.message) }
                }
                is UiState.Success -> {
                    val filteredConversations = when (selectedFilter) {
                        HistoryFilter.ALL -> state.data
                        HistoryFilter.VOICE -> state.data.filter {
                            it.title.startsWith("Voice:", ignoreCase = true) ||
                                it.modelName.contains("native-audio", ignoreCase = true)
                        }
                        HistoryFilter.TEXT -> state.data.filterNot {
                            it.title.startsWith("Voice:", ignoreCase = true) ||
                                it.modelName.contains("native-audio", ignoreCase = true)
                        }
                    }

                    if (filteredConversations.isEmpty()) {
                        item {
                            MyraGlassCard(modifier = Modifier.fillMaxWidth()) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 24.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.History,
                                        contentDescription = null,
                                        tint = myra.accentPrimary,
                                        modifier = Modifier.size(40.dp)
                                    )
                                    Spacer(modifier = Modifier.height(10.dp))
                                    Text(
                                        text = if (state.data.isEmpty()) "No conversations yet" else "No matching ${selectedFilter.label.lowercase()} sessions",
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = "Tap the compose icon above to start chatting with MYRA.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    } else {
                        item {
                            Surface(
                                shape = RoundedCornerShape(22.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                shadowElevation = if (myra.isDark) 2.dp else 2.5.dp,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column {
                                    filteredConversations.forEachIndexed { index, conv ->
                                        val isVoiceSession = conv.title.startsWith("Voice:", ignoreCase = true) ||
                                            conv.modelName.contains("native-audio", ignoreCase = true)
                                        val badgeBg = if (isVoiceSession) {
                                            Color(0xFFFDF2F8)
                                        } else {
                                            Color(0xFFFEF9C3)
                                        }
                                        val badgeTint = if (isVoiceSession) {
                                            Color(0xFFDB2777)
                                        } else {
                                            Color(0xFFCA8A04)
                                        }
                                        val timeText = conv.updatedAt?.toDate()?.let {
                                            formatter.format(it)
                                        } ?: "Just now"

                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    performChatHaptic(view, composeHaptic, ChatHapticCue.LIGHT_TAP, enabled = true)
                                                    onSelectConversation(conv)
                                                }
                                                .padding(horizontal = 14.dp, vertical = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Surface(
                                                shape = CircleShape,
                                                color = if (myra.isDark) badgeTint.copy(alpha = 0.16f) else badgeBg,
                                                modifier = Modifier.size(40.dp)
                                            ) {
                                                Box(contentAlignment = Alignment.Center) {
                                                    Icon(
                                                        imageVector = if (isVoiceSession) {
                                                            Icons.Rounded.GraphicEq
                                                        } else {
                                                            Icons.Rounded.ChatBubbleOutline
                                                        },
                                                        contentDescription = null,
                                                        tint = badgeTint,
                                                        modifier = Modifier.size(19.dp)
                                                    )
                                                }
                                            }
                                            Spacer(modifier = Modifier.width(12.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = conv.title,
                                                    style = MaterialTheme.typography.titleSmall.copy(
                                                        fontWeight = FontWeight.SemiBold
                                                    ),
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Spacer(modifier = Modifier.height(2.dp))
                                                Text(
                                                    text = timeText,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            IconButton(
                                                onClick = {
                                                    renameText = conv.title
                                                    renamingConv = conv
                                                }
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Edit,
                                                    contentDescription = "Rename conversation",
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.size(17.dp)
                                                )
                                            }
                                            IconButton(
                                                onClick = { deletingConv = conv }
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.DeleteOutline,
                                                    contentDescription = "Delete conversation",
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.size(17.dp)
                                                )
                                            }
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        if (index < filteredConversations.lastIndex) {
                                            HorizontalDivider(
                                                modifier = Modifier.padding(start = 66.dp, end = 14.dp),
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

            item { Spacer(modifier = Modifier.height(14.dp)) }
        }
    }

    renamingConv?.let { conv ->
        AlertDialog(
            onDismissRequest = { renamingConv = null },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Rename Conversation") },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    singleLine = true,
                    label = { Text("Conversation Title") },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.renameConversation(conv.id, renameText)
                        renamingConv = null
                    }
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { renamingConv = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    deletingConv?.let { conv ->
        AlertDialog(
            onDismissRequest = { deletingConv = null },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Delete Conversation?") },
            text = { Text("Permanently remove \"${conv.title}\" and all its messages?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteConversation(conv.id)
                        deletingConv = null
                    }
                ) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingConv = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun HubFeatureSquareCard(
    title: String,
    icon: ImageVector,
    orbTopColor: Color,
    orbBottomColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val myra = MaterialTheme.myraColors
    val interactionSource = remember { MutableInteractionSource() }
    val scale = rememberFloatingScale(interactionSource, pressedScale = 0.95f)
    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        modifier = modifier.graphicsLayer {
            scaleX = scale
            scaleY = scale
        },
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = if (myra.isDark) 4.dp else 6.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier.size(46.dp),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val c = Offset(size.width / 2f, size.height / 2f)
                    val r = size.minDimension / 2f
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(orbBottomColor.copy(alpha = 0.25f), Color.Transparent),
                            center = c,
                            radius = r
                        ),
                        radius = r,
                        center = c
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(Color.White.copy(alpha = 0.85f), orbTopColor, orbBottomColor),
                            center = Offset(c.x - r * 0.25f, c.y - r * 0.25f),
                            radius = r * 1.25f
                        ),
                        radius = r * 0.80f,
                        center = c
                    )
                }
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(19.dp)
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
