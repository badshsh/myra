package com.example

import android.content.Intent
import com.example.device.RawScreenNode
import com.example.device.ScreenContextAnalyzer
import com.example.domain.model.ModelCatalog
import com.example.navigation.MyraIntentRouter
import com.example.navigation.MyraLaunchTab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ScreenVisionAndAssistantTest {

    @Test
    fun `model catalog display labels rebrand gemini identifiers to MYRA cleanly`() {
        assertEquals("MYRA 3.1 Flash-Lite", ModelCatalog.displayLabelForModel("gemini-3.1-flash-lite"))
        assertEquals("MYRA 3.1 Live Voice", ModelCatalog.displayLabelForModel("gemini-3.1-flash-live-preview"))
        val customMapped = ModelCatalog.displayLabelForModel("gemini-custom-preview")
        assertTrue(customMapped.startsWith("MYRA"))
        assertFalse(customMapped.contains("gemini", ignoreCase = true))
    }

    @Test
    fun `screen context extractor collects visible text and redacts sensitive fields`() {
        val snapshot = ScreenContextAnalyzer.extractFromRawNodes(
            nodes = listOf(
                RawScreenNode(text = "Sign in to Portal", className = "android.widget.TextView"),
                RawScreenNode(text = "user@example.com", hint = "Email", isEditable = true),
                RawScreenNode(text = "SuperSecret123!", viewId = "login_password_input", isEditable = true, isPassword = true),
                RawScreenNode(text = "482910", viewId = "otp_code_input", isEditable = true),
                RawScreenNode(text = "Continue", className = "android.widget.Button", isClickable = true)
            ),
            packageName = "com.example.browser",
            appLabel = "Browser",
            windowTitle = "Account Sign In",
            isExternalApp = true
        )

        val formatted = ScreenContextAnalyzer.formatForAiPrompt(snapshot)
        assertTrue(formatted.contains("Sign in to Portal"))
        assertTrue(formatted.contains("[Button] Continue"))
        assertFalse(formatted.contains("SuperSecret123!"))
        assertFalse(formatted.contains("482910"))
        assertEquals(2, snapshot.redactedSensitiveCount)
        assertTrue(formatted.contains("2 password/sensitive field(s) redacted"))
    }

    @Test
    fun `assist and voice command intents route straight to Voice tab with auto-start`() {
        val assistIntent = Intent(Intent.ACTION_ASSIST)
        assertEquals(MyraLaunchTab.VOICE, MyraIntentRouter.resolveLaunchTab(assistIntent))
        assertTrue(MyraIntentRouter.isAutoStartVoice(assistIntent))

        val voiceCmdIntent = Intent("android.intent.action.VOICE_COMMAND")
        assertEquals(MyraLaunchTab.VOICE, MyraIntentRouter.resolveLaunchTab(voiceCmdIntent))
        assertTrue(MyraIntentRouter.isAutoStartVoice(voiceCmdIntent))
    }
}
