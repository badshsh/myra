package com.example.voice.commands

import com.example.alarms.AlarmTimerManager
import com.example.device.DeviceCommandEngine
import com.example.reminders.ReminderScheduler
import com.example.tasks.AgentTaskRepository
import com.example.tools.ExtendedDeviceToolkit
import com.example.tools.ExtendedLifeMathToolkit
import com.example.tools.ExtendedTextDevToolkit
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient

/**
 * Clean modular dispatcher routing MYRA's 50 extended built-in utility, hardware, finance,
 * productivity, developer, and web tools to their real implementations.
 */
internal object ExtendedToolDispatcher {

    suspend fun dispatch(
        name: String,
        args: Map<String, JsonElement>,
        deviceCommandEngine: DeviceCommandEngine,
        alarmTimerManager: AlarmTimerManager,
        agentTaskRepository: AgentTaskRepository,
        reminderScheduler: ReminderScheduler,
        httpClient: OkHttpClient
    ): Pair<JsonObject, String>? {
        val ctx = deviceCommandEngine.appContext()
        return when (name) {
            // 1..10: Device Hardware, Storage, System & Diagnostics
            "get_storage_info" -> ExtendedDeviceToolkit.getStorageInfo()
            "get_memory_ram_info" -> ExtendedDeviceToolkit.getMemoryRamInfo(ctx)
            "get_device_hardware_info" -> ExtendedDeviceToolkit.getDeviceHardwareInfo(ctx)
            "get_display_info" -> ExtendedDeviceToolkit.getDisplayInfo(ctx)
            "list_available_sensors" -> ExtendedDeviceToolkit.listAvailableSensors(
                context = ctx,
                filter = args.strArg("filter").orEmpty()
            )
            "get_installed_app_details" -> ExtendedDeviceToolkit.getInstalledAppDetails(
                context = ctx,
                deviceCommandEngine = deviceCommandEngine,
                appQuery = args.strArg("app_name").orEmpty()
            )
            "check_app_permissions" -> ExtendedDeviceToolkit.checkAppPermissions(
                context = ctx,
                filter = args.strArg("filter") ?: "all"
            )
            "get_battery_health_details" -> ExtendedDeviceToolkit.getBatteryHealthDetails(ctx)
            "set_screen_timeout" -> ExtendedDeviceToolkit.setScreenTimeout(
                context = ctx,
                timeoutSeconds = args.intArg("timeout_seconds")
            )
            "play_sound_signal" -> ExtendedDeviceToolkit.playSoundSignal(
                signalType = args.strArg("signal_type") ?: "chime",
                durationMs = args.intArg("duration_ms") ?: 450
            )

            // 11..20: Finance, Health, Dates & Timezones
            "calculate_bmi" -> ExtendedLifeMathToolkit.calculateBmi(
                weight = args.doubleArg("weight") ?: 0.0,
                weightUnit = args.strArg("weight_unit") ?: "kg",
                height = args.doubleArg("height") ?: 0.0,
                heightUnit = args.strArg("height_unit") ?: "cm"
            )
            "calculate_loan_emi" -> ExtendedLifeMathToolkit.calculateLoanEmi(
                principal = args.doubleArg("principal") ?: 0.0,
                annualRatePercent = args.doubleArg("annual_rate_percent") ?: 0.0,
                tenureMonths = args.intArg("tenure_months") ?: 0
            )
            "calculate_tip_and_split" -> ExtendedLifeMathToolkit.calculateTipAndSplit(
                billAmount = args.doubleArg("bill_amount") ?: 0.0,
                tipPercent = args.doubleArg("tip_percent") ?: 10.0,
                taxPercent = args.doubleArg("tax_percent") ?: 0.0,
                splitCount = args.intArg("split_count") ?: 1
            )
            "calculate_discount_price" -> ExtendedLifeMathToolkit.calculateDiscountPrice(
                originalPrice = args.doubleArg("original_price") ?: 0.0,
                discountPercent = args.doubleArg("discount_percent") ?: 0.0,
                extraDiscountPercent = args.doubleArg("extra_discount_percent") ?: 0.0,
                taxPercent = args.doubleArg("tax_percent") ?: 0.0
            )
            "calculate_age_exact" -> ExtendedLifeMathToolkit.calculateAgeExact(
                birthDateStr = args.strArg("birth_date").orEmpty()
            )
            "calculate_date_difference" -> ExtendedLifeMathToolkit.calculateDateDifference(
                startDateStr = args.strArg("start_date") ?: "today",
                endDateStr = args.strArg("end_date") ?: "today",
                addDays = args.intArg("add_days")
            )
            "world_clock_convert" -> ExtendedLifeMathToolkit.worldClockConvert(
                targetZoneInput = args.strArg("target_zone").orEmpty(),
                sourceZoneInput = args.strArg("source_zone").orEmpty(),
                timeInput = args.strArg("time_string").orEmpty()
            )
            "count_business_days" -> ExtendedLifeMathToolkit.countBusinessDays(
                startDateStr = args.strArg("start_date").orEmpty(),
                endDateStr = args.strArg("end_date").orEmpty(),
                weekendPattern = args.strArg("weekend_pattern") ?: "FRI_SAT"
            )
            "calculate_gpa_cgpa" -> ExtendedLifeMathToolkit.calculateGpaCgpa(
                gradesCsv = args.strArg("grades").orEmpty(),
                creditsCsv = args.strArg("credits").orEmpty(),
                scale = args.doubleArg("scale") ?: 4.0
            )
            "calculate_compound_interest" -> ExtendedLifeMathToolkit.calculateCompoundInterest(
                principal = args.doubleArg("principal") ?: 0.0,
                monthlyContribution = args.doubleArg("monthly_contribution") ?: 0.0,
                annualRatePercent = args.doubleArg("annual_rate_percent") ?: 0.0,
                years = args.doubleArg("years") ?: 0.0,
                compoundsPerYear = args.intArg("compounds_per_year") ?: 12
            )

            // 21..30: Productivity, Planning & Bilingual Text
            "analyze_text_stats" -> ExtendedTextDevToolkit.analyzeTextStats(
                text = args.strArg("text").orEmpty()
            )
            "transform_text_case" -> ExtendedTextDevToolkit.transformTextCase(
                text = args.strArg("text").orEmpty(),
                style = args.strArg("style") ?: "uppercase"
            )
            "find_and_replace_text" -> ExtendedTextDevToolkit.findAndReplaceText(
                text = args.strArg("text").orEmpty(),
                find = args.strArg("find").orEmpty(),
                replaceWith = args.strArg("replace_with").orEmpty(),
                useRegex = args.boolArg("use_regex") ?: false,
                ignoreCase = args.boolArg("ignore_case") ?: false
            )
            "deduplicate_and_sort_lines" -> ExtendedTextDevToolkit.deduplicateAndSortLines(
                text = args.strArg("text").orEmpty(),
                sortOrder = args.strArg("sort_order") ?: "asc",
                removeEmpty = args.boolArg("remove_empty") ?: true,
                numberLines = args.boolArg("number_lines") ?: false
            )
            "generate_pomodoro_plan" -> ExtendedTextDevToolkit.generatePomodoroPlan(
                tasksCsv = args.strArg("tasks_csv").orEmpty(),
                focusMinutes = args.intArg("focus_minutes") ?: 25,
                breakMinutes = args.intArg("break_minutes") ?: 5,
                startFirstTimer = args.boolArg("start_first_timer") ?: false,
                alarmTimerManager = alarmTimerManager
            )
            "create_checklist_from_items" -> ExtendedTextDevToolkit.createChecklistFromItems(
                itemsText = args.strArg("items_text").orEmpty(),
                details = args.strArg("details").orEmpty(),
                asNotes = args.boolArg("as_notes") ?: false,
                agentTaskRepository = agentTaskRepository
            )
            "export_notes_and_tasks_summary" -> ExtendedTextDevToolkit.exportNotesAndTasksSummary(
                includeCompleted = args.boolArg("include_completed") ?: false,
                copyToClipboard = args.boolArg("copy_to_clipboard") ?: true,
                deviceCommandEngine = deviceCommandEngine,
                agentTaskRepository = agentTaskRepository,
                reminderScheduler = reminderScheduler
            )
            "convert_number_words" -> ExtendedTextDevToolkit.convertNumberWords(
                numberValue = args.longArg("number_value") ?: 0L,
                language = args.strArg("language") ?: "en"
            )
            "generate_meeting_agenda" -> ExtendedTextDevToolkit.generateMeetingAgenda(
                topic = args.strArg("topic").orEmpty(),
                durationMinutes = args.intArg("duration_minutes") ?: 30,
                goalsCsv = args.strArg("goals_csv").orEmpty()
            )
            "convert_bengali_english_digits" -> ExtendedTextDevToolkit.convertBengaliEnglishDigits(
                text = args.strArg("text").orEmpty(),
                direction = args.strArg("direction") ?: "en_to_bn"
            )

            // 31..40: Developer, Encoding & Security
            "generate_secure_password" -> ExtendedTextDevToolkit.generateSecurePassword(
                length = args.intArg("length") ?: 16,
                includeSymbols = args.boolArg("include_symbols") ?: true,
                includeNumbers = args.boolArg("include_numbers") ?: true,
                includeUppercase = args.boolArg("include_uppercase") ?: true,
                count = args.intArg("count") ?: 1
            )
            "generate_uuid_batch" -> ExtendedTextDevToolkit.generateUuidBatch(
                count = args.intArg("count") ?: 1,
                uppercase = args.boolArg("uppercase") ?: false,
                compact = args.boolArg("compact") ?: false
            )
            "compute_text_hash" -> ExtendedTextDevToolkit.computeTextHash(
                text = args.strArg("text").orEmpty(),
                algorithm = args.strArg("algorithm") ?: "SHA-256"
            )
            "encode_decode_base64" -> ExtendedTextDevToolkit.encodeDecodeBase64(
                text = args.strArg("text").orEmpty(),
                mode = args.strArg("mode") ?: "encode",
                urlSafe = args.boolArg("url_safe") ?: false
            )
            "encode_decode_url" -> ExtendedTextDevToolkit.encodeDecodeUrl(
                text = args.strArg("text").orEmpty(),
                mode = args.strArg("mode") ?: "encode"
            )
            "format_or_validate_json" -> ExtendedTextDevToolkit.formatOrValidateJson(
                jsonText = args.strArg("json_text").orEmpty(),
                action = args.strArg("action") ?: "format",
                indentSpaces = args.intArg("indent_spaces") ?: 2
            )
            "decode_jwt_claims" -> ExtendedTextDevToolkit.decodeJwtClaims(
                token = args.strArg("token").orEmpty()
            )
            "test_regex_pattern" -> ExtendedTextDevToolkit.testRegexPattern(
                pattern = args.strArg("pattern").orEmpty(),
                inputText = args.strArg("input_text").orEmpty(),
                ignoreCase = args.boolArg("ignore_case") ?: false
            )
            "convert_number_base" -> ExtendedTextDevToolkit.convertNumberBase(
                value = args.strArg("value").orEmpty(),
                fromBase = args.intArg("from_base") ?: 10,
                toBase = args.intArg("to_base") ?: 16
            )
            "convert_color_codes" -> ExtendedTextDevToolkit.convertColorCodes(
                colorInput = args.strArg("color_input").orEmpty()
            )

            // 41..50: Random, Timestamps, Links, Share, Store, Currency & QR
            "roll_dice_or_pick_random" -> ExtendedLifeMathToolkit.rollDiceOrPickRandom(
                mode = args.strArg("mode") ?: "dice",
                optionsCsv = args.strArg("options_csv").orEmpty(),
                minVal = args.intArg("min_val") ?: 1,
                maxVal = args.intArg("max_val") ?: 100,
                diceExpr = args.strArg("dice_expr") ?: "1d6"
            )
            "convert_unix_timestamp" -> ExtendedLifeMathToolkit.convertUnixTimestamp(
                timestampInput = args.strArg("timestamp").orEmpty(),
                dateIsoInput = args.strArg("date_iso").orEmpty(),
                unit = args.strArg("unit") ?: "auto"
            )
            "parse_and_clean_url" -> ExtendedDeviceToolkit.parseAndCleanUrl(
                rawUrl = args.strArg("url").orEmpty()
            )
            "generate_whatsapp_direct_link" -> ExtendedDeviceToolkit.generateWhatsappDirectLink(
                context = ctx,
                deviceCommandEngine = deviceCommandEngine,
                phoneOrName = args.strArg("phone_or_name").orEmpty(),
                messageText = args.strArg("message").orEmpty(),
                openLink = args.boolArg("open_link") ?: false
            )
            "share_text_intent" -> ExtendedDeviceToolkit.shareTextIntent(
                context = ctx,
                text = args.strArg("text").orEmpty(),
                subject = args.strArg("subject").orEmpty()
            )
            "open_play_store_search" -> ExtendedDeviceToolkit.openPlayStoreSearch(
                context = ctx,
                query = args.strArg("query").orEmpty()
            )
            "calculate_fuel_trip_cost" -> ExtendedLifeMathToolkit.calculateFuelTripCost(
                distanceKm = args.doubleArg("distance_km") ?: 0.0,
                efficiencyKmPerL = args.doubleArg("efficiency_km_per_l") ?: 0.0,
                fuelPricePerL = args.doubleArg("fuel_price_per_l") ?: 0.0,
                passengers = args.intArg("passengers") ?: 1
            )
            "check_website_status" -> ExtendedDeviceToolkit.checkWebsiteStatus(
                okHttpClient = httpClient,
                rawUrl = args.strArg("url").orEmpty()
            )
            "convert_currency_live" -> ExtendedDeviceToolkit.convertCurrencyLive(
                okHttpClient = httpClient,
                amount = args.doubleArg("amount") ?: 0.0,
                fromCurrency = args.strArg("from_currency") ?: "USD",
                toCurrency = args.strArg("to_currency") ?: "BDT"
            )
            "generate_qr_payload" -> ExtendedDeviceToolkit.generateQrPayload(
                type = args.strArg("type") ?: "text",
                primaryValue = args.strArg("primary_value").orEmpty(),
                secondaryValue = args.strArg("secondary_value").orEmpty(),
                encryption = args.strArg("encryption") ?: "WPA"
            )
            else -> null
        }
    }

