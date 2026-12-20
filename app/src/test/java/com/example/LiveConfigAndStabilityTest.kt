package com.example

import android.content.Context
import android.content.Intent
import android.util.Base64
import androidx.test.core.app.ApplicationProvider
import com.example.background.BackgroundMonitorService
import com.example.core.toFriendlyMessage
import com.example.domain.model.AppSettings
import com.example.domain.model.ModelCatalog
import com.example.firebase.AppCheckProviderChoice
import com.example.firebase.configureAppCheck
import com.example.firebase.resolveAppCheckProviderChoice
import com.example.gemini.ByokGeminiLiveClient
import com.example.gemini.LiveConnectProfile
import com.example.gemini.MyraLiveEvent
import com.example.gemini.buildLiveConnectProfiles
import com.example.gemini.isNonRetryableLiveAuthError
import com.example.voice.audio.BackgroundVoiceService
import com.example.voice.audio.SpeechPlaybackHandle
import com.example.voice.personality.VoiceLanguageSettings
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LiveConfigAndStabilityTest {

    @Test
    fun `app check selects harness debug token when present or persisted, else recaptcha on physical phone`() {
        assertEquals(
            AppCheckProviderChoice.DEBUG_HARNESS_INTENT,
            resolveAppCheckProviderChoice(
                isDebugBuild = true,
                hasIntentDebugToken = true,
                hasPersistedHarnessToken = false,
                hasRecaptchaSiteKey = true
            )
        )
        assertEquals(
            AppCheckProviderChoice.DEBUG_HARNESS_PERSISTED,
            resolveAppCheckProviderChoice(
                isDebugBuild = true,
                hasIntentDebugToken = false,
                hasPersistedHarnessToken = true,
                hasRecaptchaSiteKey = true
            )
        )
        assertEquals(
            AppCheckProviderChoice.RECAPTCHA,
            resolveAppCheckProviderChoice(
                isDebugBuild = true,
                hasIntentDebugToken = false,
                hasPersistedHarnessToken = false,
                hasRecaptchaSiteKey = true
            )
        )
        assertEquals(
            AppCheckProviderChoice.RECAPTCHA,
            resolveAppCheckProviderChoice(
                isDebugBuild = false,
                hasIntentDebugToken = true,
                hasPersistedHarnessToken = true,
                hasRecaptchaSiteKey = true
            )
        )
    }

    @Test
    fun `configureAppCheck persists harness debug token synchronously`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val launchIntent = Intent().putExtra("FIREBASE_APPCHECK_DEBUG_TOKEN", "test-harness-uuid-1234")
        configureAppCheck(context, launchIntent)

        val persistenceKey = runCatching {
            com.google.firebase.FirebaseApp.getInstance().persistenceKey
        }.getOrDefault("default")
        val prefs = context.getSharedPreferences(
            "com.google.firebase.appcheck.debug.store.$persistenceKey",
            Context.MODE_PRIVATE
        )
        assertEquals("test-harness-uuid-1234", prefs.getString("com.google.firebase.appcheck.debug.DEBUG_SECRET", null))
        assertTrue(prefs.getBoolean("com.example.myra.HAS_HARNESS_DEBUG_TOKEN", false))
    }

    @Test
    fun `live connect profiles provide progressive fallback and never retry auth errors`() {
        val profiles = buildLiveConnectProfiles(ModelCatalog.DEFAULT_LIVE_MODEL)
        assertTrue(profiles.size >= 3)
        assertEquals(ModelCatalog.DEFAULT_LIVE_MODEL, profiles.first().modelName)
        assertTrue(profiles.first().includeRealtimeInputConfig)
        assertFalse(profiles[1].includeRealtimeInputConfig)
        assertEquals(ModelCatalog.FALLBACK_LIVE_MODEL, profiles.last().modelName)
        assertFalse(profiles.last().includeTools)

        val dedupedFallback = buildLiveConnectProfiles(ModelCatalog.FALLBACK_LIVE_MODEL)
        assertEquals(dedupedFallback.distinct().size, dedupedFallback.size)

        assertTrue(isNonRetryableLiveAuthError(IllegalStateException("Firebase App Check token is invalid.")))
        assertTrue(isNonRetryableLiveAuthError(IllegalStateException("HTTP 403 Forbidden")))
        assertFalse(isNonRetryableLiveAuthError(IllegalStateException("Channel was closed by the server.")))
    }

    @Test
    fun `byok live setup json omits unsupported languageCode and empty resumption handle`() {
        val settings = AppSettings(
            voiceName = "Sulafat",
            voiceLanguageSettings = VoiceLanguageSettings(defaultLanguage = "Bangla")
        )
        val profile = LiveConnectProfile(
            modelName = ModelCatalog.DEFAULT_LIVE_MODEL,
            includeRealtimeInputConfig = true,
            includeTranscription = true,
            includeTools = true
        )

        val setupRoot = JSONObject(
            ByokGeminiLiveClient.buildSetupJson(
                profile = profile,
                settings = settings,
                systemInstructionText = "Speak Bangla warmly.",
                resumeHandle = null
            )
        )
        val setup = setupRoot.getJSONObject("setup")
        assertEquals("models/${ModelCatalog.DEFAULT_LIVE_MODEL}", setup.getString("model"))
        assertFalse("Fresh session should not send empty sessionResumption", setup.has("sessionResumption"))

        val speechConfig = setup.getJSONObject("generationConfig").getJSONObject("speechConfig")
        assertFalse("Live SpeechConfig must omit languageCode", speechConfig.has("languageCode"))
        assertEquals(
            "Sulafat",
            speechConfig.getJSONObject("voiceConfig").getJSONObject("prebuiltVoiceConfig").getString("voiceName")
        )
        assertTrue(setup.getJSONArray("tools").getJSONObject(0).getJSONArray("functionDeclarations").length() > 10)

        val resumedRoot = JSONObject(
            ByokGeminiLiveClient.buildSetupJson(
                profile = profile,
                settings = settings,
                systemInstructionText = "Speak Bangla.",
                resumeHandle = "resume_abc"
            )
        )
        assertEquals("resume_abc", resumedRoot.getJSONObject("setup").getJSONObject("sessionResumption").getString("handle"))
    }

    @Test
    fun `byok live server parser decodes audio chunks transcriptions and tool calls`() {
        val pcmSample = byteArrayOf(0x01, 0x02, 0x03, 0x04)
        val b64 = Base64.encodeToString(pcmSample, Base64.NO_WRAP)
        val serverMsgJson = """
            {
              "serverContent": {
                "interrupted": false,
                "turnComplete": true,
                "inputTranscription": { "text": "hello myra" },
                "outputTranscription": { "text": "Hi Sabbir" },
                "modelTurn": {
                  "parts": [
                    {
                      "inlineData": {
                        "mimeType": "audio/pcm;rate=24000",
                        "data": "$b64"
                      }
                    }
                  ]
                }
              }
            }
        """.trimIndent()
        val parsed = ByokGeminiLiveClient.parseServerMessageJson(serverMsgJson) as? MyraLiveEvent.Content
        assertNotNull(parsed)
        assertEquals("hello myra", parsed!!.inputTranscription)
        assertEquals("Hi Sabbir", parsed.outputTranscription)
        assertTrue(parsed.turnComplete)
        assertEquals(1, parsed.audioPcmChunks.size)
        assertEquals(4, parsed.audioPcmChunks[0].size)

        val toolJson = """
            {
              "toolCall": {
                "functionCalls": [
                  { "id": "c1", "name": "control_flashlight", "args": { "enabled": true } }
                ]
              }
            }
        """.trimIndent()
        val toolParsed = ByokGeminiLiveClient.parseServerMessageJson(toolJson) as? MyraLiveEvent.ToolCall
        assertNotNull(toolParsed)
        assertEquals(1, toolParsed!!.functionCalls.size)
        assertEquals("control_flashlight", toolParsed.functionCalls[0].name)
        assertEquals("c1", toolParsed.functionCalls[0].id)
    }

    @Test
    fun `friendly messages guide user cleanly for app check and closed channel`() {
        val appCheckMsg = IllegalStateException("Firebase App Check token is invalid.").toFriendlyMessage()
        assertTrue(appCheckMsg.contains("App Check", ignoreCase = true))
        assertTrue(appCheckMsg.contains("Settings", ignoreCase = true))

        val closedMsg = IllegalStateException("Channel was closed by the server.").toFriendlyMessage()
        assertTrue(closedMsg.contains("Retry", ignoreCase = true))
    }

    @Test
    fun `speech playback handle handles null uninitialized track safely`() {
        val handle = SpeechPlaybackHandle(track = null, loudnessEnhancer = null, outputVolume = 1.0f)
        assertFalse(handle.isReady)
        assertEquals(0, handle.writePcm(byteArrayOf(0x01, 0x02, 0x03, 0x04)))
        handle.flush()
        handle.release()
    }

    @Test
    fun `background services enter foreground synchronously in onStartCommand`() {
        val voiceController = Robolectric.buildService(BackgroundVoiceService::class.java).create()
        val voiceService = voiceController.get()
        voiceService.onStartCommand(
            Intent(voiceService, BackgroundVoiceService::class.java)
                .setAction(BackgroundVoiceService.ACTION_BOOT_RESTORE),
            0,
            1
        )
        assertNotNull(
            "BackgroundVoiceService must call startForeground synchronously",
            Shadows.shadowOf(voiceService).lastForegroundNotification
        )

        val monitorController = Robolectric.buildService(BackgroundMonitorService::class.java).create()
        val monitorService = monitorController.get()
        monitorService.onStartCommand(
            Intent(monitorService, BackgroundMonitorService::class.java)
                .setAction(BackgroundMonitorService.ACTION_START_OR_SYNC),
            0,
            2
        )
        assertNotNull(
            "BackgroundMonitorService must call startForeground synchronously",
            Shadows.shadowOf(monitorService).lastForegroundNotification
        )

        // OS START_STICKY restart passes null intent and must still enter foreground immediately
        val stickyVoiceController = Robolectric.buildService(BackgroundVoiceService::class.java).create()
        val stickyVoiceService = stickyVoiceController.get()
        stickyVoiceService.onStartCommand(null, 0, 3)
        assertNotNull(
            "BackgroundVoiceService must call startForeground synchronously on START_STICKY null intent",
            Shadows.shadowOf(stickyVoiceService).lastForegroundNotification
        )
    }
}
