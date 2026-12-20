package com.example

import android.app.Application
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import com.example.alarms.AlarmTimerManager
import com.example.alarms.AlarmTimerRepository
import com.example.automation.AutomationEngine
import com.example.automation.AutomationRepository
import com.example.brain.DynamicToolRegistry
import com.example.data.repository.SettingsRepository
import com.example.device.DeviceCommandEngine
import com.example.gemini.VoiceToolRegistry
import com.example.reminders.ReminderRepository
import com.example.reminders.ReminderScheduler
import com.example.security.KeystoreCryptoManager
import com.example.tasks.AgentTaskRepository
import com.example.voice.commands.VoiceToolExecutor
import com.google.firebase.ai.type.FunctionCallPart
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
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
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.Base64

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Extended50ToolsTest {

    private fun newExecutor(app: Application, client: OkHttpClient = OkHttpClient()): VoiceToolExecutor {
        val engine = DeviceCommandEngine(app)
        val ds = PreferenceDataStoreFactory.create(
            scope = CoroutineScope(Dispatchers.IO + SupervisorJob()),
            produceFile = { File(app.filesDir, "ext50_prefs_${System.nanoTime()}.preferences_pb") }
        )
        return VoiceToolExecutor(
            deviceCommandEngine = engine,
            reminderScheduler = ReminderScheduler(app, ReminderRepository(app)),
            alarmTimerManager = AlarmTimerManager(app, AlarmTimerRepository(app)),
            automationEngine = AutomationEngine(app, AutomationRepository(app), engine),
            settingsRepository = SettingsRepository(ds, KeystoreCryptoManager()),
            agentTaskRepository = AgentTaskRepository(app),
            httpClient = client
        )
    }

    private suspend fun call(
        executor: VoiceToolExecutor,
        name: String,
        args: Map<String, JsonPrimitive> = emptyMap()
    ) = executor.execute(FunctionCallPart(name = name, args = args, id = "t_$name"))

    @Test
    fun `registry exposes 99 unique tools across Gemini and OpenAI schemas plus DynamicToolRegistry`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val builtInInfo = VoiceToolRegistry.builtInToolsInfo()
        assertEquals(99, builtInInfo.size)
        assertEquals(99, VoiceToolRegistry.declarations.size)
        assertEquals(99, VoiceToolRegistry.openAiToolsJsonArray().length())

        val names = builtInInfo.map { it.name }
        assertEquals(99, names.distinct().size)

        val expectedNewTools = listOf(
            "get_storage_info", "get_memory_ram_info", "get_device_hardware_info",
            "get_display_info", "list_available_sensors", "get_installed_app_details",
            "check_app_permissions", "get_battery_health_details", "set_screen_timeout",
            "play_sound_signal",
            "calculate_bmi", "calculate_loan_emi", "calculate_tip_and_split",
            "calculate_discount_price", "calculate_age_exact", "calculate_date_difference",
            "world_clock_convert", "count_business_days", "calculate_gpa_cgpa",
            "calculate_compound_interest",
            "analyze_text_stats", "transform_text_case", "find_and_replace_text",
            "deduplicate_and_sort_lines", "generate_pomodoro_plan", "create_checklist_from_items",
            "export_notes_and_tasks_summary", "convert_number_words", "generate_meeting_agenda",
            "convert_bengali_english_digits",
            "generate_secure_password", "generate_uuid_batch", "compute_text_hash",
            "encode_decode_base64", "encode_decode_url", "format_or_validate_json",
            "decode_jwt_claims", "test_regex_pattern", "convert_number_base",
            "convert_color_codes",
            "roll_dice_or_pick_random", "convert_unix_timestamp", "parse_and_clean_url",
            "generate_whatsapp_direct_link", "share_text_intent", "open_play_store_search",
            "calculate_fuel_trip_cost", "check_website_status", "convert_currency_live",
            "generate_qr_payload"
        )
        assertEquals(50, expectedNewTools.distinct().size)
        expectedNewTools.forEach { toolId ->
            assertTrue("Missing $toolId in registry", toolId in names)
        }

        val registry = DynamicToolRegistry(app)
        assertTrue(registry.tools.value.size >= 99)
        assertTrue(registry.discoverToolsForCapability("bmi").any { it.toolId == "calculate_bmi" })
        assertTrue(registry.discoverToolsForCapability("emi").any { it.toolId == "calculate_loan_emi" })
        assertTrue(registry.discoverToolsForCapability("jwt").any { it.toolId == "decode_jwt_claims" })
        assertTrue(registry.discoverToolsForCapability("currency").any { it.toolId == "convert_currency_live" })
        assertTrue(registry.discoverToolsForCapability("storage").any { it.toolId == "get_storage_info" })
    }

    @Test
    fun `device hardware telemetry and permission tools execute cleanly`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        @Suppress("DEPRECATION")
        app.sendStickyBroadcast(
            android.content.Intent(android.content.Intent.ACTION_BATTERY_CHANGED).apply {
                putExtra(android.os.BatteryManager.EXTRA_LEVEL, 82)
                putExtra(android.os.BatteryManager.EXTRA_SCALE, 100)
                putExtra(android.os.BatteryManager.EXTRA_HEALTH, android.os.BatteryManager.BATTERY_HEALTH_GOOD)
                putExtra(android.os.BatteryManager.EXTRA_TEMPERATURE, 315)
                putExtra(android.os.BatteryManager.EXTRA_VOLTAGE, 4120)
                putExtra(android.os.BatteryManager.EXTRA_TECHNOLOGY, "Li-poly")
            }
        )
        val executor = newExecutor(app)

        listOf(
            "get_storage_info",
            "get_memory_ram_info",
            "get_device_hardware_info",
            "get_display_info",
            "list_available_sensors",
            "get_battery_health_details"
        ).forEach { tool ->
            val r = call(executor, tool)
            assertEquals("Expected $tool to succeed: ${r.summaryNote}", true, r.responsePart.response["success"]?.jsonPrimitive?.booleanOrNull)
        }

        val permAudit = call(executor, "check_app_permissions", mapOf("filter" to JsonPrimitive("all")))
        assertEquals(true, permAudit.responsePart.response["success"]?.jsonPrimitive?.booleanOrNull)
        assertNotNull(permAudit.responsePart.response["details"]?.jsonArray)

        val timeoutRead = call(executor, "set_screen_timeout")
        assertEquals(true, timeoutRead.responsePart.response["success"]?.jsonPrimitive?.booleanOrNull)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
    }

    @Test
    fun `finance health date and world clock calculators return exact verified outputs`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val executor = newExecutor(app)

        val bmi = call(
            executor,
            "calculate_bmi",
            mapOf("weight" to JsonPrimitive(70.0), "height" to JsonPrimitive(175.0))
        )
        assertEquals(true, bmi.responsePart.response["success"]?.jsonPrimitive?.booleanOrNull)
        assertEquals("Normal weight", bmi.responsePart.response["category"]?.jsonPrimitive?.content)

        val emi = call(
            executor,
            "calculate_loan_emi",
            mapOf(
                "principal" to JsonPrimitive(100000.0),
                "annual_rate_percent" to JsonPrimitive(12.0),
                "tenure_months" to JsonPrimitive(12)
            )
        )
        assertEquals(true, emi.responsePart.response["success"]?.jsonPrimitive?.booleanOrNull)
        assertEquals(8884.88, emi.responsePart.response["monthlyEmi"]?.jsonPrimitive?.doubleOrNull ?: 0.0, 0.5)

        val tip = call(
            executor,
            "calculate_tip_and_split",
            mapOf(
                "bill_amount" to JsonPrimitive(1000.0),
                "tip_percent" to JsonPrimitive(10.0),
                "tax_percent" to JsonPrimitive(5.0),
                "split_count" to JsonPrimitive(3)
            )
        )
        assertEquals(1150.0, tip.responsePart.response["totalAmount"]?.jsonPrimitive?.doubleOrNull ?: 0.0, 0.01)

        val disc = call(
            executor,
            "calculate_discount_price",
            mapOf(
                "original_price" to JsonPrimitive(1000.0),
                "discount_percent" to JsonPrimitive(20.0),
                "extra_discount_percent" to JsonPrimitive(10.0)
            )
        )
        assertEquals(720.0, disc.responsePart.response["finalPrice"]?.jsonPrimitive?.doubleOrNull ?: 0.0, 0.01)

        val age = call(executor, "calculate_age_exact", mapOf("birth_date" to JsonPrimitive("2000-01-01")))
        assertEquals(true, age.responsePart.response["success"]?.jsonPrimitive?.booleanOrNull)
        assertTrue((age.responsePart.response["years"]?.jsonPrimitive?.intOrNull ?: 0) >= 25)

        val diff = call(
            executor,
            "calculate_date_difference",
            mapOf("start_date" to JsonPrimitive("2026-01-01"), "end_date" to JsonPrimitive("2026-01-31"))
        )
        assertEquals(30L, diff.responsePart.response["totalDays"]?.jsonPrimitive?.content?.toLongOrNull())

        val clock = call(
            executor,
            "world_clock_convert",
            mapOf(
                "source_zone" to JsonPrimitive("Dhaka"),
                "target_zone" to JsonPrimitive("London"),
                "time_string" to JsonPrimitive("18:00")
            )
        )
        assertEquals(true, clock.responsePart.response["success"]?.jsonPrimitive?.booleanOrNull)

        val bdays = call(
            executor,
            "count_business_days",
            mapOf(
                "start_date" to JsonPrimitive("2026-12-01"),
                "end_date" to JsonPrimitive("2026-12-07"),
                "weekend_pattern" to JsonPrimitive("FRI_SAT")
            )
        )
        assertEquals(5, bdays.responsePart.response["workingDays"]?.jsonPrimitive?.intOrNull)

        val gpa = call(
            executor,
            "calculate_gpa_cgpa",
            mapOf("grades" to JsonPrimitive("4.0, 3.5"), "credits" to JsonPrimitive("3, 3"))
        )
        assertEquals(3.75, gpa.responsePart.response["gpa"]?.jsonPrimitive?.doubleOrNull ?: 0.0, 0.01)

        val compound = call(
            executor,
            "calculate_compound_interest",
            mapOf(
                "principal" to JsonPrimitive(10000.0),
                "annual_rate_percent" to JsonPrimitive(10.0),
                "years" to JsonPrimitive(2.0),
                "compounds_per_year" to JsonPrimitive(1)
            )
        )
        assertEquals(12100.0, compound.responsePart.response["maturityAmount"]?.jsonPrimitive?.doubleOrNull ?: 0.0, 0.1)

        val fuel = call(
            executor,
            "calculate_fuel_trip_cost",
            mapOf(
                "distance_km" to JsonPrimitive(150.0),
                "efficiency_km_per_l" to JsonPrimitive(15.0),
                "fuel_price_per_l" to JsonPrimitive(130.0),
                "passengers" to JsonPrimitive(2)
            )
        )
        assertEquals(1300.0, fuel.responsePart.response["totalCost"]?.jsonPrimitive?.doubleOrNull ?: 0.0, 0.01)
    }

    @Test
    fun `productivity text developer and web utility tools execute accurately`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val url = chain.request().url.toString()
                val bodyStr = when {
                    url.contains("open.er-api.com") ->
                        """{"result":"success","time_last_update_utc":"Fri, 18 Dec 2026 00:00:01 +0000","rates":{"BDT":120.5,"EUR":0.92}}"""
                    else ->
                        "<html><head><title>Example Live</title></head><body>OK</body></html>"
                }
                val contentType = if (url.contains("open.er-api.com")) {
                    "application/json".toMediaType()
                } else {
                    "text/html".toMediaType()
                }
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(bodyStr.toResponseBody(contentType))
                    .build()
            })
            .build()
        val executor = newExecutor(app, client)

        val stats = call(executor, "analyze_text_stats", mapOf("text" to JsonPrimitive("Hello MYRA! How are you?")))
        assertEquals(5, stats.responsePart.response["wordCount"]?.jsonPrimitive?.intOrNull)

        val cased = call(
            executor,
            "transform_text_case",
            mapOf("text" to JsonPrimitive("myra smart brain"), "style" to JsonPrimitive("snake_case"))
        )
        assertEquals("myra_smart_brain", cased.responsePart.response["transformedText"]?.jsonPrimitive?.content)

        val replaced = call(
            executor,
            "find_and_replace_text",
            mapOf(
                "text" to JsonPrimitive("hi foo and foo"),
                "find" to JsonPrimitive("foo"),
                "replace_with" to JsonPrimitive("MYRA")
            )
        )
        assertEquals("hi MYRA and MYRA", replaced.responsePart.response["resultText"]?.jsonPrimitive?.content)

        val sorted = call(
            executor,
            "deduplicate_and_sort_lines",
            mapOf("text" to JsonPrimitive("banana,apple,banana,cherry"), "sort_order" to JsonPrimitive("asc"))
        )
        assertEquals(3, sorted.responsePart.response["uniqueCount"]?.jsonPrimitive?.intOrNull)

        val pomodoro = call(
            executor,
            "generate_pomodoro_plan",
            mapOf("tasks_csv" to JsonPrimitive("Math, Physics"), "start_first_timer" to JsonPrimitive(false))
        )
        assertEquals(true, pomodoro.responsePart.response["success"]?.jsonPrimitive?.booleanOrNull)

        val checklist = call(
            executor,
            "create_checklist_from_items",
            mapOf("items_text" to JsonPrimitive("Buy milk, Call Rahim"))
        )
        assertEquals(2, checklist.responsePart.response["createdCount"]?.jsonPrimitive?.intOrNull)

        val exported = call(
            executor,
            "export_notes_and_tasks_summary",
            mapOf("copy_to_clipboard" to JsonPrimitive(false))
        )
        assertTrue(exported.responsePart.response["markdown"]?.jsonPrimitive?.content?.contains("Buy milk") == true)

        val numWords = call(executor, "convert_number_words", mapOf("number_value" to JsonPrimitive(125000)))
        assertTrue(numWords.responsePart.response["southAsianWords"]?.jsonPrimitive?.content?.contains("Lakh") == true)

        val agenda = call(
            executor,
            "generate_meeting_agenda",
            mapOf("topic" to JsonPrimitive("MYRA Launch"), "duration_minutes" to JsonPrimitive(60))
        )
        assertEquals(true, agenda.responsePart.response["success"]?.jsonPrimitive?.booleanOrNull)

        val bnDigits = call(
            executor,
            "convert_bengali_english_digits",
            mapOf("text" to JsonPrimitive("Total 2026 taka"), "direction" to JsonPrimitive("en_to_bn"))
        )
        assertEquals("Total ২০২৬ taka", bnDigits.responsePart.response["convertedText"]?.jsonPrimitive?.content)

        val pwd = call(executor, "generate_secure_password", mapOf("length" to JsonPrimitive(20)))
        assertEquals(20, pwd.responsePart.response["passwords"]?.jsonArray?.get(0)?.jsonPrimitive?.content?.length)

        val uuid = call(executor, "generate_uuid_batch", mapOf("count" to JsonPrimitive(2)))
        assertEquals(2, uuid.responsePart.response["uuids"]?.jsonArray?.size)

        val hash = call(executor, "compute_text_hash", mapOf("text" to JsonPrimitive("abc"), "algorithm" to JsonPrimitive("SHA-256")))
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            hash.responsePart.response["hash"]?.jsonPrimitive?.content
        )

        val b64 = call(executor, "encode_decode_base64", mapOf("text" to JsonPrimitive("MYRA"), "mode" to JsonPrimitive("encode")))
        assertEquals("TVlSQQ==", b64.responsePart.response["result"]?.jsonPrimitive?.content)

        val urlEnc = call(executor, "encode_decode_url", mapOf("text" to JsonPrimitive("hello world"), "mode" to JsonPrimitive("encode")))
        assertEquals("hello+world", urlEnc.responsePart.response["result"]?.jsonPrimitive?.content)

        val jsonRes = call(executor, "format_or_validate_json", mapOf("json_text" to JsonPrimitive("{\"b\":2,\"a\":1}"), "action" to JsonPrimitive("keys")))
        assertEquals(true, jsonRes.responsePart.response["valid"]?.jsonPrimitive?.booleanOrNull)

        val header = Base64.getUrlEncoder().withoutPadding().encodeToString("""{"alg":"HS256"}""".toByteArray())
        val payload = Base64.getUrlEncoder().withoutPadding().encodeToString("""{"sub":"sabbir","exp":4102444800}""".toByteArray())
        val jwt = call(executor, "decode_jwt_claims", mapOf("token" to JsonPrimitive("$header.$payload.sig")))
        assertTrue(jwt.responsePart.response["expirationStatus"]?.jsonPrimitive?.content?.startsWith("Valid") == true)
        assertTrue(jwt.responsePart.response["payload"]?.jsonPrimitive?.content?.contains("sabbir") == true)

        val regex = call(executor, "test_regex_pattern", mapOf("pattern" to JsonPrimitive("\\d+"), "input_text" to JsonPrimitive("id 12 and 99")))
        assertEquals(2, regex.responsePart.response["matchCount"]?.jsonPrimitive?.intOrNull)

        val base = call(executor, "convert_number_base", mapOf("value" to JsonPrimitive("255"), "from_base" to JsonPrimitive(10), "to_base" to JsonPrimitive(16)))
        assertEquals("FF", base.responsePart.response["converted"]?.jsonPrimitive?.content)

        val color = call(executor, "convert_color_codes", mapOf("color_input" to JsonPrimitive("#3B82F6")))
        assertEquals("#3B82F6", color.responsePart.response["hex"]?.jsonPrimitive?.content)

        val dice = call(executor, "roll_dice_or_pick_random", mapOf("mode" to JsonPrimitive("pick"), "options_csv" to JsonPrimitive("Alpha,Beta,Gamma")))
        assertTrue(dice.responsePart.response["picked"]?.jsonPrimitive?.content in listOf("Alpha", "Beta", "Gamma"))

        val ts = call(executor, "convert_unix_timestamp", mapOf("timestamp" to JsonPrimitive("0")))
        assertTrue(ts.responsePart.response["utcTime"]?.jsonPrimitive?.content?.startsWith("1970-01-01") == true)

        val cleanUrl = call(executor, "parse_and_clean_url", mapOf("url" to JsonPrimitive("https://example.com/watch?v=123&fbclid=xyz&utm_source=fb")))
        assertEquals("https://example.com/watch?v=123", cleanUrl.responsePart.response["cleanUrl"]?.jsonPrimitive?.content)

        val waLink = call(executor, "generate_whatsapp_direct_link", mapOf("phone_or_name" to JsonPrimitive("01711223344"), "open_link" to JsonPrimitive(false)))
        assertEquals("https://wa.me/8801711223344", waLink.responsePart.response["link"]?.jsonPrimitive?.content)

        val qr = call(executor, "generate_qr_payload", mapOf("type" to JsonPrimitive("wifi"), "primary_value" to JsonPrimitive("MyWifi"), "secondary_value" to JsonPrimitive("pass123")))
        assertEquals("WIFI:T:WPA;S:MyWifi;P:pass123;;", qr.responsePart.response["payload"]?.jsonPrimitive?.content)

        val site = call(executor, "check_website_status", mapOf("url" to JsonPrimitive("https://example.com")))
        assertEquals(true, site.responsePart.response["success"]?.jsonPrimitive?.booleanOrNull)
        assertEquals("Example Live", site.responsePart.response["pageTitle"]?.jsonPrimitive?.content)

        val fx = call(
            executor,
            "convert_currency_live",
            mapOf("amount" to JsonPrimitive(10.0), "from_currency" to JsonPrimitive("USD"), "to_currency" to JsonPrimitive("BDT"))
        )
        assertEquals(true, fx.responsePart.response["success"]?.jsonPrimitive?.booleanOrNull)
        assertEquals(1205.0, fx.responsePart.response["convertedAmount"]?.jsonPrimitive?.doubleOrNull ?: 0.0, 0.01)
    }

    @Test
    fun `updated schemas utility math area units html decoding currency fallback and resilient arg parsing work safely`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val fallbackClient = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val url = chain.request().url.toString()
                when {
                    url.contains("open.er-api.com") -> Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(503)
                        .message("Service Unavailable")
                        .body("{}".toResponseBody("application/json".toMediaType()))
                        .build()
                    url.contains("api.exchangerate-api.com") -> Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body("""{"date":"2026-12-18","rates":{"BDT":121.0}}""".toResponseBody("application/json".toMediaType()))
                        .build()
                    else -> Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body("<html><head><title>MYRA &amp; Co&#39;s Hub</title></head></html>".toResponseBody("text/html".toMediaType()))
                        .build()
                }
            })
            .build()
        val executor = newExecutor(app, fallbackClient)

        // 1. Verify schema completeness for save_contact & analyze_screen
        val infos = VoiceToolRegistry.builtInToolsInfo().associateBy { it.name }
        assertTrue(infos["save_contact"]!!.parameters.any { it.name == "allow_intent_fallback" })
        assertTrue(infos["analyze_screen"]!!.parameters.any { it.name == "include_screenshot" })
        assertTrue(infos["analyze_screen"]!!.parameters.any { it.name == "open_settings_if_missing" })

        // 2. Verify JsonNull, non-primitive JsonObject/JsonArray, Bangla numerals, % suffix, and "yes"/"no" booleans never throw
        val weirdReport = executor.execute(
            FunctionCallPart(
                name = "calculate_discount_price",
                args = mapOf(
                    "original_price" to JsonPrimitive("১,০০০"),
                    "discount_percent" to JsonPrimitive("২০%"),
                    "extra_discount_percent" to JsonNull,
                    "tax_percent" to JsonArray(emptyList())
                ),
                id = "weird_1"
            )
        )
        assertEquals(true, weirdReport.responsePart.response["success"]?.jsonPrimitive?.booleanOrNull)
        assertEquals(800.0, weirdReport.responsePart.response["finalPrice"]?.jsonPrimitive?.doubleOrNull ?: 0.0, 0.01)

        val checklistYesNo = executor.execute(
            FunctionCallPart(
                name = "create_checklist_from_items",
                args = mapOf(
                    "items_text" to JsonPrimitive("Audit tools, Ship update"),
                    "as_notes" to JsonPrimitive("yes"),
                    "details" to JsonNull,
                    "extra" to JsonObject(emptyMap())
                ),
                id = "weird_2"
            )
        )
        assertEquals(true, checklistYesNo.responsePart.response["success"]?.jsonPrimitive?.booleanOrNull)
        assertEquals("NOTE", checklistYesNo.responsePart.response["itemType"]?.jsonPrimitive?.content)

        val proposeDirect = call(
            executor,
            "propose_new_tool",
            mapOf("capability_summary" to JsonPrimitive("Track water intake"))
        )
        assertEquals(false, proposeDirect.responsePart.response["success"]?.jsonPrimitive?.booleanOrNull)
        assertTrue(proposeDirect.summaryNote.contains("Brain", ignoreCase = true))

        // 3. Area units & math functions in SmartUtilityEngine
        val kathaToSqft = call(executor, "calculate_or_convert", mapOf("expression" to JsonPrimitive("5 katha to sqft")))
        assertEquals("3600 sqft", kathaToSqft.responsePart.response["result"]?.jsonPrimitive?.content)

        val logCalc = call(executor, "calculate_or_convert", mapOf("expression" to JsonPrimitive("log(100) + round(4.6)")))
        assertEquals("7", logCalc.responsePart.response["result"]?.jsonPrimitive?.content)

        // 4. 3-digit hex, expanded world clock cities, HTML entity decoding, and currency secondary fallback
        val hex3 = call(executor, "convert_color_codes", mapOf("color_input" to JsonPrimitive("#F53")))
        assertEquals("#FF5533", hex3.responsePart.response["hex"]?.jsonPrimitive?.content)

        val clockAlias = call(
            executor,
            "world_clock_convert",
            mapOf("source_zone" to JsonPrimitive("Chattogram"), "target_zone" to JsonPrimitive("Doha"), "time_string" to JsonPrimitive("12:00"))
        )
        assertEquals(true, clockAlias.responsePart.response["success"]?.jsonPrimitive?.booleanOrNull)

        val htmlSite = call(executor, "check_website_status", mapOf("url" to JsonPrimitive("https://example.org")))
        assertEquals("MYRA & Co's Hub", htmlSite.responsePart.response["pageTitle"]?.jsonPrimitive?.content)

        val fxFallback = call(
            executor,
            "convert_currency_live",
            mapOf("amount" to JsonPrimitive("২"), "from_currency" to JsonPrimitive("USD"), "to_currency" to JsonPrimitive("BDT"))
        )
        assertEquals(true, fxFallback.responsePart.response["success"]?.jsonPrimitive?.booleanOrNull)
        assertEquals(242.0, fxFallback.responsePart.response["convertedAmount"]?.jsonPrimitive?.doubleOrNull ?: 0.0, 0.01)

        // 5. Discovery (2-char "qr" + Banglish "bigha") and Level 2 fallback bridges
        val registry = DynamicToolRegistry(app)
        assertTrue(registry.discoverToolsForCapability("qr").any { it.toolId == "generate_qr_payload" })
        assertTrue(registry.discoverToolsForCapability("bigha").any { it.toolId == "calculate_or_convert" })

        val altsTimeout = registry.findAlternativeTools("set_screen_timeout", "screen timeout")
        assertTrue(altsTimeout.any { it.toolId == "open_system_settings" })
        val altsFx = registry.findAlternativeTools("convert_currency_live", "usd to bdt")
        assertTrue(altsFx.any { it.toolId == "web_search" })
    }
}
