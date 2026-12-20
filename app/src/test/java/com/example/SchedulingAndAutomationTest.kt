package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.alarms.AlarmTimerManager
import com.example.alarms.AlarmTimerRepository
import com.example.automation.AutomationActionType
import com.example.automation.AutomationEngine
import com.example.automation.AutomationRepository
import com.example.automation.AutomationRule
import com.example.automation.AutomationTriggerType
import com.example.data.repository.GuestLocalChatRepository
import com.example.data.repository.SettingsRepository
import com.example.data.repository.myraDataStore
import com.example.device.DeviceCommandEngine
import com.example.domain.model.MessageRole
import com.example.gemini.GeminiTextService
import com.example.reminders.ReminderRecurrence
import com.example.reminders.ReminderRepository
import com.example.reminders.ReminderScheduler
import com.example.security.KeystoreCryptoManager
import com.example.tasks.AgentTaskRepository
import com.example.voice.commands.VoiceToolExecutor
import com.google.firebase.ai.type.FunctionCallPart
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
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
class SchedulingAndAutomationTest {

    @Test
    fun `reminder scheduler computes next daily, weekly, and monthly occurrence`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = ReminderRepository(context)
        val scheduler = ReminderScheduler(context, repo)

        val base = Calendar.getInstance().apply {
            set(2026, Calendar.MAY, 10, 9, 30, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val nowAfter = base + TimeUnit.HOURS.toMillis(2)

        val nextDaily = scheduler.computeNextOccurrence(base, ReminderRecurrence.DAILY, nowAfter)
        assertEquals(base + TimeUnit.DAYS.toMillis(1), nextDaily)

        val nextWeekly = scheduler.computeNextOccurrence(base, ReminderRecurrence.WEEKLY, nowAfter)
        assertEquals(base + TimeUnit.DAYS.toMillis(7), nextWeekly)

        val nextMonthly = scheduler.computeNextOccurrence(base, ReminderRecurrence.MONTHLY, nowAfter)
        val cal = Calendar.getInstance().apply { timeInMillis = nextMonthly }
        assertEquals(Calendar.JUNE, cal.get(Calendar.MONTH))
    }

    @Test
    fun `voice tool executor prevents duplicate cooldown commands and updates voice settings`() {
        runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val reminderRepo = ReminderRepository(context)
        val reminderScheduler = ReminderScheduler(context, reminderRepo)
        val alarmRepo = AlarmTimerRepository(context)
        val alarmManager = AlarmTimerManager(context, alarmRepo)
        val automationRepo = AutomationRepository(context)
        val deviceEngine = DeviceCommandEngine(context)
        val automationEngine = AutomationEngine(context, automationRepo, deviceEngine)
        val settingsRepo = SettingsRepository(context.myraDataStore, KeystoreCryptoManager())
        val agentTaskRepo = AgentTaskRepository(context)

        val executor = VoiceToolExecutor(
            deviceCommandEngine = deviceEngine,
            reminderScheduler = reminderScheduler,
            alarmTimerManager = alarmManager,
            automationEngine = automationEngine,
            settingsRepository = settingsRepo,
            agentTaskRepository = agentTaskRepo
        )

        val firstCall = FunctionCallPart(
            name = "vibrate_device",
            args = mapOf("duration_ms" to JsonPrimitive(150)),
            id = "call_1"
        )
        executor.execute(firstCall)
        val second = executor.execute(
            FunctionCallPart(
                name = "vibrate_device",
                args = mapOf("duration_ms" to JsonPrimitive(150)),
                id = "call_2"
            )
        )
        assertTrue(second.summaryNote.contains("duplicate", ignoreCase = true))

        val voiceCall = FunctionCallPart(
            name = "update_voice_settings",
            args = mapOf(
                "voice_query" to JsonPrimitive("male voice 1"),
                "language" to JsonPrimitive("Bangla"),
                "personality" to JsonPrimitive("Calm")
            ),
            id = "call_3"
        )
        val voiceResult = executor.execute(voiceCall)
        assertTrue(voiceResult.requiresSessionRefresh)
        assertTrue(voiceResult.summaryNote.contains("Puck"))
        assertTrue(voiceResult.summaryNote.contains("Bangla"))

        val darkToggle = executor.execute(
            FunctionCallPart(
                name = "control_device_toggle",
                args = mapOf(
                    "feature" to JsonPrimitive("dark_mode"),
                    "enable" to JsonPrimitive(true)
                ),
                id = "call_4"
            )
        )
        assertTrue(darkToggle.summaryNote.contains("Dark Mode", ignoreCase = true))

        val volStep = executor.execute(
            FunctionCallPart(
                name = "adjust_volume_step",
                args = mapOf(
                    "stream" to JsonPrimitive("media"),
                    "action" to JsonPrimitive("up")
                ),
                id = "call_5"
            )
        )
        assertTrue(volStep.summaryNote.contains("Media volume", ignoreCase = true))

        val mediaRes = executor.execute(
            FunctionCallPart(
                name = "control_media_playback",
                args = mapOf("action" to JsonPrimitive("next")),
                id = "call_6"
            )
        )
        assertTrue(mediaRes.summaryNote.contains("next track", ignoreCase = true))

        val lockRes = executor.execute(
            FunctionCallPart(
                name = "lock_device",
                args = emptyMap(),
                id = "call_7"
            )
        )
        assertTrue(lockRes.summaryNote.contains("Device Admin", ignoreCase = true))

        val fbLikeRes = executor.execute(
            FunctionCallPart(
                name = "facebook_post_action",
                args = mapOf(
                    "action" to JsonPrimitive("like_and_comment"),
                    "comment_text" to JsonPrimitive("Nice post!"),
                    "confirmed" to JsonPrimitive(true)
                ),
                id = "call_8"
            )
        )
        assertTrue(fbLikeRes.summaryNote.contains("Accessibility", ignoreCase = true))

        val accStatusRes = executor.execute(
            FunctionCallPart(
                name = "get_device_status",
                args = mapOf("aspect" to JsonPrimitive("accessibility")),
                id = "call_9"
            )
        )
        assertTrue(accStatusRes.summaryNote.contains("Accessibility", ignoreCase = true))

        val addTaskRes = executor.execute(
            FunctionCallPart(
                name = "manage_personal_tasks",
                args = mapOf(
                    "action" to JsonPrimitive("add_task"),
                    "title" to JsonPrimitive("Submit sprint report"),
                    "details" to JsonPrimitive("Send before 5 PM")
                ),
                id = "call_10"
            )
        )
        assertTrue(addTaskRes.summaryNote.contains("Submit sprint report"))

        val briefingRes = executor.execute(
            FunctionCallPart(
                name = "get_daily_briefing",
                args = emptyMap(),
                id = "call_11"
            )
        )
        assertTrue(briefingRes.summaryNote.contains("Submit sprint report"))
        AgentTaskRepository(context).deleteItem("Submit sprint report", com.example.tasks.AgentItemType.TASK)
        }
    }

