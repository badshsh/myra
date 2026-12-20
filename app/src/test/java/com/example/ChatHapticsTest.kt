package com.example

import android.content.Context
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.test.core.app.ApplicationProvider
import com.example.chat.formatChatTranscript
import com.example.chat.formatMessageTime
import com.example.core.ChatHapticCue
import com.example.core.performChatHaptic
import com.example.data.repository.SettingsRepository
import com.example.data.repository.myraDataStore
import com.example.domain.model.ChatMessage
import com.example.domain.model.MessageRole
import com.example.security.KeystoreCryptoManager
import com.google.firebase.Timestamp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import java.util.Date
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ChatHapticsTest {

    private class RecordingView(
        context: Context,
        private val returnHandled: Boolean
    ) : View(context) {
        val recordedConstants = mutableListOf<Pair<Int, Int>>()

        override fun performHapticFeedback(feedbackConstant: Int, flags: Int): Boolean {
            recordedConstants += feedbackConstant to flags
            return returnHandled
        }
    }

    private class RecordingComposeHaptic : HapticFeedback {
        val types = mutableListOf<HapticFeedbackType>()
        override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
            types += hapticFeedbackType
        }
    }

    @Test
    fun `performChatHaptic triggers distinct haptic constants when enabled and no-ops when disabled`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val view = RecordingView(context, returnHandled = true)
        val composeHaptic = RecordingComposeHaptic()

        performChatHaptic(view, composeHaptic, ChatHapticCue.MESSAGE_SENT, enabled = true)
        performChatHaptic(view, composeHaptic, ChatHapticCue.RESPONSE_STARTED, enabled = true)
        performChatHaptic(view, composeHaptic, ChatHapticCue.RESPONSE_RECEIVED, enabled = true)
        performChatHaptic(view, composeHaptic, ChatHapticCue.ERROR, enabled = true)
        performChatHaptic(view, composeHaptic, ChatHapticCue.LIGHT_TAP, enabled = true)

        assertEquals(
            listOf(
                HapticFeedbackConstants.KEYBOARD_TAP,
                HapticFeedbackConstants.CLOCK_TICK,
                HapticFeedbackConstants.CONFIRM,
                HapticFeedbackConstants.REJECT,
                HapticFeedbackConstants.CONTEXT_CLICK
            ),
            view.recordedConstants.map { it.first }
        )
        assertTrue(view.recordedConstants.all { it.second == HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING })
        assertTrue(composeHaptic.types.isEmpty())

        view.recordedConstants.clear()
        performChatHaptic(view, composeHaptic, ChatHapticCue.MESSAGE_SENT, enabled = false)
        assertTrue(view.recordedConstants.isEmpty())
        assertTrue(composeHaptic.types.isEmpty())
    }

    @Test
    fun `performChatHaptic falls back to Compose HapticFeedback if view declines`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val view = RecordingView(context, returnHandled = false)
        val composeHaptic = RecordingComposeHaptic()

        performChatHaptic(view, composeHaptic, ChatHapticCue.MESSAGE_SENT, enabled = true)
        performChatHaptic(view, composeHaptic, ChatHapticCue.ERROR, enabled = true)

        assertEquals(
            listOf(HapticFeedbackType.TextHandleMove, HapticFeedbackType.LongPress),
            composeHaptic.types
        )
    }

    @Test
    fun `settings repository persists chat haptic feedback toggle`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = SettingsRepository(context.myraDataStore, KeystoreCryptoManager())

        assertTrue(repo.settingsFlow.first().hapticFeedback)
        repo.updateChatBehavior(
            streamingEnabled = true,
            markdownEnabled = true,
            hapticFeedback = false,
            saveVoiceTranscripts = true
        )
        assertFalse(repo.settingsFlow.first().hapticFeedback)
        repo.updateChatBehavior(
            streamingEnabled = true,
            markdownEnabled = true,
            hapticFeedback = true,
            saveVoiceTranscripts = true
        )
        assertTrue(repo.settingsFlow.first().hapticFeedback)
    }

    @Test
    fun `formatChatTranscript and formatMessageTime format conversation cleanly`() {
        val sampleDate = Date(1700000000000L)
        val userMsg = ChatMessage(
            id = "m1",
            role = MessageRole.USER.wireValue,
            content = "Plan my morning",
            timestamp = Timestamp(sampleDate)
        )
        val modelMsg = ChatMessage(
            id = "m2",
            role = MessageRole.MODEL.wireValue,
            content = "1. Review tasks\n2. Drink water",
            timestamp = null
        )

        val formattedTime = formatMessageTime(userMsg)
        assertTrue(formattedTime.matches(Regex("\\d{2}:\\d{2}")))
        assertEquals("", formatMessageTime(modelMsg))

        val transcript = formatChatTranscript("Morning Sprint", listOf(userMsg, modelMsg))
        assertTrue(transcript.startsWith("Morning Sprint\n\n"))
        assertTrue(transcript.contains("You: Plan my morning"))
        assertTrue(transcript.contains("MYRA: 1. Review tasks\n2. Drink water"))
    }
}
