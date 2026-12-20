package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.repository.SettingsRepository
import com.example.data.repository.myraDataStore
import com.example.notifications.DailyBriefingWorker
import com.example.security.KeystoreCryptoManager
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Calendar
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DailyBriefingWorkerTest {

    @Test
    fun `buildBriefingSummary returns null when no tasks reminders or alarms exist`() {
        assertNull(DailyBriefingWorker.buildBriefingSummary(0, 0, 0))
        assertNull(DailyBriefingWorker.buildBriefingSummary(-1, 0, 0))
    }

    @Test
    fun `buildBriefingSummary formats singular and plural items concisely`() {
        val single = DailyBriefingWorker.buildBriefingSummary(1, 0, 1)
        assertNotNull(single)
        assertTrue(single!!.contains("1 pending task"))
        assertTrue(single.contains("1 scheduled alarm"))
        assertFalse(single.contains("reminder"))

        val plural = DailyBriefingWorker.buildBriefingSummary(3, 2, 0)
        assertNotNull(plural)
        assertTrue(plural!!.contains("3 pending tasks"))
        assertTrue(plural.contains("2 active reminders"))
    }

    @Test
    fun `computeInitialDelayToMorningMillis schedules same day before 830 and next day after 830`() {
        val beforeMorning = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 6, 7, 15, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        val delayBefore = DailyBriefingWorker.computeInitialDelayToMorningMillis(beforeMorning)
        assertEquals(TimeUnit.MINUTES.toMillis(75), delayBefore)

        val afterMorning = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 6, 9, 30, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        val delayAfter = DailyBriefingWorker.computeInitialDelayToMorningMillis(afterMorning)
        assertEquals(TimeUnit.HOURS.toMillis(23), delayAfter)
    }

    @Test
    fun `settings repository persists daily briefing notifications toggle`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = SettingsRepository(context.myraDataStore, KeystoreCryptoManager())

        assertTrue(repo.settingsFlow.first().dailyBriefingNotificationsEnabled)
        repo.setDailyBriefingNotificationsEnabled(false)
        assertFalse(repo.settingsFlow.first().dailyBriefingNotificationsEnabled)
        repo.setDailyBriefingNotificationsEnabled(true)
        assertTrue(repo.settingsFlow.first().dailyBriefingNotificationsEnabled)
    }
}