    @Test
    fun `automation repository persists and deletes rules and text chat service has zero tool dependencies`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val automationRepo = AutomationRepository(context)
        val rule = AutomationRule(
            id = "auto_test_1",
            name = "Morning Briefing",
            triggerType = AutomationTriggerType.SCHEDULED_TIME,
            triggerHour = 7,
            triggerMinute = 0,
            actionType = AutomationActionType.SAY_DATE_TIME_SUMMARY
        )
        automationRepo.upsert(rule)
        assertTrue(automationRepo.getEnabled().any { it.id == "auto_test_1" })
        val deleted = automationRepo.deleteByIdOrQuery("Morning")
        assertNotNull(deleted)
        assertNull(automationRepo.deleteByIdOrQuery("Morning"))

        // Text Chat isolation invariant: GeminiTextService declares zero tool-execution dependencies
        val constructorParamTypes = GeminiTextService::class.java.constructors.first().parameterTypes
        assertFalse(constructorParamTypes.any { it.simpleName.contains("Device") || it.simpleName.contains("Tool") })
    }

    @Test
    fun `guest mode persists local profile and supports full local chat CRUD without Firestore`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val settingsRepo = SettingsRepository(context.myraDataStore, KeystoreCryptoManager())
        settingsRepo.setGuestMode(true)
        settingsRepo.setGuestDisplayName("Ayan")
        val saved = settingsRepo.settingsFlow.first()
        assertTrue(saved.isGuestMode)
        assertEquals("Ayan", saved.guestDisplayName)

        val guestChats = GuestLocalChatRepository(context)
        val cid = guestChats.createConversation("Hello MYRA", "gemini-3.1-flash-lite")
        guestChats.addMessage(cid, MessageRole.USER, "Hi", "gemini-3.1-flash-lite")
        guestChats.addMessage(cid, MessageRole.MODEL, "Hello Ayan!", "gemini-3.1-flash-lite")

        val convs = guestChats.observeConversations().first()
        assertEquals(1, convs.size)
        val msgs = guestChats.observeMessages(cid).first()
        assertEquals(2, msgs.size)
        guestChats.renameConversation(cid, "Greeting")
        assertEquals("Greeting", guestChats.observeConversations().first().first().title)
        guestChats.clearAll()
        assertTrue(guestChats.observeConversations().first().isEmpty())
    }
}
