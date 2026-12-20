/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.settings

import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PauseCircleOutline
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PlayCircleOutline
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.personality.PersonalityMode
import com.example.presentation.components.MyraFloatingChip
import com.example.presentation.components.MyraFloatingOutlinedButton
import com.example.presentation.components.MyraGlassCard
import com.example.presentation.components.MyraPrimaryButton
import com.example.presentation.components.StatusBadgePill
import com.example.ui.theme.myraColors
import com.example.voice.selection.VoiceCatalog
import com.example.voice.selection.VoiceOption
import com.example.voice.wakeword.BuiltInWakeWord
import com.example.voice.wakeword.SpeakerMatchStatus
import com.example.voice.wakeword.SpeakerPersonProfile
import com.example.voice.wakeword.VoiceProfileStatus
import java.io.File
import kotlin.math.abs
import kotlin.math.sin

@Composable
fun VoiceWaveCanvas(
    waveBars: List<Float>,
    isRecording: Boolean,
    accentPrimary: Color,
    accentSecondary: Color,
    modifier: Modifier = Modifier
) {
    val infiniteTransition = rememberInfiniteTransition(label = "voiceWaveIdle")
    val pulsePhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (Math.PI * 2.0).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(1400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "wavePhase"
    )

    Canvas(modifier = modifier) {
        val count = waveBars.size.coerceAtLeast(12)
        val gap = 6.dp.toPx()
        val totalGaps = gap * (count - 1)
        val barWidth = ((size.width - totalGaps) / count).coerceAtLeast(4f)
        val centerY = size.height / 2f
        val maxH = size.height * 0.90f

        for (i in 0 until count) {
            val rawLevel = waveBars.getOrElse(i) { 0.08f }.coerceIn(0.06f, 1f)
            val animatedFactor = if (isRecording) {
                (rawLevel * (0.72f + 0.28f * abs(sin(pulsePhase + i * 0.55f)))).coerceIn(0.10f, 1f)
            } else {
                0.10f + 0.06f * abs(sin(pulsePhase + i * 0.4f))
            }
            val barHeight = (maxH * animatedFactor).coerceAtLeast(6.dp.toPx())
            val x = i * (barWidth + gap)
            val y = centerY - barHeight / 2f

            drawRoundRect(
                brush = Brush.verticalGradient(
                    colors = listOf(accentPrimary, accentSecondary)
                ),
                topLeft = Offset(x, y),
                size = Size(barWidth, barHeight),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f),
                alpha = if (isRecording) 0.95f else 0.45f
            )
        }
    }
}

