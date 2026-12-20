package com.example

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.example.navigation.MyraIntentRouter
import com.example.navigation.MyraLaunchTab
import com.example.widget.MyraAgentWidgetProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PersonalAgentSystemIntegrationTest {

    @Test
    fun `intent router resolves explicit tabs, assistant actions, and briefing hint`() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        val voiceIntent = MyraIntentRouter.buildLaunchIntent(context, MyraLaunchTab.VOICE)
        assertEquals(MyraLaunchTab.VOICE, MyraIntentRouter.resolveLaunchTab(voiceIntent))
        assertFalse(MyraIntentRouter.isBriefingHint(voiceIntent))

        val chatIntent = MyraIntentRouter.buildLaunchIntent(context, MyraLaunchTab.CHAT)
        assertEquals(MyraLaunchTab.CHAT, MyraIntentRouter.resolveLaunchTab(chatIntent))

        val briefingIntent = MyraIntentRouter.buildLaunchIntent(
            context = context,
            tab = MyraLaunchTab.VOICE,
            briefingHint = true
        )
        assertEquals(MyraLaunchTab.VOICE, MyraIntentRouter.resolveLaunchTab(briefingIntent))
        assertTrue(MyraIntentRouter.isBriefingHint(briefingIntent))

        val assistIntent = Intent(Intent.ACTION_ASSIST)
        assertEquals(MyraLaunchTab.VOICE, MyraIntentRouter.resolveLaunchTab(assistIntent))

        val voiceCmdIntent = Intent("android.intent.action.VOICE_COMMAND")
        assertEquals(MyraLaunchTab.VOICE, MyraIntentRouter.resolveLaunchTab(voiceCmdIntent))

        assertNull(MyraIntentRouter.resolveLaunchTab(Intent(Intent.ACTION_MAIN)))
        assertNull(MyraIntentRouter.resolveLaunchTab(null))
    }

    @Test
    fun `widget digest and agenda preview format singular and plural counts cleanly`() {
        assertEquals(
            "1 Task · 1 Reminder · 1 Alarm",
            MyraAgentWidgetProvider.formatDigestLine(1, 1, 1)
        )
        assertEquals(
            "3 Tasks · 0 Reminders · 2 Alarms",
            MyraAgentWidgetProvider.formatDigestLine(3, 0, 2)
        )
        assertEquals(
            "Next reminder: Standup (9:30 AM)",
            MyraAgentWidgetProvider.formatAgendaPreview("Next reminder: Standup (9:30 AM)")
        )
        assertTrue(
            MyraAgentWidgetProvider.formatAgendaPreview(null)
                .contains("Speak", ignoreCase = true)
        )
    }
}
