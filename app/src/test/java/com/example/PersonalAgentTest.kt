package com.example

import android.app.Application
import android.content.Context
import android.content.Intent
import android.provider.CalendarContract
import androidx.test.core.app.ApplicationProvider
import com.example.device.DeviceCommandEngine
import com.example.tasks.AgentItemType
import com.example.tasks.AgentTaskRepository
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PersonalAgentTest {

    @Test
    fun `agent task repository adds, completes, lists, and deletes tasks and notes`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = AgentTaskRepository(context)

        val task = repo.addItem(
            type = AgentItemType.TASK,
            title = "Prepare architecture doc",
            details = "Focus on clean MVVM layers"
        )
        val note = repo.addItem(
            type = AgentItemType.NOTE,
            title = "Flight gate code",
            details = "Gate B14 at 08:20"
        )

        assertEquals(1, repo.getPendingTasks().size)
        assertEquals(task.id, repo.getPendingTasks().first().id)
        assertEquals(1, repo.getNotes().size)
        assertEquals(note.id, repo.getNotes().first().id)

        val completed = repo.completeTask("architecture")
        assertNotNull(completed)
        assertTrue(completed!!.completed)
        assertTrue(repo.getPendingTasks().isEmpty())

        val removedNote = repo.deleteItem("Flight", AgentItemType.NOTE)
        assertNotNull(removedNote)
        assertTrue(repo.getNotes().isEmpty())
        assertNull(repo.deleteItem("Flight", AgentItemType.NOTE))
    }

    @Test
    fun `device command engine launches zero-permission intents for dialer, sms, email, calendar, and maps`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val shadowApp = Shadows.shadowOf(app)
        val engine = DeviceCommandEngine(app)

        val dialRes = engine.communicate("dial_call", recipient = "+1 555-0142")
        assertTrue(dialRes.success)
        val dialIntent = shadowApp.nextStartedActivity
        assertNotNull(dialIntent)
        assertEquals(Intent.ACTION_DIAL, dialIntent.action)
        assertEquals("tel:+15550142", dialIntent.dataString)

        val smsRes = engine.communicate("send_sms", recipient = "5550100", message = "On my way")
        assertTrue(smsRes.success)
        val smsIntent = shadowApp.nextStartedActivity
        assertNotNull(smsIntent)
        assertEquals(Intent.ACTION_SENDTO, smsIntent.action)
        assertEquals("smsto:5550100", smsIntent.dataString)
        assertEquals("On my way", smsIntent.getStringExtra("sms_body"))

        val mailRes = engine.communicate(
            action = "send_email",
            recipient = "team@example.com",
            subject = "Status Update",
            message = "All milestones complete."
        )
        assertTrue(mailRes.success)
        val mailIntent = shadowApp.nextStartedActivity
        assertNotNull(mailIntent)
        assertEquals(Intent.ACTION_SENDTO, mailIntent.action)
        assertTrue(mailIntent.dataString.orEmpty().startsWith("mailto:"))
        assertEquals("Status Update", mailIntent.getStringExtra(Intent.EXTRA_SUBJECT))

        val now = System.currentTimeMillis()
        val calRes = engine.scheduleCalendarEvent(
            title = "Design Review",
            startMillis = now,
            endMillis = now + 3_600_000L,
            location = "Studio B"
        )
        assertTrue(calRes.success)
        val calIntent = shadowApp.nextStartedActivity
        assertNotNull(calIntent)
        assertEquals(Intent.ACTION_INSERT, calIntent.action)
        assertEquals(CalendarContract.Events.CONTENT_URI, calIntent.data)
        assertEquals("Design Review", calIntent.getStringExtra(CalendarContract.Events.TITLE))

        val mapsRes = engine.searchAndNavigate("maps_search", "Coffee Shop")
        assertTrue(mapsRes.success)
        val mapsIntent = shadowApp.nextStartedActivity
        assertNotNull(mapsIntent)
        assertEquals(Intent.ACTION_VIEW, mapsIntent.action)
        assertTrue(mapsIntent.dataString.orEmpty().startsWith("geo:0,0?q="))
    }
}