    private fun Map<String, JsonElement>.strArg(key: String): String? {
        val prim = (this[key] as? JsonPrimitive) ?: return null
        if (prim is kotlinx.serialization.json.JsonNull) return null
        return prim.content
    }

    private fun Map<String, JsonElement>.boolArg(key: String): Boolean? {
        val prim = (this[key] as? JsonPrimitive) ?: return null
        if (prim is kotlinx.serialization.json.JsonNull) return null
        prim.booleanOrNull?.let { return it }
        return when (prim.content.trim().lowercase(java.util.Locale.US)) {
            "true", "yes", "on", "1" -> true
            "false", "no", "off", "0" -> false
            else -> null
        }
    }

    private fun Map<String, JsonElement>.intArg(key: String): Int? {
        val prim = (this[key] as? JsonPrimitive) ?: return null
        if (prim is kotlinx.serialization.json.JsonNull) return null
        prim.intOrNull?.let { return it }
        prim.doubleOrNull?.let { return it.toInt() }
        val normalized = com.example.tools.SmartUtilityEngine.normalizeDigits(prim.content)
            .trim()
            .removeSuffix("%")
            .replace(",", "")
        return normalized.toIntOrNull() ?: normalized.toDoubleOrNull()?.toInt()
    }

    private fun Map<String, JsonElement>.longArg(key: String): Long? {
        val prim = (this[key] as? JsonPrimitive) ?: return null
        if (prim is kotlinx.serialization.json.JsonNull) return null
        prim.longOrNull?.let { return it }
        prim.doubleOrNull?.let { return it.toLong() }
        val normalized = com.example.tools.SmartUtilityEngine.normalizeDigits(prim.content)
            .trim()
            .replace(",", "")
        return normalized.toLongOrNull() ?: normalized.toDoubleOrNull()?.toLong()
    }

    private fun Map<String, JsonElement>.doubleArg(key: String): Double? {
        val prim = (this[key] as? JsonPrimitive) ?: return null
        if (prim is kotlinx.serialization.json.JsonNull) return null
        prim.doubleOrNull?.let { return it }
        val normalized = com.example.tools.SmartUtilityEngine.normalizeDigits(prim.content)
            .trim()
            .removeSuffix("%")
            .replace(",", "")
        return normalized.toDoubleOrNull()
    }
}
