/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.settings

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BusinessCenter
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Mood
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.SentimentSatisfiedAlt
import androidx.compose.material.icons.rounded.SmartToy
import androidx.compose.material.icons.rounded.Spa
import androidx.compose.material.icons.rounded.TheaterComedy
import androidx.compose.material.icons.rounded.VolunteerActivism
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.personality.PersonalityMode
import com.example.presentation.components.MyraFloatingCircleButton
import com.example.presentation.components.MyraGlassCard
import com.example.presentation.components.StatusBadgePill
import com.example.ui.theme.myraColors

@Composable
fun BehaviorSettingsSubScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    BehaviorSettingsContent(
        activeMode = settings.personalityMode,
        isLocked = settings.personalityLocked,
        feedbackMessage = uiState.feedbackMessage,
        onSelectMode = viewModel::setPersonalityMode,
        onBack = onBack,
        modifier = modifier
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BehaviorSettingsContent(
    activeMode: PersonalityMode,
    isLocked: Boolean,
    feedbackMessage: String?,
    onSelectMode: (PersonalityMode) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val myra = MaterialTheme.myraColors
    val activeAccent = accentForPersonality(activeMode)

    Column(modifier = modifier.fillMaxSize()) {
        // Pinned Sci-Fi Top Bar
        Surface(
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f),
            tonalElevation = 2.dp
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
                        restingElevation = if (myra.isDark) 4.dp else 5.dp,
                        modifier = Modifier.testTag("behavior_back_button")
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Behavior",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                        )
                        Text(
                            text = "Centralized MYRA Personality & Voice Control",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    StatusBadgePill(
                        label = activeMode.shortBadge,
                        accentColor = activeAccent
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (!feedbackMessage.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = myra.success.copy(alpha = 0.11f),
                    border = BorderStroke(1.dp, myra.success.copy(alpha = 0.32f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = feedbackMessage,
                        color = myra.success,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                    )
                }
            }

            // Active Mode Sci-Fi Telemetry Hero Card
            ActiveModeHeroCard(
                activeMode = activeMode,
                isLocked = isLocked,
                accent = activeAccent
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "PERSONALITY MODES (${PersonalityMode.entries.size})",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = myra.accentPrimary
                )
                Text(
                    text = "Controls Text Chat & Live Voice together",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Responsive 1-Column (Compact) / 2-Column (Tablet/Expanded) Grid of 12 Personality Cards
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val twoColumns = maxWidth >= 600.dp
                val modes = PersonalityMode.entries
                if (twoColumns) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        modes.chunked(2).forEach { rowModes ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                rowModes.forEach { mode ->
                                    PersonalityModeCard(
                                        mode = mode,
                                        selected = mode == activeMode,
                                        onClick = { onSelectMode(mode) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                if (rowModes.size == 1) {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        modes.forEach { mode ->
                            PersonalityModeCard(
                                mode = mode,
                                selected = mode == activeMode,
                                onClick = { onSelectMode(mode) },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ActiveModeHeroCard(
    activeMode: PersonalityMode,
    isLocked: Boolean,
    accent: Color
) {
    val myra = MaterialTheme.myraColors
    val animatedAccent by animateColorAsState(
        targetValue = accent,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "heroAccent"
    )

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = 1.6.dp,
            brush = Brush.linearGradient(
                listOf(animatedAccent, myra.accentSecondary.copy(alpha = 0.7f))
            )
        ),
        shadowElevation = if (myra.isDark) 6.dp else 8.dp,
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {}
            .testTag("behavior_active_indicator")
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            animatedAccent.copy(alpha = if (myra.isDark) 0.22f else 0.12f),
                            MaterialTheme.colorScheme.surface
                        )
                    )
                )
                .padding(18.dp)
        ) {
            AnimatedContent(
                targetState = activeMode,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "activePersonalityHero"
            ) { mode ->
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            StatusBadgePill(
                                label = "ACTIVE MODE",
                                accentColor = animatedAccent
                            )
                            if (isLocked) {
                                StatusBadgePill(
                                    label = "LOCKED ACROSS MODELS",
                                    accentColor = myra.success
                                )
                            }
                        }
                        Surface(
                            shape = CircleShape,
                            color = animatedAccent.copy(alpha = 0.16f),
                            modifier = Modifier.size(38.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = iconForPersonality(mode),
                                    contentDescription = mode.displayName,
                                    tint = animatedAccent,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }

                    Text(
                        text = mode.displayName,
                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = mode.behaviorDescription,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TelemetryChip(
                            icon = Icons.Rounded.RecordVoiceOver,
                            label = "Style: ${mode.communicationStyle}",
                            accent = animatedAccent
                        )
                        TelemetryChip(
                            icon = Icons.Rounded.GraphicEq,
                            label = "Voice: ${mode.voiceStyle}",
                            accent = myra.accentSecondary
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = null,
                            tint = myra.success,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "Persistent Lock active · Stays unchanged across OpenRouter, Gemini, new chats & restarts",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PersonalityModeCard(
    mode: PersonalityMode,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val myra = MaterialTheme.myraColors
    val accent = accentForPersonality(mode)
    val scale by animateFloatAsState(
        targetValue = if (selected) 1.015f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "modeCardScale"
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) accent else MaterialTheme.colorScheme.outlineVariant,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "modeCardBorder"
    )

    MyraGlassCard(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .testTag("behavior_mode_${mode.name.lowercase()}"),
        highlighted = selected,
        onClick = onClick
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = accent.copy(alpha = if (selected) 0.22f else 0.12f),
                        border = BorderStroke(1.dp, borderColor.copy(alpha = if (selected) 0.7f else 0.25f)),
                        modifier = Modifier.size(44.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = iconForPersonality(mode),
                                contentDescription = null,
                                tint = accent,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = mode.displayName,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (selected) {
                                StatusBadgePill(
                                    label = "ACTIVE",
                                    accentColor = accent
                                )
                            }
                        }
                        Text(
                            text = mode.modeDescription,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (selected) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = "${mode.displayName} active",
                        tint = accent,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            // Explicit behavior explanation after activation
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (myra.isDark) 0.35f else 0.48f),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
            ) {
                Text(
                    text = mode.behaviorDescription,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                TelemetryChip(
                    icon = Icons.Rounded.Psychology,
                    label = mode.communicationStyle,
                    accent = accent
                )
                TelemetryChip(
                    icon = Icons.Rounded.GraphicEq,
                    label = mode.voiceStyle,
                    accent = myra.accentSecondary
                )
            }
        }
    }
}

@Composable
private fun TelemetryChip(
    icon: ImageVector,
    label: String,
    accent: Color
) {
    Surface(
        shape = RoundedCornerShape(50),
        color = accent.copy(alpha = 0.11f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.25f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(13.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun iconForPersonality(mode: PersonalityMode): ImageVector = when (mode) {
    PersonalityMode.DEFAULT -> Icons.Rounded.AutoAwesome
    PersonalityMode.CARING -> Icons.Rounded.VolunteerActivism
    PersonalityMode.FRIENDLY -> Icons.Rounded.SentimentSatisfiedAlt
    PersonalityMode.FUNNY -> Icons.Rounded.Mood
    PersonalityMode.DRAMATIC -> Icons.Rounded.TheaterComedy
    PersonalityMode.PROFESSIONAL -> Icons.Rounded.BusinessCenter
    PersonalityMode.AI_ASSISTANT -> Icons.Rounded.SmartToy
    PersonalityMode.TEACHER -> Icons.Rounded.School
    PersonalityMode.MOTIVATIONAL -> Icons.Rounded.RocketLaunch
    PersonalityMode.CALM -> Icons.Rounded.Spa
    PersonalityMode.SCI_FI -> Icons.Rounded.Memory
    PersonalityMode.AFFECTIONATE -> Icons.Rounded.Favorite
    PersonalityMode.GF -> Icons.Rounded.Favorite
}

@Composable
private fun accentForPersonality(mode: PersonalityMode): Color {
    val myra = MaterialTheme.myraColors
    return when (mode) {
        PersonalityMode.DEFAULT -> myra.accentPrimary
        PersonalityMode.CARING -> Color(0xFFEC4899)
        PersonalityMode.FRIENDLY -> myra.success
        PersonalityMode.FUNNY -> myra.warning
        PersonalityMode.DRAMATIC -> Color(0xFFA855F7)
        PersonalityMode.PROFESSIONAL -> Color(0xFF0284C7)
        PersonalityMode.AI_ASSISTANT -> myra.accentSecondary
        PersonalityMode.TEACHER -> Color(0xFF0D9488)
        PersonalityMode.MOTIVATIONAL -> Color(0xFFF97316)
        PersonalityMode.CALM -> Color(0xFF38BDF8)
        PersonalityMode.SCI_FI -> Color(0xFF6366F1)
        PersonalityMode.AFFECTIONATE -> Color(0xFFE11D48)
        PersonalityMode.GF -> Color(0xFFF43F5E)
    }
}
