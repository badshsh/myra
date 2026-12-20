package com.example

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.alarms.AlarmTimerManager
import com.example.alarms.AlarmTimerRepository
import com.example.automation.AutomationEngine
import com.example.automation.AutomationRepository
import com.example.data.repository.SettingsRepository
import com.example.data.repository.myraDataStore
import com.example.device.DeviceCommandEngine
import com.example.gemini.VoiceToolRegistry
import com.example.reminders.ReminderRepository
import com.example.reminders.ReminderScheduler
import com.example.security.KeystoreCryptoManager
import com.example.tasks.AgentTaskRepository
import com.example.tools.SmartUtilityEngine
import com.example.voice.commands.VoiceToolExecutor
import com.example.web.WebEndpointsConfig
import com.example.web.WebSearchAndNewsRepository
import com.google.firebase.ai.type.FunctionCallPart
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ToolsAndStabilityUpgradeTest {

    @Test
    fun `smart utility engine evaluates math, percentages, bangla digits, and unit conversions`() {
        val pct = SmartUtilityEngine.calculateOrConvert("18% of 2450")
        assertTrue(pct.success)
        assertEquals("441", pct.formattedResult)

        val expr = SmartUtilityEngine.calculateOrConvert("(sqrt(144) + 8) * 2.5 - 10")
        assertTrue(expr.success)
        assertEquals("40", expr.formattedResult)

        val bangla = SmartUtilityEngine.calculateOrConvert("১২ + ৮ * ২")
        assertTrue(bangla.success)
        assertEquals("28", bangla.formattedResult)

        val tempFtoC = SmartUtilityEngine.calculateOrConvert("212 F to C")
        assertTrue(tempFtoC.success)
        assertEquals("100 °C", tempFtoC.formattedResult)

        val length = SmartUtilityEngine.calculateOrConvert("5 km to mi")
        assertTrue(length.success)
        assertEquals(3.106856, length.numericValue ?: 0.0, 0.0001)

        val data = SmartUtilityEngine.calculateOrConvert("2 gb to mb")
        assertTrue(data.success)
        assertEquals("2048 mb", data.formattedResult)

        val zeroDiv = SmartUtilityEngine.calculateOrConvert("10 / 0")
        assertFalse(zeroDiv.success)
    }

    @Test
    fun `alarm timer manager parses flexible 12h 24h and bangla times and schedules local alarms`() = runBlocking {
        assertEquals(19 to 30, AlarmTimerManager.parseFlexibleTime("7:30 pm"))
        assertEquals(0 to 0, AlarmTimerManager.parseFlexibleTime("12:00 am"))
        assertEquals(21 to 15, AlarmTimerManager.parseFlexibleTime("21:15"))
        assertEquals(7 to 30, AlarmTimerManager.parseFlexibleTime("সকাল ৭:৩০"))
        assertEquals(17 to 15, AlarmTimerManager.parseFlexibleTime("বিকাল ৫:১৫"))
        assertNull(AlarmTimerManager.parseFlexibleTime("not a time"))

        val app = ApplicationProvider.getApplicationContext<Application>()
        val repo = AlarmTimerRepository(app)
        val manager = AlarmTimerManager(app, repo)

        val alarm = manager.setAlarm(7, 45, "Morning Standup", scheduleSystemClockApp = true)
        assertEquals(7, alarm.item.hour)
        assertEquals(45, alarm.item.minute)
        assertTrue(repo.itemsFlow.first().any { it.id == alarm.item.id })

        val timer = manager.startTimer(90, "Tea Timer", scheduleSystemClockApp = true)
        assertEquals("Tea Timer", timer.item.label)
        assertTrue(repo.itemsFlow.first().any { it.id == timer.item.id })
    }

    @Test
    fun `voice tool executor runs calculate_or_convert, manage_clipboard, and run_smart_routine`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val deviceEngine = DeviceCommandEngine(app)
        val reminderScheduler = ReminderScheduler(app, ReminderRepository(app))
        val alarmRepo = AlarmTimerRepository(app)
        val alarmManager = AlarmTimerManager(app, alarmRepo)
        val automationEngine = AutomationEngine(app, AutomationRepository(app), deviceEngine)
        val settingsRepo = SettingsRepository(app.myraDataStore, KeystoreCryptoManager())
        val taskRepo = AgentTaskRepository(app)

        val executor = VoiceToolExecutor(
            deviceCommandEngine = deviceEngine,
            reminderScheduler = reminderScheduler,
            alarmTimerManager = alarmManager,
            automationEngine = automationEngine,
            settingsRepository = settingsRepo,
            agentTaskRepository = taskRepo
        )

        val calcReport = executor.execute(
            FunctionCallPart(
                name = "calculate_or_convert",
                args = mapOf("expression" to JsonPrimitive("100 C to F")),
                id = "calc_1"
            )
        )
        assertEquals("true", calcReport.responsePart.response["success"]?.jsonPrimitive?.content)
        assertEquals("212 °F", calcReport.responsePart.response["result"]?.jsonPrimitive?.content)

        val copyReport = executor.execute(
            FunctionCallPart(
                name = "manage_clipboard",
                args = mapOf(
                    "action" to JsonPrimitive("copy"),
                    "text" to JsonPrimitive("MYRA-CLIP-2026")
                ),
                id = "clip_copy"
            )
        )
        assertEquals("true", copyReport.responsePart.response["success"]?.jsonPrimitive?.content)

        val readReport = executor.execute(
            FunctionCallPart(
                name = "manage_clipboard",
                args = mapOf("action" to JsonPrimitive("read")),
                id = "clip_read"
            )
        )
        assertEquals("true", readReport.responsePart.response["success"]?.jsonPrimitive?.content)
        assertTrue(readReport.responsePart.response["text"]?.jsonPrimitive?.content == "MYRA-CLIP-2026")

        val focusReport = executor.execute(
            FunctionCallPart(
                name = "run_smart_routine",
                args = mapOf("routine_id" to JsonPrimitive("FOCUS_MODE")),
                id = "routine_focus"
            )
        )
        assertEquals("true", focusReport.responsePart.response["success"]?.jsonPrimitive?.content)
        assertTrue(focusReport.summaryNote.contains("Focus mode", ignoreCase = true))
        assertTrue(alarmRepo.itemsFlow.first().any { it.label.contains("Focus", ignoreCase = true) })

        val briefingReport = executor.execute(
            FunctionCallPart(
                name = "run_smart_routine",
                args = mapOf("routine_id" to JsonPrimitive("MORNING_BRIEFING")),
                id = "routine_briefing"
            )
        )
        assertEquals("true", briefingReport.responsePart.response["success"]?.jsonPrimitive?.content)

        val screenReport = executor.execute(
            FunctionCallPart(
                name = "screen_interact",
                args = mapOf(
                    "action" to JsonPrimitive("click_element"),
                    "target_text" to JsonPrimitive("Settings")
                ),
                id = "screen_1"
            )
        )
        assertEquals("false", screenReport.responsePart.response["success"]?.jsonPrimitive?.content)
        assertEquals(
            "accessibility_service_required",
            screenReport.responsePart.response["verifiedState"]?.jsonPrimitive?.content
        )

        val imgUnavailableReport = executor.execute(
            FunctionCallPart(
                name = "generate_image",
                args = mapOf("prompt" to JsonPrimitive("sunset over river")),
                id = "gen_img_1"
            )
        )
        assertEquals("false", imgUnavailableReport.responsePart.response["success"]?.jsonPrimitive?.content)

        val vidUnavailableReport = executor.execute(
            FunctionCallPart(
                name = "generate_video",
                args = mapOf("prompt" to JsonPrimitive("ocean waves at sunset")),
                id = "gen_vid_1"
            )
        )
        assertEquals("false", vidUnavailableReport.responsePart.response["success"]?.jsonPrimitive?.content)
    }

    @Test
    fun `web repository caches repeat search and news requests within ttl`() = runBlocking {
        val networkCalls = AtomicInteger(0)
        val ddgHtml = """
            <html><body>
              <div class="result results_links">
                <a class="result__a" href="https://example.org/ai">AI 2026 Overview</a>
                <a class="result__snippet">Fresh test snippet for cache test.</a>
              </div>
            </body></html>
        """.trimIndent()
        val rssXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0"><channel><title>Top</title>
              <item><title>Global Science Update - Wire</title><link>https://example.org/news</link><source>Wire</source></item>
            </channel></rss>
        """.trimIndent()

        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                networkCalls.incrementAndGet()
                val url = chain.request().url.toString()
                val (body, mime) = if (url.contains("gnews")) {
                    rssXml to "application/rss+xml"
                } else {
                    ddgHtml to "text/html"
                }
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody(mime.toMediaType()))
                    .build()
            })
            .build()

        val repo = WebSearchAndNewsRepository(
            okHttpClient = client,
            endpointsConfig = WebEndpointsConfig(
                duckDuckGoHtmlBaseUrl = "https://mock.local/ddg-html",
                duckDuckGoInstantBaseUrl = "https://mock.local/ddg-instant",
                googleNewsRssBaseUrl = "https://mock.local/gnews",
                wikipediaOpenSearchBaseUrl = "https://mock.local/wiki"
            )
        )

        val firstSearch = repo.searchWeb("AI 2026 Overview", maxResults = 3)
        assertTrue(firstSearch.success)
        val callsAfterFirstSearch = networkCalls.get()
        assertTrue(callsAfterFirstSearch >= 1)

        val secondSearch = repo.searchWeb("ai  2026 overview", maxResults = 3)
        assertTrue(secondSearch.success)
        assertEquals(callsAfterFirstSearch, networkCalls.get())

        val firstNews = repo.fetchLatestNews(topic = "technology", languageOrRegion = "English", maxItems = 3)
        assertTrue(firstNews.success)
        val callsAfterFirstNews = networkCalls.get()
        assertTrue(callsAfterFirstNews > callsAfterFirstSearch)

        val secondNews = repo.fetchLatestNews(topic = "technology", languageOrRegion = "English", maxItems = 3)
        assertTrue(secondNews.success)
        assertEquals(callsAfterFirstNews, networkCalls.get())
    }

    @Test
    fun `voice tool registry exports valid openai schemas for openrouter function calling`() {
        val array = VoiceToolRegistry.openAiToolsJsonArray()
        assertEquals(VoiceToolRegistry.declarations.size, array.length())

        val names = (0 until array.length()).map { idx ->
            val obj = array.getJSONObject(idx)
            assertEquals("function", obj.getString("type"))
            val fn = obj.getJSONObject("function")
            val params = fn.getJSONObject("parameters")
            assertEquals("object", params.getString("type"))
            assertNotNull(params.getJSONObject("properties"))
            fn.getString("name")
        }.toSet()

        assertTrue("calculate_or_convert" in names)
        assertTrue("manage_clipboard" in names)
        assertTrue("run_smart_routine" in names)
        assertTrue("web_search" in names)
        assertTrue("get_latest_news" in names)
        assertTrue("screen_interact" in names)
        assertTrue("generate_image" in names)
        assertTrue("generate_video" in names)
    }
}
