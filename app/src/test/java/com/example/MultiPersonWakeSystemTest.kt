/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.personality.PersonalityMode
import com.example.security.KeystoreCryptoManager
import com.example.settings.MultiPersonEnrollmentDialog
import com.example.settings.MultiPersonEnrollmentUiState
import com.example.settings.MultiPersonProfilesSection
import com.example.ui.theme.MyraTheme
import com.example.voice.session.SmartVoiceSessionController
import com.example.voice.session.VoiceSessionPhase
import com.example.voice.wakeword.AudioFrontEndProcessor
import com.example.voice.wakeword.BuiltInWakeWord
import com.example.voice.wakeword.MultiPersonWakeRepository
import com.example.voice.wakeword.MultiPersonWakeStateSnapshot
import com.example.voice.wakeword.MultiSpeakerVoiceRecognizer
import com.example.voice.wakeword.OnDeviceSpeechHelper
import com.example.voice.wakeword.SpeakerMatchStatus
import com.example.voice.wakeword.SpeakerVoicePreferences
import com.example.voice.wakeword.StoredVoiceSampleDto
import com.example.voice.wakeword.WakePhraseType
import com.example.voice.wakeword.WakeWordProfileStore
import com.example.voice.wakeword.WakeWordSpeakerVerifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import kotlin.math.PI
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MultiPersonWakeSystemTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun createFreshRepo(): MultiPersonWakeRepository {
        val ctx = RuntimeEnvironment.getApplication()
        File(ctx.filesDir, "myra_multi_person_wake_profiles.dat").delete()
        val crypto = KeystoreCryptoManager()
        val legacyStore = WakeWordProfileStore(ctx, crypto)
        legacyStore.clearProfile()
        return MultiPersonWakeRepository(
            context = ctx,
            cryptoManager = crypto,
            legacyProfileStore = legacyStore
        )
    }

    private fun synthesizeVoicePhrase(
        f0Hz: Float,
        formant1Hz: Float,
        formant2Hz: Float,
        durationMs: Int,
        syllableCount: Int,
        amplitude: Float = 0.45f
    ): ShortArray {
        val sr = WakeWordSpeakerVerifier.SAMPLE_RATE
        val total = (sr * durationMs) / 1000
        val pad = (sr * 60) / 1000
        return ShortArray(total + pad * 2) { idx ->
            if (idx < pad || idx >= pad + total) {
                0
            } else {
                val n = idx - pad
                val t = n.toFloat() / sr
                val progress = n.toFloat() / total
                val syllEnv = kotlin.math.abs(sin(PI * syllableCount * progress)).toFloat().coerceAtLeast(0.18f)
                val sig = (
                    0.50f * sin(2f * PI.toFloat() * f0Hz * t) +
                        0.30f * sin(2f * PI.toFloat() * (f0Hz * 2f) * t) +
                        0.45f * sin(2f * PI.toFloat() * formant1Hz * t) +
                        0.28f * sin(2f * PI.toFloat() * formant2Hz * t)
                    ) * amplitude * syllEnv
                (sig.coerceIn(-0.98f, 0.98f) * 32767f).toInt().toShort()
            }
        }
    }

    private fun buildSamplesForSpeaker(
        f0Hz: Float,
        formant1Hz: Float,
        formant2Hz: Float,
        wakePhraseText: String = "Hey Myra",
        phraseType: WakePhraseType = WakePhraseType.HEY_MYRA,
        baseDurationMs: Int = 700,
        syllableCount: Int = 3
    ): List<StoredVoiceSampleDto> = (0 until 5).map { idx ->
        val pcm = synthesizeVoicePhrase(
            f0Hz = f0Hz + idx * 1.5f,
            formant1Hz = formant1Hz + idx * 6f,
            formant2Hz = formant2Hz + idx * 8f,
            durationMs = baseDurationMs + idx * 18,
            syllableCount = syllableCount
        )
        val extracted = WakeWordSpeakerVerifier.extractSample(pcm, phraseType)!!
        StoredVoiceSampleDto.fromSample(
            sample = extracted,
            wakePhraseText = wakePhraseText,
            qualityScore = 0.92f
        )
    }

    @Test
    fun `built-in Bangla and English wake words are fixed and custom wake word CRUD is removed`() {
        val repo = createFreshRepo()
        val builtInPhrases = repo.wakeWords.map { it.phrase }
        assertEquals(4, builtInPhrases.size)
        assertTrue(builtInPhrases.contains("Hey Myra"))
        assertTrue(builtInPhrases.contains("মায়রা"))
        assertTrue(builtInPhrases.contains("ও মায়রা"))
        assertTrue(builtInPhrases.contains("Myra"))
        assertEquals(MultiPersonWakeStateSnapshot.builtInWakeWords(), repo.wakeWords)
    }

    @Test
    fun `multi-person enrollment identifies Sabbir Rahim and Karim sharing Hey Myra with personalization`() {
        val repo = createFreshRepo()
        val recognizer = MultiSpeakerVoiceRecognizer(repo)

        val sabbir = repo.createPersonProfile(
            name = "Sabbir",
            samples = buildSamplesForSpeaker(132f, 490f, 1450f, "Hey Myra"),
            preferences = SpeakerVoicePreferences(
                preferredLanguage = "Bangla",
                voiceOptionName = "Zephyr",
                personalityModeName = PersonalityMode.FRIENDLY.name
            )
        ).getOrThrow()

        val rahim = repo.createPersonProfile(
            name = "Rahim",
            samples = buildSamplesForSpeaker(205f, 680f, 2050f, "Hey Myra"),
            preferences = SpeakerVoicePreferences(
                preferredLanguage = "English",
                voiceOptionName = "Puck",
                personalityModeName = PersonalityMode.PROFESSIONAL.name
            )
        ).getOrThrow()

        val karim = repo.createPersonProfile(
            name = "Karim",
            samples = buildSamplesForSpeaker(290f, 890f, 2780f, "Hey Myra"),
            preferences = SpeakerVoicePreferences(
                preferredLanguage = "Bangla",
                voiceOptionName = "Kore",
                personalityModeName = PersonalityMode.CALM.name
            )
        ).getOrThrow()

        // Test Sabbir speaking "Hey Myra"
        val resSabbir = recognizer.identifyWithPrefixFallback(
            synthesizeVoicePhrase(134f, 495f, 1460f, 725, 3)
        )
        assertTrue(resSabbir.wakeWordMatched)
        assertEquals(SpeakerMatchStatus.IDENTIFIED, resSabbir.matchStatus)
        assertEquals(sabbir.personId, resSabbir.identifiedPerson?.personId)
        assertEquals("Hello Sabbir! বলুন, কীভাবে সাহায্য করতে পারি?", resSabbir.greetingMessage)
        assertEquals("Zephyr", resSabbir.identifiedPerson?.preferences?.resolvedVoiceOption()?.apiVoiceName)

        // Test Rahim speaking "Hey Myra"
        val resRahim = recognizer.identifyWithPrefixFallback(
            synthesizeVoicePhrase(207f, 685f, 2060f, 730, 3)
        )
        assertTrue(resRahim.wakeWordMatched)
        assertEquals(SpeakerMatchStatus.IDENTIFIED, resRahim.matchStatus)
        assertEquals(rahim.personId, resRahim.identifiedPerson?.personId)
        assertEquals("Hello Rahim! How can I help you?", resRahim.greetingMessage)
        assertEquals("Puck", resRahim.identifiedPerson?.preferences?.resolvedVoiceOption()?.apiVoiceName)

        // Test Karim speaking "Hey Myra"
        val resKarim = recognizer.identifyWithPrefixFallback(
            synthesizeVoicePhrase(292f, 895f, 2790f, 735, 3)
        )
        assertTrue(resKarim.wakeWordMatched)
        assertEquals(SpeakerMatchStatus.IDENTIFIED, resKarim.matchStatus)
        assertEquals(karim.personId, resKarim.identifiedPerson?.personId)
        assertEquals("Hello Karim! বলুন, কীভাবে সাহায্য করতে পারি?", resKarim.greetingMessage)
        assertEquals("Kore", resKarim.identifiedPerson?.preferences?.resolvedVoiceOption()?.apiVoiceName)
    }

    @Test
    fun `unknown speaker receives Bangla greeting without auto-enrolling and PIN protects sensitive actions`() {
        val repo = createFreshRepo()
        val recognizer = MultiSpeakerVoiceRecognizer(repo)
        repo.createPersonProfile(
            name = "Sabbir",
            samples = buildSamplesForSpeaker(132f, 490f, 1450f, "Hey Myra")
        ).getOrThrow()

        val initialCount = repo.persons.size

        // Completely distinct unknown speaker says "Hey Myra"
        val unknownPcm = synthesizeVoicePhrase(360f, 1120f, 3400f, 740, 3)
        val resUnknown = recognizer.identifySpeaker(unknownPcm)
        assertTrue(resUnknown.wakeWordMatched)
        assertEquals(SpeakerMatchStatus.UNKNOWN_SPEAKER, resUnknown.matchStatus)
        assertNull(resUnknown.identifiedPerson)
        assertEquals("Hello! আমি মায়রা। আপনার নাম কী?", resUnknown.greetingMessage)
        assertTrue(resUnknown.voiceIdentifiesOnly)
        assertTrue(resUnknown.requiresBiometricOrPinForSensitive)

        // Never auto-enroll unknown speakers!
        assertEquals(initialCount, repo.persons.size)

        // SmartVoiceSessionController supports unknown guest greeting mode ONLY when enabled
        val controller = SmartVoiceSessionController.createForTest(
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        )
        assertTrue(controller.evaluateMultiSpeakerAndActivate(resUnknown, allowUnknownGuestGreeting = true))
        assertEquals(VoiceSessionPhase.ACTIVATING, controller.phase.value)
        controller.onSessionShutdownCompleted()
        assertFalse(controller.evaluateMultiSpeakerAndActivate(resUnknown, allowUnknownGuestGreeting = false))

        // Salted PIN hashing verification
        assertTrue(repo.setSecurityPin("4829").isSuccess)
        assertTrue(repo.hasSecurityPin())
        assertTrue(repo.verifySecurityPin("4829"))
        assertFalse(repo.verifySecurityPin("1111"))
    }

    @Test
    fun `deleting a person profile permanently removes voiceprints and avatar file`() {
        val ctx = RuntimeEnvironment.getApplication()
        val repo = createFreshRepo()
        val fakeAvatar = File(ctx.filesDir, "test_avatar_rahim.jpg").apply {
            writeText("avatar-bytes")
        }
        assertTrue(fakeAvatar.exists())

        val rahim = repo.createPersonProfile(
            name = "Rahim",
            samples = buildSamplesForSpeaker(205f, 680f, 2050f, "Hey Myra"),
            avatarFilePath = fakeAvatar.absolutePath
        ).getOrThrow()
        assertTrue(repo.persons.any { it.personId == rahim.personId })

        assertTrue(repo.deletePersonProfile(rahim.personId))
        assertFalse(repo.persons.any { it.personId == rahim.personId })
        assertFalse(fakeAvatar.exists())
    }

    @Test
    fun `AudioFrontEndProcessor VAD and Bangla transcript matcher work reliably`() {
        val quietHum = ShortArray(320) { idx -> ((sin(idx * 0.01) * 120.0)).toInt().toShort() }
        val vadHum = AudioFrontEndProcessor.evaluateVad(quietHum, noiseFloorRms = 0.015f)
        assertFalse(vadHum.isLikelySpeech)

        val speech = synthesizeVoicePhrase(150f, 540f, 1620f, 400, 2, amplitude = 0.45f)
        val denoised = AudioFrontEndProcessor.applyPreEmphasisAndDenoise(speech, 0.010f)
        assertEquals(speech.size, denoised.size)
        val vadSpeech = AudioFrontEndProcessor.evaluateVad(speech.copyOfRange(1600, 1920), noiseFloorRms = 0.010f)
        assertTrue(vadSpeech.isLikelySpeech)

        val builtIns = MultiPersonWakeStateSnapshot.builtInWakeWords()
        assertEquals(
            "ও মায়রা",
            OnDeviceSpeechHelper.matchesWakePhraseText("ও মায়রা আজকের আবহাওয়া বলো", builtIns)?.phrase
        )
        assertEquals(
            "Hey Myra",
            OnDeviceSpeechHelper.matchesWakePhraseText("Hey Myra open flashlight", builtIns)?.phrase
        )
        assertNull(
            OnDeviceSpeechHelper.matchesWakePhraseText("Turn on wifi now", builtIns)
        )
        assertNull(
            OnDeviceSpeechHelper.matchesWakePhraseText("That was an admirable conversation", builtIns)
        )
        assertNull(
            OnDeviceSpeechHelper.matchesWakePhraseText("Open camera mode please", builtIns)
        )
    }

    @Test
    fun `noise flat tones non-wake speech and chime echo cooldown never trigger spontaneous wake activation`() {
        val repo = createFreshRepo()
        assertFalse(repo.state.value.allowUnknownSpeakerPrompt)
        val recognizer = MultiSpeakerVoiceRecognizer(repo)

        val sabbir = repo.createPersonProfile(
            name = "Sabbir",
            samples = buildSamplesForSpeaker(132f, 490f, 1450f, "Hey Myra")
        ).getOrThrow()

        // 1. Broadband white noise / room hiss must never trigger wake word
        val rng = java.util.Random(42L)
        val whiteNoise = ShortArray(WakeWordSpeakerVerifier.SAMPLE_RATE) {
            ((rng.nextFloat() * 2f - 1f) * 0.30f * 32767f).toInt().toShort()
        }
        assertFalse(AudioFrontEndProcessor.evaluateVad(whiteNoise.copyOfRange(0, 640), noiseFloorRms = 0.014f).isLikelySpeech)
        val noiseRes = recognizer.identifyWithPrefixFallback(whiteNoise)
        assertFalse("Broadband noise must not match wake word", noiseRes.wakeWordMatched)
        assertEquals(SpeakerMatchStatus.NO_WAKE_WORD, noiseRes.matchStatus)

        // 2. Flat steady tone / appliance hum must not trigger wake word
        val flatHum = ShortArray(WakeWordSpeakerVerifier.SAMPLE_RATE) { idx ->
            (sin(2.0 * PI * 210.0 * idx / WakeWordSpeakerVerifier.SAMPLE_RATE) * 0.25 * 32767.0).toInt().toShort()
        }
        val humRes = recognizer.identifySpeaker(flatHum)
        assertFalse("Flat steady tone must not match wake word", humRes.wakeWordMatched)

        // 3. Random non-wake chatter (different cadence/syllables/formants) must not trigger wake word
        val randomChatter = synthesizeVoicePhrase(
            f0Hz = 240f,
            formant1Hz = 780f,
            formant2Hz = 2350f,
            durationMs = 950,
            syllableCount = 6
        )
        val chatterRes = recognizer.identifySpeaker(randomChatter)
        assertFalse("Random multi-syllable chatter must not trigger wake word", chatterRes.wakeWordMatched)

        // 4. Post-chime echo cooldown blocks immediate self-activation even for enrolled voice
        var nowMs = 10_000L
        val controller = SmartVoiceSessionController.createForTest(
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
            clockMs = { nowMs }
        )
        controller.activateEchoCooldown(1_100L)
        val sabbirRes = recognizer.identifyWithPrefixFallback(
            synthesizeVoicePhrase(134f, 495f, 1460f, 725, 3)
        )
        assertTrue(sabbirRes.wakeWordMatched)
        assertEquals(sabbir.personId, sabbirRes.identifiedPerson?.personId)
        assertFalse(controller.evaluateMultiSpeakerAndActivate(sabbirRes))

        // After echo cooldown expires, enrolled speaker activates cleanly
        nowMs += 1_200L
        assertTrue(controller.evaluateMultiSpeakerAndActivate(sabbirRes))
    }

    @Test
    fun `futuristic multi-person enrollment and wake management UI renders interactive controls`() {
        val repo = createFreshRepo()
        val sabbir = repo.createPersonProfile(
            name = "Sabbir",
            samples = buildSamplesForSpeaker(132f, 490f, 1450f, "Hey Myra")
        ).getOrThrow()
        var addClicked = false
        var deleteCalledFor: String? = null

        composeRule.setContent {
            MyraTheme {
                androidx.compose.foundation.layout.Column {
                    MultiPersonProfilesSection(
                        persons = listOf(sabbir),
                        hasSecurityPin = false,
                        onAddNewPerson = { addClicked = true },
                        onEditPerson = {},
                        onToggleStatus = {},
                        onDeletePerson = { deleteCalledFor = it },
                        onVerifyPin = { true }
                    )
                    MultiPersonEnrollmentDialog(
                        uiState = MultiPersonEnrollmentUiState(
                            isDialogOpen = true,
                            personName = "Rahim",
                            recordedSamples = sabbir.samples,
                            liveAccuracyPercent = 91
                        ),
                        wakeWords = listOf(
                            BuiltInWakeWord("w1", "Hey Myra", "en", 3),
                            BuiltInWakeWord("w2", "মায়রা", "bn", 2)
                        ),
                        onDismiss = {},
                        onNameChange = {},
                        onLanguageChange = {},
                        onVoiceChange = {},
                        onSpeakingSpeedChange = {},
                        onPersonalityChange = {},
                        onCustomGreetingChange = {},
                        onPickAvatarUri = {},
                        onClearAvatar = {},
                        onSelectPromptIndex = {},
                        onRecordNextSample = {},
                        onRemoveSample = {},
                        onSave = {}
                    )
                }
            }
        }

        composeRule.onNodeWithTag("add_new_person_button").assertIsDisplayed().performClick()
        assertTrue(addClicked)

        composeRule.onNodeWithTag("enrollment_wave_animation").assertIsDisplayed()
        composeRule.onNodeWithTag("enrollment_accuracy_indicator").assertIsDisplayed()
        composeRule.onNodeWithTag("enrollment_recording_indicator").assertIsDisplayed()
        composeRule.onNodeWithText("91%").assertIsDisplayed()

        composeRule.onNodeWithTag("delete_person_button_${sabbir.personId}").performClick()
        composeRule.onNodeWithTag("confirm_delete_person_button").performClick()
        assertEquals(sabbir.personId, deleteCalledFor)
        assertNotNull(repo.persons.firstOrNull())
    }

    @Test
    fun `legacy allowUnknownSpeakerPrompt snapshot migrates to false and impulsive claps or short noises are rejected`() {
        val ctx = RuntimeEnvironment.getApplication()
        val storeFile = File(ctx.filesDir, "myra_multi_person_wake_profiles.dat")
        storeFile.delete()

        val legacySnapshot = MultiPersonWakeStateSnapshot(
            allowUnknownSpeakerPrompt = true,
            autoEnrollUnknownSpeakers = true,
            policyVersion = 0
        )
        val rawJson = kotlinx.serialization.json.Json { encodeDefaults = true }.encodeToString(
            MultiPersonWakeStateSnapshot.serializer(),
            legacySnapshot
        )
        storeFile.writeText("raw:$rawJson", Charsets.UTF_8)

        val crypto = KeystoreCryptoManager()
        val legacyStore = WakeWordProfileStore(ctx, crypto).apply { clearProfile() }
        val migratedRepo = MultiPersonWakeRepository(ctx, crypto, legacyStore)
        assertFalse(
            "Old allowUnknownSpeakerPrompt=true must auto-reset on policy migration",
            migratedRepo.state.value.allowUnknownSpeakerPrompt
        )
        assertFalse(migratedRepo.state.value.autoEnrollUnknownSpeakers)
        assertEquals(
            MultiPersonWakeStateSnapshot.CURRENT_POLICY_VERSION,
            migratedRepo.state.value.policyVersion
        )

        migratedRepo.createPersonProfile(
            name = "Sabbir",
            samples = buildSamplesForSpeaker(132f, 490f, 1450f, "Hey Myra")
        ).getOrThrow()
        val recognizer = MultiSpeakerVoiceRecognizer(migratedRepo)

        // Impulsive clap/bang burst (high crest factor > 8, short duration) must fail both VAD and recognizer
        val clap = ShortArray(WakeWordSpeakerVerifier.SAMPLE_RATE / 2) { idx ->
            if (idx in 2000..2160) (sin(idx * 0.45) * 28000).toInt().toShort() else 0
        }
        assertFalse(AudioFrontEndProcessor.evaluateVad(clap.copyOfRange(1920, 2560), noiseFloorRms = 0.012f).isLikelySpeech)
        assertFalse(recognizer.identifyWithPrefixFallback(clap).wakeWordMatched)

        // Short 150ms single-syllable pop from same speaker pitch must fail duration/phonetics gate
        val briefPop = synthesizeVoicePhrase(134f, 495f, 1460f, 150, 1)
        assertFalse(recognizer.identifyWithPrefixFallback(briefPop).wakeWordMatched)

        // Enrolled speaker saying unrelated 4-syllable sentence with different formants must NOT match wake word
        val nonWakeByOwner = synthesizeVoicePhrase(134f, 820f, 2320f, 920, 5)
        assertFalse(recognizer.identifyWithPrefixFallback(nonWakeByOwner).wakeWordMatched)

        // When allowUnknownSpeakerFallback = false, unknown speaker cadence cannot trigger wake word
        val unknownSpeakerAttempt = synthesizeVoicePhrase(360f, 1120f, 3400f, 740, 3)
        val blockedUnknown = recognizer.identifyWithPrefixFallback(
            unknownSpeakerAttempt,
            allowUnknownSpeakerFallback = false
        )
        assertFalse(
            "Unknown speaker must be rejected when allowUnknownSpeakerFallback is false",
            blockedUnknown.wakeWordMatched
        )
    }

    @Test
    fun `crisp 240ms Bangla Mayra wake phrase and normal volume VAD pass reliably`() {
        val repo = createFreshRepo()
        val recognizer = MultiSpeakerVoiceRecognizer(repo)
        val sabbir = repo.createPersonProfile(
            name = "Sabbir",
            samples = buildSamplesForSpeaker(
                f0Hz = 132f,
                formant1Hz = 490f,
                formant2Hz = 1450f,
                wakePhraseText = "মায়রা",
                phraseType = WakePhraseType.MYRA,
                baseDurationMs = 310,
                syllableCount = 2
            )
        ).getOrThrow()

        // Normal arm's-length RMS speech (~0.030-0.045) must pass VAD reliably
        val normalVolumeBanglaMayra = synthesizeVoicePhrase(
            f0Hz = 134f,
            formant1Hz = 495f,
            formant2Hz = 1460f,
            durationMs = 245,
            syllableCount = 2,
            amplitude = 0.08f
        )
        val vad = AudioFrontEndProcessor.evaluateVad(
            normalVolumeBanglaMayra.copyOfRange(1000, 1640),
            noiseFloorRms = 0.008f
        )
        assertTrue("Expected normal volume speech to pass VAD (rms=${vad.rms}, snr=${vad.snrRatio})", vad.isLikelySpeech)

        val result = recognizer.identifyWithPrefixFallback(
            synthesizeVoicePhrase(
                f0Hz = 134f,
                formant1Hz = 495f,
                formant2Hz = 1460f,
                durationMs = 245,
                syllableCount = 2,
                amplitude = 0.42f
            )
        )
        assertTrue("Expected crisp 245ms Bangla মায়রা to match: ${result.reason}", result.wakeWordMatched)
        assertEquals(sabbir.personId, result.identifiedPerson?.personId)
    }

    @Test
    fun `live feedback panel and PIN setup dialog render and interact cleanly`() {
        var savedPin: String? = null

        val wakeEntry = BuiltInWakeWord("w_hey", "Hey Myra", "en", 3)
        val sabbirProfile = com.example.voice.wakeword.SpeakerPersonProfile(
            personId = "p_sabbir",
            name = "Sabbir"
        )

        composeRule.setContent {
            MyraTheme {
                androidx.compose.foundation.layout.Column {
                    com.example.settings.LiveTestFeedbackPanel(
                        testState = com.example.settings.MultiPersonLiveTestUiState(
                            lastResult = com.example.voice.wakeword.MultiSpeakerIdentificationResult(
                                wakeWordMatched = true,
                                matchedWakeWord = wakeEntry,
                                wakeWordConfidence = 0.91f,
                                matchStatus = SpeakerMatchStatus.IDENTIFIED,
                                identifiedPerson = sabbirProfile,
                                speakerConfidence = 0.94f,
                                greetingMessage = "Hello Sabbir!",
                                reason = "Matched Sabbir"
                            )
                        )
                    )
                    com.example.settings.SecurityPinSetupDialog(
                        onDismiss = {},
                        onSaveSecurityPin = { pin ->
                            savedPin = pin
                            Result.success(Unit)
                        }
                    )
                }
            }
        }

        composeRule.onNodeWithTag("live_speaker_test_result").assertIsDisplayed()
        composeRule.onNodeWithText("Identified: Sabbir (94%)").assertIsDisplayed()
        composeRule.onNodeWithText("Hello Sabbir!").assertIsDisplayed()

        composeRule.onNodeWithTag("setup_security_pin_input").assertIsDisplayed()
        assertNull(savedPin)
    }
}