@Composable
fun PersonAvatarCircle(
    name: String,
    avatarFilePath: String?,
    accent: Color,
    size: Dp = 52.dp
) {
    val file = avatarFilePath?.let { File(it) }?.takeIf { it.exists() }
    Surface(
        shape = CircleShape,
        color = accent.copy(alpha = 0.14f),
        border = BorderStroke(1.5.dp, accent.copy(alpha = 0.50f)),
        modifier = Modifier.size(size)
    ) {
        if (file != null) {
            AsyncImage(
                model = file,
                contentDescription = "$name profile picture",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(size)
                    .clip(CircleShape)
            )
        } else {
            val initials = name.trim()
                .split(Regex("\\s+"))
                .filter { it.isNotBlank() }
                .take(2)
                .joinToString("") { it.first().uppercaseChar().toString() }
                .ifBlank { "?" }
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = initials,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = accent
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MultiPersonProfilesSection(
    persons: List<SpeakerPersonProfile>,
    hasSecurityPin: Boolean,
    onAddNewPerson: () -> Unit,
    onEditPerson: (SpeakerPersonProfile) -> Unit,
    onToggleStatus: (SpeakerPersonProfile) -> Unit,
    onDeletePerson: (String) -> Unit,
    onVerifyPin: (String) -> Boolean
) {
    val myra = MaterialTheme.myraColors
    var pendingDeletePerson by remember { mutableStateOf<SpeakerPersonProfile?>(null) }
    var deletePinInput by remember { mutableStateOf("") }
    var deletePinError by remember { mutableStateOf<String?>(null) }

    MyraGlassCard(modifier = Modifier.fillMaxWidth(), highlighted = persons.isEmpty()) {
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
                    shape = RoundedCornerShape(12.dp),
                    color = myra.accentPrimary.copy(alpha = 0.14f),
                    modifier = Modifier.size(38.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.RecordVoiceOver,
                            contentDescription = null,
                            tint = myra.accentPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Column {
                    Text(
                        text = "Voice Profiles (${persons.size})",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                    )
                    Text(
                        text = "Recognizes each person separately",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            TextButton(
                onClick = onAddNewPerson,
                modifier = Modifier.testTag("add_new_person_button")
            ) {
                Icon(Icons.Rounded.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Add", fontWeight = FontWeight.SemiBold)
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        if (persons.isEmpty()) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "No voice profiles yet. Tap \"Add\" to enroll your voice for hands-free wake activation.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(12.dp)
                )
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                persons.forEach { person ->
                    PersonVoiceProfileCard(
                        person = person,
                        onEdit = { onEditPerson(person) },
                        onToggleStatus = { onToggleStatus(person) },
                        onDelete = {
                            deletePinInput = ""
                            deletePinError = null
                            pendingDeletePerson = person
                        }
                    )
                }
            }
        }
    }

    pendingDeletePerson?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDeletePerson = null },
            title = { Text("Delete ${target.name}'s Voice Profile?") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Deleting this profile permanently removes all ${target.sampleCount} encrypted voiceprints, avatar photo, and personal preferences for ${target.name}.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (hasSecurityPin) {
                        OutlinedTextField(
                            value = deletePinInput,
                            onValueChange = {
                                if (it.length <= 8 && it.all { c -> c.isDigit() }) {
                                    deletePinInput = it
                                    deletePinError = null
                                }
                            },
                            label = { Text("Confirm Security PIN") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("delete_person_pin_input")
                        )
                    }
                    deletePinError?.let { err ->
                        Text(err, color = myra.danger, style = MaterialTheme.typography.labelSmall)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (hasSecurityPin && !onVerifyPin(deletePinInput)) {
                            deletePinError = "Incorrect Security PIN."
                        } else {
                            onDeletePerson(target.personId)
                            pendingDeletePerson = null
                        }
                    },
                    modifier = Modifier.testTag("confirm_delete_person_button")
                ) {
                    Text("Delete Permanently", color = myra.danger, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeletePerson = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
fun PersonVoiceProfileCard(
    person: SpeakerPersonProfile,
    onEdit: () -> Unit,
    onToggleStatus: () -> Unit,
    onDelete: () -> Unit
) {
    val myra = MaterialTheme.myraColors
    val isActive = person.status == VoiceProfileStatus.ACTIVE
    val statusColor = when (person.status) {
        VoiceProfileStatus.ACTIVE -> myra.success
        VoiceProfileStatus.PAUSED -> myra.warning
        VoiceProfileStatus.DRAFT, VoiceProfileStatus.NEEDS_REENROLLMENT -> myra.danger
    }
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            width = 1.dp,
            color = if (isActive) myra.accentPrimary.copy(alpha = 0.30f) else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("person_profile_card_${person.personId}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 2.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            PersonAvatarCircle(
                name = person.name,
                avatarFilePath = person.avatarFilePath,
                accent = statusColor,
                size = 42.dp
            )
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = person.name,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = statusColor.copy(alpha = 0.14f)
                    ) {
                        Text(
                            text = person.status.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = statusColor,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                Text(
                    text = "${person.preferences.preferredLanguage} · ${person.preferences.resolvedVoiceOption().displayName} · ${person.recognitionAccuracyPercent.coerceAtLeast(0)}%",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onEdit,
                    modifier = Modifier.testTag("edit_person_button_${person.personId}")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = "Edit ${person.name}",
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(
                    onClick = onToggleStatus,
                    modifier = Modifier.testTag("toggle_person_status_${person.personId}")
                ) {
                    Icon(
                        imageVector = if (isActive) {
                            Icons.Rounded.PauseCircleOutline
                        } else {
                            Icons.Rounded.PlayCircleOutline
                        },
                        contentDescription = if (isActive) "Pause ${person.name}" else "Activate ${person.name}",
                        tint = if (isActive) MaterialTheme.colorScheme.onSurfaceVariant else myra.success,
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.testTag("delete_person_button_${person.personId}")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Delete ${person.name}",
                        tint = myra.danger,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MultiPersonEnrollmentDialog(
    uiState: MultiPersonEnrollmentUiState,
    wakeWords: List<BuiltInWakeWord>,
    onDismiss: () -> Unit,
    onNameChange: (String) -> Unit,
    onLanguageChange: (String) -> Unit,
    onVoiceChange: (VoiceOption) -> Unit,
    onSpeakingSpeedChange: (Float) -> Unit,
    onPersonalityChange: (PersonalityMode) -> Unit,
    onCustomGreetingChange: (String) -> Unit,
    onPickAvatarUri: (Uri) -> Unit,
    onClearAvatar: () -> Unit,
    onSelectPromptIndex: (Int) -> Unit,
    onRecordNextSample: (BuiltInWakeWord?) -> Unit,
    onRemoveSample: (Int) -> Unit,
    onSave: () -> Unit
) {
    val myra = MaterialTheme.myraColors
    val enabledWakeWords = wakeWords
    val activeWord = enabledWakeWords.getOrNull(uiState.selectedPromptIndex % enabledWakeWords.size.coerceAtLeast(1))

    val photoPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onPickAvatarUri(uri)
        }
    }

    val indicatorColor by animateColorAsState(
        targetValue = if (uiState.isRecording) myra.danger else myra.accentPrimary,
        label = "recIndicatorColor"
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (uiState.editingPersonId != null) "Edit Voice Profile" else "New Person Voice Enrollment",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .testTag("multi_person_enrollment_dialog"),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Avatar Picture & Name Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(contentAlignment = Alignment.BottomEnd) {
                        PersonAvatarCircle(
                            name = uiState.personName.ifBlank { "New" },
                            avatarFilePath = uiState.avatarFilePath,
                            accent = myra.accentPrimary,
                            size = 64.dp
                        )
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clickable {
                                    photoPickerLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                }
                                .testTag("pick_person_avatar_button")
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = myra.accentPrimary,
                                modifier = Modifier.size(26.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.CameraAlt,
                                        contentDescription = "Choose profile picture",
                                        tint = Color.White,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                        }
                    }

                    OutlinedTextField(
                        value = uiState.personName,
                        onValueChange = onNameChange,
                        label = { Text("Person Name (e.g. Sabbir)") },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("enrollment_person_name_input")
                    )
                }

                if (uiState.avatarFilePath != null) {
                    TextButton(onClick = onClearAvatar) {
                        Text("Remove Profile Picture", color = myra.danger)
                    }
                }

                // Futuristic Voice Recording & Live Wave Card
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = indicatorColor.copy(alpha = 0.08f),
                    border = BorderStroke(1.dp, indicatorColor.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Mic,
                                    contentDescription = null,
                                    tint = indicatorColor,
                                    modifier = Modifier
                                        .size(18.dp)
                                        .testTag("enrollment_recording_indicator")
                                )
                                Text(
                                    text = if (uiState.isRecording) "RECORDING NOW..." else "Voice Capture Ready",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = indicatorColor
                                )
                            }
                            StatusBadgePill(
                                label = "${uiState.recordedSamples.size}/${SpeakerPersonProfile.MIN_ENROLLMENT_SAMPLES}+ SAMPLES",
                                accentColor = if (uiState.recordedSamples.size >= SpeakerPersonProfile.MIN_ENROLLMENT_SAMPLES) myra.success else myra.warning
                            )
                        }

                        if (enabledWakeWords.isNotEmpty()) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                enabledWakeWords.take(4).forEachIndexed { idx, word ->
                                    MyraFloatingChip(
                                        label = "\"${word.phrase}\"",
                                        selected = idx == (uiState.selectedPromptIndex % enabledWakeWords.size),
                                        onClick = { onSelectPromptIndex(idx) }
                                    )
                                }
                            }
                        }

                        VoiceWaveCanvas(
                            waveBars = uiState.liveWaveBars,
                            isRecording = uiState.isRecording,
                            accentPrimary = indicatorColor,
                            accentSecondary = myra.accentSecondary,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("enrollment_wave_animation")
                        )

                        // Recognition Accuracy Indicator
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("enrollment_accuracy_indicator")
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Recognition Accuracy",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "${uiState.liveAccuracyPercent}%",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = if (uiState.liveAccuracyPercent >= 80) myra.success else myra.accentPrimary
                                )
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            LinearProgressIndicator(
                                progress = { (uiState.liveAccuracyPercent / 100f).coerceIn(0.05f, 1f) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(CircleShape),
                                color = if (uiState.liveAccuracyPercent >= 80) myra.success else myra.accentPrimary
                            )
                        }

                        MyraPrimaryButton(
                            text = if (uiState.isRecording) {
                                "Listening for \"${activeWord?.phrase ?: "Hey Myra"}\"..."
                            } else {
                                "Start Voice Enrollment (${activeWord?.phrase ?: "Hey Myra"})"
                            },
                            icon = Icons.Rounded.Mic,
                            enabled = !uiState.isRecording,
                            onClick = { onRecordNextSample(activeWord) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("enrollment_record_sample_button")
                        )
                    }
                }

                if (uiState.recordedSamples.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        uiState.recordedSamples.forEachIndexed { idx, sample ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = myra.success.copy(alpha = 0.10f),
                                border = BorderStroke(1.dp, myra.success.copy(alpha = 0.30f))
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(start = 10.dp, end = 2.dp)
                                ) {
                                    Text(
                                        text = "#${idx + 1} ${sample.wakePhraseText}",
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                    IconButton(
                                        onClick = { onRemoveSample(idx) }
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = "Remove sample",
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                uiState.statusMessage?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                uiState.errorMessage?.let { err ->
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = myra.danger
                    )
                }

                HorizontalDivider()
                Text(
                    text = "Personal Preferences for ${uiState.personName.ifBlank { "this speaker" }}",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                )

                Text("Preferred Language", style = MaterialTheme.typography.labelSmall)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf("Bangla", "English", "Hindi", "Mixed").forEach { lang ->
                        MyraFloatingChip(
                            label = lang,
                            selected = uiState.preferredLanguage.equals(lang, ignoreCase = true),
                            onClick = { onLanguageChange(lang) }
                        )
                    }
                }

                Text("Myra Reply Voice", style = MaterialTheme.typography.labelSmall)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf("Zephyr", "Kore", "Aoede", "Puck", "Fenrir")
                        .map { VoiceCatalog.resolveVoice(it) }
                        .forEach { voice ->
                            MyraFloatingChip(
                                label = "${voice.displayName} (${voice.apiVoiceName})",
                                selected = uiState.selectedVoiceOptionName.equals(voice.apiVoiceName, ignoreCase = true) ||
                                    uiState.selectedVoiceOptionName.equals(voice.id, ignoreCase = true),
                                onClick = { onVoiceChange(voice) }
                            )
                        }
                }

                Text(
                    text = "Speaking Speed (${"%.2f".format(uiState.speakingSpeed)}x)",
                    style = MaterialTheme.typography.labelSmall
                )
                Slider(
                    value = uiState.speakingSpeed,
                    onValueChange = onSpeakingSpeedChange,
                    valueRange = 0.8f..1.35f
                )

                Text("Personality Mode", style = MaterialTheme.typography.labelSmall)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(
                        PersonalityMode.FRIENDLY,
                        PersonalityMode.PROFESSIONAL,
                        PersonalityMode.CALM,
                        PersonalityMode.CARING,
                        PersonalityMode.FUNNY
                    ).forEach { mode ->
                        MyraFloatingChip(
                            label = mode.displayName,
                            selected = uiState.personalityModeName == mode.name,
                            onClick = { onPersonalityChange(mode) }
                        )
                    }
                }

                OutlinedTextField(
                    value = uiState.customGreeting,
                    onValueChange = onCustomGreetingChange,
                    label = { Text("Custom Greeting (optional, e.g. Hello {name}!)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = uiState.canSave,
                onClick = onSave,
                modifier = Modifier.testTag("enrollment_save_person_button")
            ) {
                Text("Save Profile", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
fun LiveTestFeedbackPanel(
    testState: MultiPersonLiveTestUiState,
    modifier: Modifier = Modifier
) {
    val myra = MaterialTheme.myraColors
    if (!testState.isRecordingTest && testState.lastResult == null && testState.testError == null) {
        return
    }
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (testState.isRecordingTest) {
            VoiceWaveCanvas(
                waveBars = testState.liveWaveBars,
                isRecording = true,
                accentPrimary = myra.accentSecondary,
                accentSecondary = myra.accentPrimary,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(34.dp)
            )
        }

        testState.testError?.let { err ->
            Text(err, color = myra.danger, style = MaterialTheme.typography.bodySmall)
        }

        testState.lastResult?.let { res ->
            val resultColor = when (res.matchStatus) {
                SpeakerMatchStatus.IDENTIFIED -> myra.success
                SpeakerMatchStatus.UNKNOWN_SPEAKER, SpeakerMatchStatus.AMBIGUOUS_SPEAKER -> myra.warning
                SpeakerMatchStatus.NO_WAKE_WORD -> myra.danger
            }
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = resultColor.copy(alpha = 0.09f),
                border = BorderStroke(1.dp, resultColor.copy(alpha = 0.35f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("live_speaker_test_result")
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = when {
                            res.identifiedPerson != null -> "Identified: ${res.identifiedPerson.name} (${(res.speakerConfidence * 100).toInt()}%)"
                            res.wakeWordMatched -> "Unknown speaker (${res.matchedWakeWord?.phrase ?: "Wake Word"})"
                            else -> "Wake word not matched"
                        },
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = resultColor
                    )
                    if (res.greetingMessage.isNotBlank()) {
                        Text(
                            text = res.greetingMessage,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Text(
                        text = res.reason,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
fun SecurityPinSetupDialog(
    onDismiss: () -> Unit,
    onSaveSecurityPin: (String) -> Result<Unit>
) {
    val myra = MaterialTheme.myraColors
    var newPinInput by remember { mutableStateOf("") }
    var pinDialogError by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Configure App Security PIN") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "4–8 digit PIN to authorize sensitive actions and voice profile deletion.",
                    style = MaterialTheme.typography.bodySmall
                )
                OutlinedTextField(
                    value = newPinInput,
                    onValueChange = { next ->
                        if (next.length <= 8 && next.all { it.isDigit() }) {
                            newPinInput = next
                            pinDialogError = null
                        }
                    },
                    label = { Text("4–8 Digit Security PIN") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("setup_security_pin_input")
                )
                pinDialogError?.let { err ->
                    Text(err, color = myra.danger, style = MaterialTheme.typography.labelSmall)
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSaveSecurityPin(newPinInput).fold(
                        onSuccess = { onDismiss() },
                        onFailure = { err -> pinDialogError = err.localizedMessage }
                    )
                },
                modifier = Modifier.testTag("save_security_pin_button")
            ) {
                Text("Save PIN", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

