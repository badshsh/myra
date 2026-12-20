package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.domain.model.AppSettings
import com.example.domain.model.ModelCatalog
import com.example.security.ApiKeyValidator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun `app name matches MYRA`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("MYRA", appName)
    }

    @Test
    fun `default text model uses supported gemini-4-hydrogen independently from live voice`() {
        val defaults = AppSettings()
        assertEquals(ModelCatalog.DEFAULT_TEXT_MODEL, defaults.activeTextModel)
        assertEquals("gemini-4-hydrogen", defaults.activeTextModel)
        assertEquals(ModelCatalog.DEFAULT_LIVE_MODEL, defaults.activeVoiceModel)
        assertTrue(defaults.activeTextModel != defaults.activeVoiceModel)
        assertEquals(4096, defaults.maxOutputTokens)
        assertEquals("gemini-4-hydrogen", ModelCatalog.normalizeTextModelId("gemini-3.1-flash-lite"))
        assertEquals("gemini-4-hydrogen", ModelCatalog.normalizeTextModelId("gemini-2.5-flash"))
        assertEquals("gemini-3.8-flash", ModelCatalog.normalizeTextModelId("gemini-3.8-flash"))
        assertTrue(ModelCatalog.textModels.map { it.id }.containsAll(
            listOf("gemini-4-hydrogen", "gemini-3.5-flash-lite", "gemini-3.8-flash", "gemini-4-argon")
        ))
    }

    @Test
    fun `api key validator checks format and masks secrets safely`() {
        assertFalse(ApiKeyValidator.validateFormat("short").isValid)
        assertFalse(ApiKeyValidator.validateFormat("bad prefix key without spaces 123456").isValid)
        val sampleValidShape = "AIzaSyTestFakeKeyFormatValidation998877"
        assertTrue(ApiKeyValidator.validateFormat(sampleValidShape).isValid)
        val masked = ApiKeyValidator.maskKey(sampleValidShape)
        assertTrue(masked.startsWith("AIzaSy"))
        assertTrue(masked.endsWith("8877"))
        assertTrue(masked.contains("••••"))
        assertFalse(masked.contains("FakeKeyFormat"))
    }

    @Test
    fun `default theme is light and wake word is dedicated settings section`() {
        val defaults = AppSettings()
        assertEquals(com.example.domain.model.ThemeMode.LIGHT, defaults.themeMode)
        assertTrue(com.example.settings.SettingsSection.entries.contains(com.example.settings.SettingsSection.WAKE_WORD))
    }

    @Test
    fun `text service configures thinking levels per model and ignores null openrouter deltas`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dsFile = java.io.File(context.filesDir, "text_svc_test_${System.nanoTime()}.preferences_pb")
        val dataStore = androidx.datastore.preferences.core.PreferenceDataStoreFactory.create(
            scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO),
            produceFile = { dsFile }
        )
        val repo = com.example.data.repository.SettingsRepository(dataStore, com.example.security.KeystoreCryptoManager())
        val service = com.example.gemini.GeminiTextService(repo, okhttp3.OkHttpClient())

        assertEquals(
            com.google.firebase.ai.type.ThinkingLevel.MINIMAL,
            service.preferredThinkingLevelForModel("gemini-3.5-flash-lite")
        )
        assertEquals(
            com.google.firebase.ai.type.ThinkingLevel.LOW,
            service.preferredThinkingLevelForModel("gemini-4-hydrogen")
        )
        assertEquals(
            com.google.firebase.ai.type.ThinkingLevel.LOW,
            service.preferredThinkingLevelForModel("gemini-3.8-flash")
        )
        assertEquals(
            com.google.firebase.ai.type.ThinkingLevel.LOW,
            service.preferredThinkingLevelForModel("gemini-4-argon")
        )
        assertEquals(null, service.preferredThinkingLevelForModel("openai/gpt-4o"))

        val nullContentChunk = """{"choices":[{"delta":{"role":"assistant","content":null}}]}"""
        assertEquals("", service.extractOpenRouterChunkText(nullContentChunk))

        val validChunk = """{"choices":[{"delta":{"content":"Hello"}}]}"""
        assertEquals("Hello", service.extractOpenRouterChunkText(validChunk))
    }
}
