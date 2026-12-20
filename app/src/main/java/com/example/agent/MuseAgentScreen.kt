/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.agent

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.chat.ChatPhotoViewerDialog
import com.example.chat.MarkdownMessageText
import com.example.chat.PlacesMessageSection
import com.example.places.LocalPlacesRepository
import com.example.ui.theme.myraColors

private val STARTER_MISSIONS = listOf(
    "Gazipur printing shops" to "Gazipur-এর সেরা প্রিন্টিং দোকানগুলো খুঁজে একটি comparison report দাও",
    "Phones under 30k" to "Research top Android phones under 30,000 BDT in Bangladesh 2026 and compare cameras & battery",
    "Cox's Bazar trip" to "Plan a 3-day Cox's Bazar budget trip under 10,000 BDT with hotel & travel research",
    "Send email plan" to "Research best freelance cover letter tips and pause before sending email draft"
)

@Composable
fun MuseAgentScreen(
    viewModel: MuseAgentViewModel,
    onBack: () -> Unit,
    onSendReportToChat: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val myra = MaterialTheme.myraColors
    var inspectedImage by remember { mutableStateOf<Pair<String, String>?>(null) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .testTag("muse_agent_screen")
    ) {
        // Top header bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("agent_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
                Column {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "MYRA Agent",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Surface(
                            shape = CircleShape,
                            color = (if (uiState.isBusy) myra.success else myra.accentPrimary).copy(alpha = 0.16f)
                        ) {
                            Text(
                                text = if (uiState.isBusy) "LIVE" else "AUTO",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = if (uiState.isBusy) myra.success else myra.accentPrimary,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Text(
                        text = "Autonomous planner · Live browser · Sentinel",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (uiState.isBusy) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    IconButton(
                        onClick = viewModel::pauseActiveMission,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("agent_pause_button")
                    ) {
                        Icon(Icons.Rounded.Pause, contentDescription = "Pause mission", tint = myra.warning)
                    }
                    IconButton(
                        onClick = viewModel::cancelActiveMission,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("agent_cancel_button")
                    ) {
                        Icon(Icons.Rounded.Stop, contentDescription = "Stop mission", tint = myra.danger)
                    }
                }
            } else if (uiState.activeMission?.status == AgentRunStatus.PAUSED) {
                IconButton(
                    onClick = viewModel::resumeActiveMission,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("agent_resume_button")
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = "Resume mission", tint = myra.success)
                }
            }
        }

        // Unified segmented tabs: Timeline | Live Browser | Missions
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 4.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                AgentWorkspaceTab.entries.forEach { tab ->
                    val selected = uiState.activeTab == tab
                    Surface(
                        onClick = { viewModel.selectTab(tab) },
                        shape = RoundedCornerShape(9.dp),
                        color = if (selected) MaterialTheme.colorScheme.surface else Color.Transparent,
                        border = if (selected) BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant) else null,
                        shadowElevation = 0.dp,
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .testTag("agent_tab_${tab.name.lowercase()}")
                    ) {
                        Box(
                            modifier = Modifier.padding(vertical = 9.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (tab == AgentWorkspaceTab.HISTORY && uiState.missions.isNotEmpty()) {
                                    "${tab.label} (${uiState.missions.size})"
                                } else tab.label,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                                ),
                                color = if (selected) {
                                    MaterialTheme.colorScheme.onSurface
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        // Error / Status banners
        AnimatedVisibility(visible = !uiState.errorBanner.isNullOrBlank()) {
            uiState.errorBanner?.let { err ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = myra.danger.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, myra.danger.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 4.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = myra.danger, modifier = Modifier.size(18.dp))
                        Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
                        IconButton(onClick = viewModel::clearBanners, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Rounded.Close, contentDescription = "Dismiss error", modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
        }

        // Main Workspace Body
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 6.dp)
        ) {
            when (uiState.activeTab) {
                AgentWorkspaceTab.TIMELINE -> AgentTimelinePane(
                    mission = uiState.activeMission,
                    onApproveStep = viewModel::approvePendingStep,
                    onSkipStep = viewModel::skipPendingStep,
                    onOpenUrl = viewModel::openSourceInBrowser,
                    onStarterClick = viewModel::launchStarterGoal,
                    onOpenImage = { uri, cap -> inspectedImage = uri to cap },
                    onCopyReport = { text ->
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("MYRA Agent Report", text))
                        Toast.makeText(context, "Report copied.", Toast.LENGTH_SHORT).show()
                    },
                    onShareReport = { text ->
                        runCatching {
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, text)
                            }
                            context.startActivity(Intent.createChooser(send, "Share Agent Report"))
                        }
                    },
                    onSendToChat = onSendReportToChat
                )

                AgentWorkspaceTab.BROWSER -> AgentLiveBrowserView(
                    targetUrl = uiState.activeMission?.browserUrl.orEmpty(),
                    isAgentActive = uiState.isBusy,
                    onUrlChanged = viewModel::onBrowserUrlChanged,
                    onReadPageForAgent = viewModel::onCapturedBrowserPage
                )

                AgentWorkspaceTab.HISTORY -> AgentMissionsHistoryPane(
                    missions = uiState.missions,
                    activeMissionId = uiState.activeMission?.id,
                    onSelect = viewModel::selectMission,
                    onDelete = viewModel::deleteMission
                )
            }
        }

        // Bottom Autonomous Goal Composer
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            shadowElevation = 4.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                BasicTextField(
                    value = uiState.goalInput,
                    onValueChange = viewModel::onGoalInputChanged,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        color = MaterialTheme.colorScheme.onSurface
                    ),
                    cursorBrush = SolidColor(myra.accentPrimary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { viewModel.startMission() }),
                    decorationBox = { inner ->
                        Box(modifier = Modifier.padding(vertical = 10.dp)) {
                            if (uiState.goalInput.isBlank()) {
                                Text(
                                    text = "Give MYRA Agent a goal to run...",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            inner()
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("agent_goal_input")
                )

                Surface(
                    onClick = { viewModel.startMission() },
                    shape = CircleShape,
                    color = if (uiState.goalInput.isNotBlank()) myra.accentPrimary else MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("agent_run_goal_button")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Send,
                            contentDescription = "Run autonomous agent mission",
                            tint = if (uiState.goalInput.isNotBlank()) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }

    inspectedImage?.let { (uri, caption) ->
        ChatPhotoViewerDialog(
            imageUri = uri,
            caption = caption,
            onSaveToGallery = { Result.failure(UnsupportedOperationException("Save supported on chat photos.")) },
            onResolveShareUri = { null },
            onDismiss = { inspectedImage = null }
        )
    }
}

@Composable
private fun AgentTimelinePane(
    mission: AgentMission?,
    onApproveStep: () -> Unit,
    onSkipStep: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onStarterClick: (String) -> Unit,
    onOpenImage: (String, String) -> Unit,
    onCopyReport: (String) -> Unit,
    onShareReport: (String) -> Unit,
    onSendToChat: (String) -> Unit
) {
    val myra = MaterialTheme.myraColors
    if (mission == null) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = myra.accentPrimary.copy(alpha = if (myra.isDark) 0.14f else 0.08f),
                    border = BorderStroke(1.dp, myra.accentPrimary.copy(alpha = 0.28f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = myra.accentPrimary, modifier = Modifier.size(30.dp))
                        Text(
                            text = "MYRA Autonomous Agent",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Give a multi-step goal. MYRA plans the steps, researches live web pages & OpenStreetMap places, opens pages in the Live Browser, pauses at Sentinel approval checkpoints, and writes a grounded final report.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            item {
                Text(
                    text = "Quick Missions",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            items(STARTER_MISSIONS) { (label, prompt) ->
                Surface(
                    onClick = { onStarterClick(prompt) },
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.90f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("agent_starter_${label.lowercase().replace(" ", "_")}")
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(label, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                        Text(prompt, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Active Mission Summary Header
        item(key = "mission_header") {
            val statusColor = colorForRunStatus(mission.status, myra.accentPrimary, myra.success, myra.warning, myra.danger)
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                border = BorderStroke(1.dp, statusColor.copy(alpha = 0.42f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = mission.title,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(8.dp))
                        Surface(shape = CircleShape, color = statusColor.copy(alpha = 0.16f)) {
                            Text(
                                text = mission.status.label,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = statusColor,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                            )
                        }
                    }
                    if (mission.summary.isNotBlank()) {
                        Text(mission.summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (mission.steps.isNotEmpty()) {
                        LinearProgressIndicator(
                            progress = { mission.progressFraction },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(CircleShape),
                            color = statusColor
                        )
                    }
                }
            }
        }

        // Timeline Steps
        itemsIndexed(mission.steps, key = { _, step -> step.id }) { idx, step ->
            AgentTimelineStepCard(
                index = idx,
                step = step,
                fallbackBrowserUrl = mission.browserUrl,
                onApprove = onApproveStep,
                onSkip = onSkipStep,
                onOpenUrl = onOpenUrl
            )
        }

        // Verified Sources horizontal strip
        if (mission.sources.isNotEmpty()) {
            item(key = "sources_strip") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Verified Sources (${mission.sources.size})",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        mission.sources.forEach { src ->
                            Surface(
                                onClick = { onOpenUrl(src.url) },
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(Icons.Rounded.Language, contentDescription = null, tint = myra.accentPrimary, modifier = Modifier.size(16.dp))
                                    Text(
                                        text = src.title.take(28),
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Final Report Card
        if (mission.finalReportMarkdown.isNotBlank()) {
            item(key = "final_report") {
                val parsed = remember(mission.finalReportMarkdown) {
                    LocalPlacesRepository.extractPlacesBlock(mission.finalReportMarkdown)
                }
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                    border = BorderStroke(1.dp, myra.success.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("agent_final_report_card")
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "Final Agent Report",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = myra.success
                        )
                        if (parsed.bodyMarkdown.isNotBlank()) {
                            MarkdownMessageText(
                                markdown = parsed.bodyMarkdown,
                                markdownEnabled = true,
                                textColor = MaterialTheme.colorScheme.onSurface,
                                hapticEnabled = false
                            )
                        }
                        parsed.placesBlock?.let { block ->
                            PlacesMessageSection(block = block, onOpenImage = onOpenImage)
                        }
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { onCopyReport(parsed.bodyMarkdown) },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("Copy")
                            }
                            OutlinedButton(
                                onClick = { onShareReport(parsed.bodyMarkdown) },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("Share")
                            }
                            Button(
                                onClick = { onSendToChat(mission.finalReportMarkdown) },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Text("Open in Chat")
                            }
                        }
                    }
                }
            }
        }

        // Follow-up suggestions
        if (mission.followUpPrompts.isNotEmpty() && mission.status == AgentRunStatus.COMPLETED) {
            item(key = "follow_ups") {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    mission.followUpPrompts.forEach { prompt ->
                        Surface(
                            onClick = { onStarterClick(prompt) },
                            shape = CircleShape,
                            color = myra.accentPrimary.copy(alpha = 0.12f),
                            border = BorderStroke(1.dp, myra.accentPrimary.copy(alpha = 0.35f)),
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Text(
                                text = prompt,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = myra.accentPrimary,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                            )
                        }
                    }
                }
            }
        }

        // Live activity log strip
        if (mission.logs.isNotEmpty()) {
            item(key = "activity_logs") {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Execution Log",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        mission.logs.takeLast(8).forEach { log ->
                            Text(
                                text = "[${log.tag}] ${log.message}",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                color = if (log.isError) myra.danger else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AgentTimelineStepCard(
    index: Int,
    step: AgentStep,
    fallbackBrowserUrl: String,
    onApprove: () -> Unit,
    onSkip: () -> Unit,
    onOpenUrl: (String) -> Unit
) {
    val myra = MaterialTheme.myraColors
    val pulse = rememberInfiniteTransition(label = "step_pulse")
    val pulseAlpha by pulse.animateFloat(
        initialValue = 0.45f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(tween(750, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "pulse_alpha"
    )
    val tint = when (step.status) {
        AgentStepStatus.COMPLETED -> myra.success
        AgentStepStatus.RUNNING -> myra.accentPrimary.copy(alpha = pulseAlpha)
        AgentStepStatus.AWAITING_APPROVAL -> myra.warning
        AgentStepStatus.FAILED -> myra.danger
        AgentStepStatus.SKIPPED, AgentStepStatus.PENDING -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = if (step.status == AgentStepStatus.AWAITING_APPROVAL) {
            myra.warning.copy(alpha = 0.12f)
        } else {
            MaterialTheme.colorScheme.surface.copy(alpha = 0.90f)
        },
        border = BorderStroke(
            width = if (step.status == AgentStepStatus.RUNNING || step.status == AgentStepStatus.AWAITING_APPROVAL) 1.4.dp else 1.dp,
            color = if (step.status == AgentStepStatus.RUNNING || step.status == AgentStepStatus.AWAITING_APPROVAL) tint else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("agent_step_$index")
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                when (step.status) {
                    AgentStepStatus.RUNNING -> CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = myra.accentPrimary)
                    AgentStepStatus.COMPLETED -> Icon(Icons.Rounded.CheckCircle, contentDescription = "Completed", tint = myra.success, modifier = Modifier.size(20.dp))
                    AgentStepStatus.AWAITING_APPROVAL -> Icon(Icons.Rounded.Security, contentDescription = "Approval required", tint = myra.warning, modifier = Modifier.size(20.dp))
                    AgentStepStatus.FAILED -> Icon(Icons.Rounded.ErrorOutline, contentDescription = "Failed", tint = myra.danger, modifier = Modifier.size(20.dp))
                    else -> Icon(Icons.Rounded.RadioButtonUnchecked, contentDescription = "Queued", tint = tint, modifier = Modifier.size(20.dp))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${index + 1}. ${step.title}",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "${step.type.label} · ${step.status.label}",
                        style = MaterialTheme.typography.labelSmall,
                        color = tint
                    )
                }
                when (step.type) {
                    AgentStepType.WEB_RESEARCH, AgentStepType.OPEN_BROWSER ->
                        Icon(Icons.Rounded.Public, contentDescription = null, tint = myra.accentPrimary, modifier = Modifier.size(16.dp))
                    AgentStepType.LOCAL_PLACES ->
                        Icon(Icons.Rounded.LocationOn, contentDescription = null, tint = myra.success, modifier = Modifier.size(16.dp))
                    else -> Unit
                }
            }

            if (step.description.isNotBlank()) {
                Text(step.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (step.outputSummary.isNotBlank()) {
                Text(
                    text = step.outputSummary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .padding(8.dp)
                )
            }
            if (step.errorDetail.isNotBlank()) {
                Text(step.errorDetail, style = MaterialTheme.typography.bodySmall, color = myra.danger)
            }
            if (step.type == AgentStepType.OPEN_BROWSER && step.status == AgentStepStatus.COMPLETED) {
                val targetUrl = step.queryOrTarget.ifBlank { fallbackBrowserUrl }
                if (targetUrl.isNotBlank()) {
                    OutlinedButton(
                        onClick = { onOpenUrl(targetUrl) },
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(Icons.Rounded.Language, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("View in Live Browser")
                    }
                }
            }

            // Sentinel approval controls
            if (step.status == AgentStepStatus.AWAITING_APPROVAL) {
                Text(
                    text = step.approvalReason.ifBlank { "Sentinel paused before this sensitive action. Continue?" },
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = onApprove,
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .testTag("agent_sentinel_approve_button")
                    ) {
                        Text("Approve & Continue")
                    }
                    OutlinedButton(
                        onClick = onSkip,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("agent_sentinel_skip_button")
                    ) {
                        Text("Skip")
                    }
                }
            }
        }
    }
}

@Composable
private fun AgentMissionsHistoryPane(
    missions: List<AgentMission>,
    activeMissionId: String?,
    onSelect: (String) -> Unit,
    onDelete: (String) -> Unit
) {
    val myra = MaterialTheme.myraColors
    if (missions.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                text = "No saved agent missions yet.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items(missions, key = { it.id }) { mission ->
            val isSelected = mission.id == activeMissionId
            val statusColor = colorForRunStatus(mission.status, myra.accentPrimary, myra.success, myra.warning, myra.danger)
            Surface(
                onClick = { onSelect(mission.id) },
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = if (isSelected) 0.98f else 0.88f),
                border = BorderStroke(if (isSelected) 1.4.dp else 1.dp, if (isSelected) myra.accentPrimary else MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(mission.title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(mission.goal, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${mission.status.label} · ${mission.completedStepsCount}/${mission.steps.size} steps", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold), color = statusColor)
                    }
                    IconButton(onClick = { onDelete(mission.id) }, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete mission", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

private fun colorForRunStatus(
    status: AgentRunStatus,
    primary: Color,
    success: Color,
    warning: Color,
    danger: Color
): Color = when (status) {
    AgentRunStatus.COMPLETED -> success
    AgentRunStatus.AWAITING_APPROVAL, AgentRunStatus.PAUSED -> warning
    AgentRunStatus.FAILED, AgentRunStatus.CANCELLED -> danger
    AgentRunStatus.PLANNING, AgentRunStatus.RUNNING -> primary
}
