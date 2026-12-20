/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.presentation.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Calculate
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.DoNotDisturbOn
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.tools.SmartRoutineInfo
import com.example.tools.SmartUtilityEngine
import com.example.ui.theme.myraColors
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickToolsAndRoutinesSheet(
    onDismiss: () -> Unit,
    onRunTool: (toolName: String, args: Map<String, JsonElement>) -> Unit,
    onQuickPrompt: ((String) -> Unit)? = null,
    onCopyMessage: ((String) -> Unit)? = null,
    onOpenImageStudio: (() -> Unit)? = null,
    onOpenCodingAgent: (() -> Unit)? = null
) {
    val myra = MaterialTheme.myraColors
    val clipboard = LocalClipboardManager.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var calcQuery by remember { mutableStateOf("18% of 2450") }
    val calcResult = remember(calcQuery) { SmartUtilityEngine.calculateOrConvert(calcQuery) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        modifier = Modifier.testTag("quick_tools_routines_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    MyraSparkleOrbBadge(size = 34.dp)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.quick_tools_title),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = stringResource(R.string.quick_tools_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("quick_tools_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close quick tools"
                    )
                }
            }

            // Precision Calculator & Unit Converter Card
            MyraGlassCard(
                modifier = Modifier.fillMaxWidth(),
                highlighted = true
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Calculate,
                        contentDescription = null,
                        tint = myra.accentPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = stringResource(R.string.quick_tools_calc_title),
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                OutlinedTextField(
                    value = calcQuery,
                    onValueChange = { calcQuery = it },
                    singleLine = true,
                    placeholder = { Text(stringResource(R.string.quick_tools_calc_hint)) },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("quick_tools_calc_input")
                )

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(
                        "18% of 2450",
                        "100 F to C",
                        "5 km to mi",
                        "2 gb to mb",
                        "sqrt(144) * 3"
                    ).forEach { preset ->
                        MyraFloatingChip(
                            selected = calcQuery.trim().equals(preset, ignoreCase = true),
                            onClick = { calcQuery = preset },
                            label = preset
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (calcResult.success) {
                        myra.accentPrimary.copy(alpha = 0.10f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLow
                    },
                    border = BorderStroke(
                        1.dp,
                        if (calcResult.success) myra.accentPrimary.copy(alpha = 0.35f)
                        else MaterialTheme.colorScheme.outlineVariant
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                        Text(
                            text = if (calcResult.success) calcResult.message else calcResult.message,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontWeight = if (calcResult.success) FontWeight.Bold else FontWeight.Normal
                            ),
                            color = if (calcResult.success) myra.accentPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("quick_tools_calc_result_text")
                        )
                        if (calcResult.success) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                MyraFloatingActionPill(
                                    label = "Copy",
                                    icon = Icons.Rounded.ContentCopy,
                                    onClick = {
                                        clipboard.setText(AnnotatedString(calcResult.formattedResult))
                                        onCopyMessage?.invoke("Copied ${calcResult.formattedResult}")
                                    },
                                    modifier = Modifier.testTag("quick_tools_copy_calc_button")
                                )
                                if (onQuickPrompt != null) {
                                    MyraFloatingActionPill(
                                        label = "Explain",
                                        icon = Icons.Rounded.AutoAwesome,
                                        highlighted = true,
                                        onClick = {
                                            onDismiss()
                                            onQuickPrompt("Explain the calculation: ${calcResult.message}")
                                        },
                                        modifier = Modifier.testTag("quick_tools_ask_calc_button")
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Clipboard & Instant Actions
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.quick_tools_clipboard_title),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = myra.accentPrimary
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MyraFloatingActionPill(
                        label = "Read Clipboard",
                        icon = Icons.Rounded.ContentPaste,
                        onClick = {
                            onDismiss()
                            onRunTool("manage_clipboard", mapOf("action" to JsonPrimitive("read")))
                        },
                        modifier = Modifier.testTag("quick_tools_read_clipboard_button")
                    )
                    MyraFloatingActionPill(
                        label = "Clear Clipboard",
                        icon = Icons.Rounded.DeleteSweep,
                        accentColor = myra.warning,
                        onClick = {
                            onDismiss()
                            onRunTool("manage_clipboard", mapOf("action" to JsonPrimitive("clear")))
                        },
                        modifier = Modifier.testTag("quick_tools_clear_clipboard_button")
                    )
                    MyraFloatingActionPill(
                        label = "Torch On",
                        icon = Icons.Rounded.FlashlightOn,
                        accentColor = myra.accentSecondary,
                        onClick = {
                            onDismiss()
                            onRunTool("control_flashlight", mapOf("enabled" to JsonPrimitive(true)))
                        },
                        modifier = Modifier.testTag("quick_tools_torch_on_button")
                    )
                    if (onQuickPrompt != null) {
                        MyraFloatingActionPill(
                            label = "Top News",
                            icon = Icons.Rounded.Public,
                            highlighted = true,
                            onClick = {
                                onDismiss()
                                onQuickPrompt("Search the latest breaking global and Bangladesh news headlines with source links.")
                            },
                            modifier = Modifier.testTag("quick_tools_news_button")
                        )
                    }
                }
            }

            if (onOpenImageStudio != null || onOpenCodingAgent != null) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Creative Studios",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = myra.accentPrimary
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (onOpenImageStudio != null) {
                            MyraFloatingActionPill(
                                label = "Free AI Image Studio",
                                icon = Icons.Rounded.Image,
                                highlighted = true,
                                accentColor = myra.accentSecondary,
                                onClick = {
                                    onDismiss()
                                    onOpenImageStudio()
                                },
                                modifier = Modifier.testTag("quick_tools_image_studio_button")
                            )
                        }
                        if (onOpenCodingAgent != null) {
                            MyraFloatingActionPill(
                                label = "Android App Builder",
                                icon = Icons.Rounded.Code,
                                highlighted = true,
                                accentColor = myra.accentPrimary,
                                onClick = {
                                    onDismiss()
                                    onOpenCodingAgent()
                                },
                                modifier = Modifier.testTag("quick_tools_coding_agent_button")
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // 1-Tap Smart Routines
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.quick_tools_routines_title),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = myra.accentPrimary
                )
                SmartUtilityEngine.smartRoutines.forEach { routine ->
                    SmartRoutineTile(
                        routine = routine,
                        accent = routineAccent(routine.id),
                        icon = routineIcon(routine.id),
                        onClick = {
                            onDismiss()
                            onRunTool(
                                "run_smart_routine",
                                mapOf("routine_id" to JsonPrimitive(routine.id))
                            )
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun SmartRoutineTile(
    routine: SmartRoutineInfo,
    accent: Color,
    icon: ImageVector,
    onClick: () -> Unit
) {
    MyraGlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("routine_card_${routine.id.lowercase()}"),
        onClick = onClick
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .background(accent.copy(alpha = 0.14f), RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = routine.title,
                    tint = accent,
                    modifier = Modifier.size(21.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = routine.title,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Surface(
                        shape = CircleShape,
                        color = accent.copy(alpha = 0.13f),
                        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f))
                    ) {
                        Text(
                            text = routine.badge,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = accent,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = routine.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .background(accent.copy(alpha = 0.12f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = "Run ${routine.title}",
                    tint = accent,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun routineAccent(id: String): Color {
    val myra = MaterialTheme.myraColors
    return when (id) {
        "MORNING_BRIEFING" -> myra.accentPrimary
        "FOCUS_MODE" -> myra.success
        "SLEEP_NIGHT_MODE" -> myra.accentTertiary
        "BATTERY_SAVER_ROUTINE" -> myra.warning
        "DRIVING_PREP" -> myra.accentSecondary
        else -> myra.accentPrimary
    }
}

private fun routineIcon(id: String): ImageVector = when (id) {
    "MORNING_BRIEFING" -> Icons.Rounded.WbSunny
    "FOCUS_MODE" -> Icons.Rounded.DoNotDisturbOn
    "SLEEP_NIGHT_MODE" -> Icons.Rounded.Bedtime
    "BATTERY_SAVER_ROUTINE" -> Icons.Rounded.BatteryChargingFull
    "DRIVING_PREP" -> Icons.Rounded.DirectionsCar
    else -> Icons.Rounded.AutoAwesome
}
