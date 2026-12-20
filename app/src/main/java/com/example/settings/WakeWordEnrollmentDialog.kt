package com.example.settings

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.domain.model.OrbState
import com.example.presentation.components.MyraFloatingActionPill
import com.example.presentation.components.MyraFloatingButton
import com.example.presentation.components.MyraFloatingOutlinedButton
import com.example.presentation.components.MyraGlassCard
import com.example.presentation.components.MyraPrimaryButton
import com.example.presentation.components.StatusBadgePill
import com.example.ui.theme.myraColors
import com.example.voice.MyraVoiceOrb
import com.example.voice.audio.VoiceForegroundBridge
import com.example.voice.wakeword.EnrolledSpeakerProfile
import com.example.voice.wakeword.VoicePrintSample
import com.example.voice.wakeword.WakePhraseType
import com.example.voice.wakeword.WakeVerificationResult
import com.example.voice.wakeword.WakeWordEnrollmentRecorder
import com.example.voice.wakeword.WakeWordSpeakerVerifier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun WakeWordEnrollmentDialog(
    existingProfile: EnrolledSpeakerProfile?,
    onDismiss: () -> Unit,
    onSaveProfile: (profile: EnrolledSpeakerProfile, enableWakeWord: Boolean) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val myra = MaterialTheme.myraColors

    DisposableEffect(Unit) {
        VoiceForegroundBridge.setEnrollmentActive(true)
        onDispose {
            VoiceForegroundBridge.setEnrollmentActive(false)
        }
    }

    val myraSamples = remember { mutableStateListOf<VoicePrintSample>() }
    val heyMyraSamples = remember { mutableStateListOf<VoicePrintSample>() }

    var isRecording by remember { mutableStateOf(false) }
    var micLevel by remember { mutableFloatStateOf(0f) }
    var feedbackText by remember {
        mutableStateOf(
            if (existingProfile?.isComplete == true) {
                "Re-enrolling will replace your current 10-sample voiceprint."
            } else {
                "Record 5 samples of \"Myra\" followed by 5 samples of \"Hey Myra\" so MYRA verifies your voice before activating."
            }
        )
    }
    var feedbackError by remember { mutableStateOf(false) }
    var verificationTestResult by remember { mutableStateOf<WakeVerificationResult?>(null) }

    var hasMicPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
        )
    }

    val micLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasMicPermission = granted
        if (!granted) {
            feedbackError = true
            feedbackText = "Microphone permission is required to record voice samples."
        }
    }

    val myraTarget = WakePhraseType.MYRA.requiredSamples
    val heyTarget = WakePhraseType.HEY_MYRA.requiredSamples
    val totalTarget = myraTarget + heyTarget
    val totalCollected = myraSamples.size + heyMyraSamples.size
    val allCollected = myraSamples.size >= myraTarget && heyMyraSamples.size >= heyTarget

    val activePhrase = if (myraSamples.size < myraTarget) WakePhraseType.MYRA else WakePhraseType.HEY_MYRA
    val activeCountInPhase = if (activePhrase == WakePhraseType.MYRA) myraSamples.size else heyMyraSamples.size

    val assembledProfile = remember(myraSamples.size, heyMyraSamples.size) {
        if (allCollected) {
            WakeWordSpeakerVerifier.buildEnrolledProfile(
                myraSamples = myraSamples.toList(),
                heyMyraSamples = heyMyraSamples.toList()
            )
        } else {
            null
        }
    }

    fun startSampleCapture() {
        if (isRecording) return
        if (!hasMicPermission) {
            micLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        isRecording = true
        feedbackError = false
        feedbackText = if (allCollected) {
            "Say \"Myra\" or \"Hey Myra\" to verify your speaker profile..."
        } else {
            "Listening... say \"${activePhrase.displayPhrase}\" clearly"
        }

        scope.launch {
            try {
                VoiceForegroundBridge.awaitWakeMicReleased(500L)
                val rawPcm = WakeWordEnrollmentRecorder.recordUtterance(
                    maxDurationMs = if (activePhrase == WakePhraseType.HEY_MYRA) 2400 else 2000,
                    onLevel = { micLevel = it }
                )

                if (allCollected && assembledProfile != null) {
                    val result = WakeWordSpeakerVerifier.verifyCandidate(
                        rawSamples = rawPcm,
                        profile = assembledProfile,
                        strictSpeakerVerification = true
                    )
                    verificationTestResult = result
                    feedbackError = !result.verified
                    feedbackText = result.reason
                } else {
                    val quality = WakeWordSpeakerVerifier.assessCaptureQuality(rawPcm, activePhrase)
                    if (!quality.isAcceptable) {
                        feedbackError = true
                        feedbackText = quality.feedbackMessage
                    } else {
                        val extracted = WakeWordSpeakerVerifier.extractSample(rawPcm, activePhrase)
                        if (extracted == null) {
                            feedbackError = true
                            feedbackText = "Could not extract clear speech features. Speak slightly closer to the microphone."
                        } else {
                            if (activePhrase == WakePhraseType.MYRA) {
                                myraSamples.add(extracted)
                                val count = myraSamples.size
                                feedbackError = false
                                feedbackText = if (count < myraTarget) {
                                    "Recorded \"Myra\" sample $count/$myraTarget ✓"
                                } else {
                                    "All 5 \"Myra\" samples done! Next: say \"Hey Myra\" (1/5)."
                                }
                            } else {
                                heyMyraSamples.add(extracted)
                                val count = heyMyraSamples.size
                                feedbackError = false
                                feedbackText = if (count < heyTarget) {
                                    "Recorded \"Hey Myra\" sample $count/$heyTarget ✓"
                                } else {
                                    "All 10 samples captured & speaker voiceprint calibrated!"
                                }
                            }
                        }
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                feedbackError = true
                feedbackText = e.message ?: "Unable to access microphone right now."
            } finally {
                isRecording = false
                micLevel = 0f
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!isRecording) onDismiss() },
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Rounded.VerifiedUser, contentDescription = null, tint = myra.accentPrimary)
                Text("Wake Word & Voice Verification")
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                LinearProgressIndicator(
                    progress = { totalCollected.toFloat() / totalTarget },
                    modifier = Modifier.fillMaxWidth(),
                    color = if (allCollected) myra.success else myra.accentPrimary
                )
                Text(
                    text = "$totalCollected / $totalTarget voice samples recorded",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                // Phase 1 & Phase 2 Progress Cards
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PhaseProgressCard(
                        title = "5 × \"Myra\"",
                        count = myraSamples.size,
                        target = myraTarget,
                        active = !allCollected && activePhrase == WakePhraseType.MYRA,
                        modifier = Modifier.weight(1f)
                    )
                    PhaseProgressCard(
                        title = "5 × \"Hey Myra\"",
                        count = heyMyraSamples.size,
                        target = heyTarget,
                        active = !allCollected && activePhrase == WakePhraseType.HEY_MYRA,
                        modifier = Modifier.weight(1f)
                    )
                }

                // Live Reactive MYRA Orb
                Box(contentAlignment = Alignment.Center) {
                    MyraVoiceOrb(
                        orbState = when {
                            isRecording -> OrbState.LISTENING
                            allCollected -> OrbState.SPEAKING
                            else -> OrbState.IDLE
                        },
                        audioLevel = micLevel,
                        onClick = { startSampleCapture() },
                        size = 132.dp
                    )
                }

                if (!allCollected) {
                    StatusBadgePill(
                        label = "STEP ${totalCollected + 1}/10 · SAY \"${activePhrase.displayPhrase.uppercase()}\" (${activeCountInPhase + 1}/5)",
                        accentColor = myra.accentPrimary
                    )
                    Text(
                        text = activePhrase.promptHint,
                        style = MaterialTheme.typography.bodySmall,
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else if (assembledProfile != null) {
                    StatusBadgePill(
                        label = "VOICEPRINT READY · ${(assembledProfile.calibratedThreshold * 100).toInt()}% THRESHOLD",
                        accentColor = myra.success
                    )
                }

                MyraGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    highlighted = feedbackError || allCollected
                ) {
                    Text(
                        text = feedbackText,
                        style = MaterialTheme.typography.bodySmall,
                        color = when {
                            feedbackError -> myra.danger
                            allCollected -> myra.success
                            else -> MaterialTheme.colorScheme.onSurface
                        }
                    )
                    verificationTestResult?.let { testRes ->
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Speaker match: ${(testRes.speakerSimilarity * 100).toInt()}% · Phrase: ${testRes.matchedPhrase?.displayPhrase ?: "Unmatched"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (testRes.verified) myra.success else myra.warning
                        )
                    }
                }

                if (!allCollected) {
                    MyraPrimaryButton(
                        text = if (isRecording) {
                            "Listening..."
                        } else {
                            "Tap & Say \"${activePhrase.displayPhrase}\" (${activeCountInPhase + 1}/5)"
                        },
                        icon = Icons.Rounded.Mic,
                        onClick = { startSampleCapture() },
                        enabled = !isRecording,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("wake_record_sample_button")
                    )
                } else {
                    MyraFloatingOutlinedButton(
                        text = if (isRecording) "Verifying..." else "Test Speaker Verification",
                        icon = Icons.Rounded.RecordVoiceOver,
                        onClick = { startSampleCapture() },
                        enabled = !isRecording,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("wake_test_speaker_button")
                    )
                }

                if (totalCollected > 0 && !isRecording) {
                    MyraFloatingActionPill(
                        label = "Restart All 10 Samples",
                        icon = Icons.Rounded.Refresh,
                        onClick = {
                            myraSamples.clear()
                            heyMyraSamples.clear()
                            verificationTestResult = null
                            feedbackError = false
                            feedbackText = "Cleared samples. Record 5 × \"Myra\" and 5 × \"Hey Myra\"."
                        }
                    )
                }
            }
        },
        confirmButton = {
            if (assembledProfile != null) {
                MyraFloatingButton(
                    text = "Save & Activate",
                    icon = Icons.Rounded.CheckCircle,
                    onClick = { onSaveProfile(assembledProfile, true) },
                    enabled = !isRecording,
                    containerColor = myra.accentPrimary,
                    modifier = Modifier.testTag("wake_save_enable_button")
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isRecording
            ) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun PhaseProgressCard(
    title: String,
    count: Int,
    target: Int,
    active: Boolean,
    modifier: Modifier = Modifier
) {
    val myra = MaterialTheme.myraColors
    val complete = count >= target
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = when {
            complete -> myra.success.copy(alpha = 0.12f)
            active -> myra.accentPrimary.copy(alpha = 0.10f)
            else -> MaterialTheme.colorScheme.surfaceContainerLow
        },
        border = BorderStroke(
            1.dp,
            when {
                complete -> myra.success.copy(alpha = 0.5f)
                active -> myra.accentPrimary.copy(alpha = 0.5f)
                else -> MaterialTheme.colorScheme.outlineVariant
            }
        ),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
            )
            Text(
                text = "$count / $target samples",
                style = MaterialTheme.typography.labelSmall,
                color = if (complete) myra.success else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                repeat(target) { idx ->
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = if (idx < count) myra.success else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
                        modifier = Modifier
                            .height(6.dp)
                            .width(14.dp)
                    ) {}
                }
            }
        }
    }
}
