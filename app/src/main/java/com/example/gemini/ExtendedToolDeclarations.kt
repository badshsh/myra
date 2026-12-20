package com.example.gemini

import com.google.firebase.ai.type.Schema

/**
 * 50 modular real-world utility, hardware, finance, productivity, developer, and web/link tools
 * appended seamlessly to [VoiceToolRegistry].
 */
internal object ExtendedToolDeclarations {

    fun buildEntries(): List<VoiceToolRegistry.ToolEntry> = listOf(
        // --- 1..10: Device Hardware, Storage, System & Diagnostics ---
        VoiceToolRegistry.fn(
            name = "get_storage_info",
            description = "Inspect Android internal storage capacity: total GB, free GB, used GB, and percentage full."
        ),
        VoiceToolRegistry.fn(
            name = "get_memory_ram_info",
            description = "Check real Android device RAM usage (total MB, available MB, used percentage, low-memory alert state, and MYRA app heap usage)."
        ),
        VoiceToolRegistry.fn(
            name = "get_device_hardware_info",
            description = "Get device manufacturer, model, Android OS version, API level, CPU core count, ABI architectures, and system uptime."
        ),
        VoiceToolRegistry.fn(
            name = "get_display_info",
            description = "Inspect phone screen resolution in pixels and dp, density DPI, display refresh rate (Hz), and orientation."
        ),
        VoiceToolRegistry.fn(
            name = "list_available_sensors",
            description = "List real physical hardware sensors available on the phone (e.g., accelerometer, gyroscope, magnetometer, light, proximity).",
            parameters = mapOf(
                "filter" to Schema.string(description = "Optional keyword to filter sensor names (e.g. 'gyro', 'light', 'step')")
            ),
            optionalParameters = listOf("filter")
        ),
        VoiceToolRegistry.fn(
            name = "get_installed_app_details",
            description = "Inspect version name, package ID, target SDK, and last update timestamp for an installed launchable app.",
            parameters = mapOf(
                "app_name" to Schema.string(description = "App display name (e.g. WhatsApp, Chrome) or package name")
            )
        ),
        VoiceToolRegistry.fn(
            name = "check_app_permissions",
            description = "Audit all MYRA Android runtime and special permissions (microphone, camera, contacts, phone, notifications, accessibility, DND, device admin, overlay) and report what is granted or missing.",
            parameters = mapOf(
                "filter" to Schema.enumeration(
                    values = listOf("all", "missing", "granted"),
                    description = "Optional filter: 'all', 'missing', or 'granted'"
                )
            ),
            optionalParameters = listOf("filter")
        ),
        VoiceToolRegistry.fn(
            name = "get_battery_health_details",
            description = "Read detailed real Android battery telemetry including percentage, health condition, temperature (°C), voltage (mV), battery technology, and charger source."
        ),
        VoiceToolRegistry.fn(
            name = "set_screen_timeout",
            description = "Read or set the phone display auto screen-off timeout in seconds (15 to 1800s). Omit timeout_seconds to inspect the current timeout.",
            parameters = mapOf(
                "timeout_seconds" to Schema.integer(description = "Target screen-off timeout in seconds (e.g. 30, 60, 120, 300)")
            ),
            optionalParameters = listOf("timeout_seconds")
        ),
        VoiceToolRegistry.fn(
            name = "play_sound_signal",
            description = "Play an audible sound chime, beep ping, speaker test tone, or emergency alert tone on the phone.",
            parameters = mapOf(
                "signal_type" to Schema.enumeration(
                    values = listOf("chime", "ping", "speaker_test", "sos_tone"),
                    description = "Tone type to play"
                ),
                "duration_ms" to Schema.integer(description = "Duration in milliseconds (150-1500, default 450)")
            ),
            optionalParameters = listOf("signal_type", "duration_ms")
        ),

        // --- 11..20: Finance, Health, Dates, Timezones & Daily Life ---
        VoiceToolRegistry.fn(
            name = "calculate_bmi",
            description = "Calculate Body Mass Index (BMI), WHO health category, and healthy weight range from weight and height.",
            parameters = mapOf(
                "weight" to Schema.double(description = "Body weight numeric value"),
                "weight_unit" to Schema.enumeration(values = listOf("kg", "lbs"), description = "Weight unit (default kg)"),
                "height" to Schema.double(description = "Height numeric value (in cm, meters, feet, or inches)"),
                "height_unit" to Schema.enumeration(values = listOf("cm", "m", "ft", "in"), description = "Height unit (default cm)")
            ),
            optionalParameters = listOf("weight_unit", "height_unit")
        ),
        VoiceToolRegistry.fn(
            name = "calculate_loan_emi",
            description = "Calculate exact monthly loan/EMI installment, total interest payable, and total repayment amount.",
            parameters = mapOf(
                "principal" to Schema.double(description = "Loan principal amount"),
                "annual_rate_percent" to Schema.double(description = "Annual interest rate percentage (e.g. 9.5)"),
                "tenure_months" to Schema.integer(description = "Repayment duration in months (e.g. 24, 36, 60)")
            )
        ),
        VoiceToolRegistry.fn(
            name = "calculate_tip_and_split",
            description = "Calculate restaurant bill VAT/tax, tip, grand total, and per-person split share.",
            parameters = mapOf(
                "bill_amount" to Schema.double(description = "Base bill subtotal"),
                "tip_percent" to Schema.double(description = "Tip percentage (default 10)"),
                "tax_percent" to Schema.double(description = "Optional tax/VAT percentage (default 0)"),
                "split_count" to Schema.integer(description = "Number of people splitting the bill (default 1)")
            ),
            optionalParameters = listOf("tip_percent", "tax_percent", "split_count")
        ),
        VoiceToolRegistry.fn(
            name = "calculate_discount_price",
            description = "Compute sale price, total savings, optional stackable coupon discount, and tax on an item.",
            parameters = mapOf(
                "original_price" to Schema.double(description = "Original price before discount"),
                "discount_percent" to Schema.double(description = "Primary discount percentage"),
                "extra_discount_percent" to Schema.double(description = "Optional extra stackable discount percentage (default 0)"),
                "tax_percent" to Schema.double(description = "Optional sales tax/VAT percentage (default 0)")
            ),
            optionalParameters = listOf("extra_discount_percent", "tax_percent")
        ),
        VoiceToolRegistry.fn(
            name = "calculate_age_exact",
            description = "Calculate exact age (years, months, days), total days lived, birth weekday, and countdown to next birthday.",
            parameters = mapOf(
                "birth_date" to Schema.string(description = "Birth date in YYYY-MM-DD format (e.g. '1999-03-26')")
            )
        ),
        VoiceToolRegistry.fn(
            name = "calculate_date_difference",
            description = "Find exact days/weeks/months between two dates or add/subtract days from a starting date.",
            parameters = mapOf(
                "start_date" to Schema.string(description = "Start date in YYYY-MM-DD format or 'today'"),
                "end_date" to Schema.string(description = "End date in YYYY-MM-DD format or 'today' (optional when add_days is given)"),
                "add_days" to Schema.integer(description = "Optional positive or negative number of days to offset from start_date")
            ),
            optionalParameters = listOf("end_date", "add_days")
        ),
        VoiceToolRegistry.fn(
            name = "world_clock_convert",
            description = "Get live time in any global city/timezone or convert a time between cities/timezones (supports Dhaka, Chittagong, Sylhet, London, New York, Dubai, Doha, Riyadh, Tokyo, Kolkata, Karachi, Kuala Lumpur, Singapore, Sydney, UTC, etc.).",
            parameters = mapOf(
                "target_zone" to Schema.string(description = "Target city name or IANA timezone ID (e.g. 'London', 'Asia/Dhaka', 'New York')"),
                "source_zone" to Schema.string(description = "Optional source city/timezone (defaults to device local timezone)"),
                "time_string" to Schema.string(description = "Optional time to convert (e.g. '15:30' or '3:30 PM'); leave empty for current live time")
            ),
            optionalParameters = listOf("source_zone", "time_string")
        ),
        VoiceToolRegistry.fn(
            name = "count_business_days",
            description = "Count working business days and weekend days between two dates (supports Bangladesh FRI_SAT weekend, FRI_ONLY, or international SAT_SUN).",
            parameters = mapOf(
                "start_date" to Schema.string(description = "Start date YYYY-MM-DD (or DD/MM/YYYY)"),
                "end_date" to Schema.string(description = "End date YYYY-MM-DD (or DD/MM/YYYY)"),
                "weekend_pattern" to Schema.enumeration(
                    values = listOf("FRI_SAT", "SAT_SUN", "FRI_ONLY"),
                    description = "Weekend schedule (FRI_SAT for Bangladesh/Middle East, SAT_SUN for Western standard)"
                )
            ),
            optionalParameters = listOf("weekend_pattern")
        ),
        VoiceToolRegistry.fn(
            name = "calculate_gpa_cgpa",
            description = "Compute weighted or unweighted GPA/CGPA from grade points or letter grades (supports 4.0 university and 5.0 Bangladesh SSC/HSC grading scales).",
            parameters = mapOf(
                "grades" to Schema.string(description = "Comma-separated grades or points (e.g. '4.0, 3.75, A-, B+' or 'A+, A, A-')"),
                "credits" to Schema.string(description = "Optional comma-separated credit hours (e.g. '3, 3, 1.5, 3')"),
                "scale" to Schema.double(description = "Maximum scale (4.0 or 5.0; default 4.0)")
            ),
            optionalParameters = listOf("credits", "scale")
        ),
        VoiceToolRegistry.fn(
            name = "calculate_compound_interest",
            description = "Project savings/DPS/investment maturity value, total invested principal, and profit using compound interest.",
            parameters = mapOf(
                "principal" to Schema.double(description = "Initial deposit amount (0 if recurring-only)"),
                "monthly_contribution" to Schema.double(description = "Optional fixed monthly deposit amount (default 0)"),
                "annual_rate_percent" to Schema.double(description = "Annual interest/profit rate percentage"),
                "years" to Schema.double(description = "Investment duration in years"),
                "compounds_per_year" to Schema.integer(description = "Compounding periods per year (1=yearly, 4=quarterly, 12=monthly; default 12)")
            ),
            optionalParameters = listOf("monthly_contribution", "compounds_per_year")
        ),

        // --- 21..30: Productivity, Planning, Text & Bilingual Writing ---
        VoiceToolRegistry.fn(
            name = "analyze_text_stats",
            description = "Count words, characters (with/without spaces), sentences, paragraphs, and estimated reading and speaking times.",
            parameters = mapOf(
                "text" to Schema.string(description = "Text passage to inspect")
            )
        ),
        VoiceToolRegistry.fn(
            name = "transform_text_case",
            description = "Convert text casing or style between UPPERCASE, lowercase, Title Case, Sentence case, camelCase, snake_case, kebab-case, CONSTANT_CASE, or reverse.",
            parameters = mapOf(
                "text" to Schema.string(description = "Source text"),
                "style" to Schema.enumeration(
                    values = listOf("uppercase", "lowercase", "title_case", "sentence_case", "camel_case", "snake_case", "kebab_case", "constant_case", "reverse"),
                    description = "Target casing/style"
                )
            )
        ),
        VoiceToolRegistry.fn(
            name = "find_and_replace_text",
            description = "Perform literal or regular-expression find and replace across text and report replacement count.",
            parameters = mapOf(
                "text" to Schema.string(description = "Original text"),
                "find" to Schema.string(description = "Substring or regex pattern to find"),
                "replace_with" to Schema.string(description = "Replacement string"),
                "use_regex" to Schema.boolean(description = "True to treat 'find' as regex (default false)"),
                "ignore_case" to Schema.boolean(description = "True for case-insensitive matching (default false)")
            ),
            optionalParameters = listOf("use_regex", "ignore_case")
        ),
        VoiceToolRegistry.fn(
            name = "deduplicate_and_sort_lines",
            description = "Remove duplicate entries and sort lines alphabetically, reverse, or numerically, optionally numbering the output.",
            parameters = mapOf(
                "text" to Schema.string(description = "Newline or comma-separated list/lines"),
                "sort_order" to Schema.enumeration(
                    values = listOf("asc", "desc", "numeric", "reverse", "none"),
                    description = "Sorting order (default asc)"
                ),
                "remove_empty" to Schema.boolean(description = "Remove blank lines (default true)"),
                "number_lines" to Schema.boolean(description = "Prefix output with 1., 2., 3. (default false)")
            ),
            optionalParameters = listOf("sort_order", "remove_empty", "number_lines")
        ),
        VoiceToolRegistry.fn(
            name = "generate_pomodoro_plan",
            description = "Create a structured Pomodoro study/work schedule across tasks and optionally start the first focus countdown timer right away.",
            parameters = mapOf(
                "tasks_csv" to Schema.string(description = "Comma or newline-separated tasks to work through"),
                "focus_minutes" to Schema.integer(description = "Focus block minutes (default 25)"),
                "break_minutes" to Schema.integer(description = "Break minutes between blocks (default 5)"),
                "start_first_timer" to Schema.boolean(description = "True to start the first Pomodoro timer immediately (default false)")
            ),
            optionalParameters = listOf("focus_minutes", "break_minutes", "start_first_timer")
        ),
        VoiceToolRegistry.fn(
            name = "create_checklist_from_items",
            description = "Batch-add multiple pending tasks or quick notes into MYRA's persistent organizer from a comma/newline list.",
            parameters = mapOf(
                "items_text" to Schema.string(description = "Comma or newline-separated checklist items"),
                "details" to Schema.string(description = "Optional shared category/notes tag"),
                "as_notes" to Schema.boolean(description = "True to save as notes instead of checklist tasks (default false)")
            ),
            optionalParameters = listOf("details", "as_notes")
        ),
        VoiceToolRegistry.fn(
            name = "export_notes_and_tasks_summary",
            description = "Compile all pending tasks, optional completed tasks, saved notes, and active reminders into a Markdown summary and optionally copy it to the clipboard.",
            parameters = mapOf(
                "include_completed" to Schema.boolean(description = "Include completed tasks in summary (default false)"),
                "copy_to_clipboard" to Schema.boolean(description = "Copy formatted summary to Android clipboard (default true)")
            ),
            optionalParameters = listOf("include_completed", "copy_to_clipboard")
        ),
        VoiceToolRegistry.fn(
            name = "convert_number_words",
            description = "Spell out integers into English words, South Asian Lakh/Crore words, and Bengali numerals.",
            parameters = mapOf(
                "number_value" to Schema.integer(description = "Integer value to spell out"),
                "language" to Schema.string(description = "Preferred output emphasis: 'en' or 'bn'")
            ),
            optionalParameters = listOf("language")
        ),
        VoiceToolRegistry.fn(
            name = "generate_meeting_agenda",
            description = "Build a time-boxed meeting or study agenda allocated proportionally across discussion goals.",
            parameters = mapOf(
                "topic" to Schema.string(description = "Meeting or study topic"),
                "duration_minutes" to Schema.integer(description = "Total duration in minutes (default 30)"),
                "goals_csv" to Schema.string(description = "Optional comma-separated agenda points or goals")
            ),
            optionalParameters = listOf("duration_minutes", "goals_csv")
        ),
        VoiceToolRegistry.fn(
            name = "convert_bengali_english_digits",
            description = "Convert numbers inside text between Bangla digits (০-৯) and English digits (0-9).",
            parameters = mapOf(
                "text" to Schema.string(description = "Text containing numerals"),
                "direction" to Schema.enumeration(
                    values = listOf("en_to_bn", "bn_to_en"),
                    description = "Conversion direction: 'en_to_bn' or 'bn_to_en'"
                )
            )
        ),

        // --- 31..40: Developer, Security, Encoding & Color Toolkit ---
        VoiceToolRegistry.fn(
            name = "generate_secure_password",
            description = "Generate strong cryptographically random passwords with configurable length, symbols, digits, and entropy estimation.",
            parameters = mapOf(
                "length" to Schema.integer(description = "Password length (8-64, default 16)"),
                "include_symbols" to Schema.boolean(description = "Include special symbols (default true)"),
                "include_numbers" to Schema.boolean(description = "Include numbers (default true)"),
                "include_uppercase" to Schema.boolean(description = "Include uppercase letters (default true)"),
                "count" to Schema.integer(description = "How many passwords to generate (1-5, default 1)")
            ),
            optionalParameters = listOf("length", "include_symbols", "include_numbers", "include_uppercase", "count")
        ),
        VoiceToolRegistry.fn(
            name = "generate_uuid_batch",
            description = "Generate one or more cryptographically random v4 UUID strings.",
            parameters = mapOf(
                "count" to Schema.integer(description = "Number of UUIDs (1-20, default 1)"),
                "uppercase" to Schema.boolean(description = "Return uppercase UUIDs (default false)"),
                "compact" to Schema.boolean(description = "Omit hyphens if true (default false)")
            ),
            optionalParameters = listOf("count", "uppercase", "compact")
        ),
        VoiceToolRegistry.fn(
            name = "compute_text_hash",
            description = "Compute cryptographic digest hash (MD5, SHA-1, SHA-256, or SHA-512) for any text input.",
            parameters = mapOf(
                "text" to Schema.string(description = "Text to hash"),
                "algorithm" to Schema.enumeration(
                    values = listOf("SHA-256", "SHA-512", "SHA-1", "MD5"),
                    description = "Hash algorithm (default SHA-256)"
                )
            ),
            optionalParameters = listOf("algorithm")
        ),
        VoiceToolRegistry.fn(
            name = "encode_decode_base64",
            description = "Encode plain UTF-8 text to Base64 or decode Base64 strings back to text (supports URL-safe mode).",
            parameters = mapOf(
                "text" to Schema.string(description = "Input plain text or Base64 string"),
                "mode" to Schema.enumeration(values = listOf("encode", "decode"), description = "Operation mode"),
                "url_safe" to Schema.boolean(description = "Use URL-safe Base64 alphabet (default false)")
            ),
            optionalParameters = listOf("url_safe")
        ),
        VoiceToolRegistry.fn(
            name = "encode_decode_url",
            description = "Percent-encode or decode text and query parameters using UTF-8 URL encoding.",
            parameters = mapOf(
                "text" to Schema.string(description = "Text or encoded query string"),
                "mode" to Schema.enumeration(values = listOf("encode", "decode"), description = "Operation mode")
            )
        ),
        VoiceToolRegistry.fn(
            name = "format_or_validate_json",
            description = "Validate JSON syntax, pretty-format with custom indentation, minify, or inspect top-level JSON keys.",
            parameters = mapOf(
                "json_text" to Schema.string(description = "Raw JSON string"),
                "action" to Schema.enumeration(
                    values = listOf("format", "minify", "validate", "keys"),
                    description = "JSON action (default format)"
                ),
                "indent_spaces" to Schema.integer(description = "Indentation spaces for format (2-8, default 2)")
            ),
            optionalParameters = listOf("action", "indent_spaces")
        ),
        VoiceToolRegistry.fn(
            name = "decode_jwt_claims",
            description = "Inspect JWT header and payload claims offline and check whether the token has expired.",
            parameters = mapOf(
                "token" to Schema.string(description = "JWT token string (header.payload.signature)")
            )
        ),
        VoiceToolRegistry.fn(
            name = "test_regex_pattern",
            description = "Test a regular expression pattern against sample text and list all matches.",
            parameters = mapOf(
                "pattern" to Schema.string(description = "Regex pattern to test"),
                "input_text" to Schema.string(description = "Target text to search"),
                "ignore_case" to Schema.boolean(description = "Case-insensitive regex matching (default false)")
            ),
            optionalParameters = listOf("ignore_case")
        ),
        VoiceToolRegistry.fn(
            name = "convert_number_base",
            description = "Convert numbers across Binary (2), Octal (8), Decimal (10), Hexadecimal (16), or any radix 2-36.",
            parameters = mapOf(
                "value" to Schema.string(description = "Number value in source base (e.g. '255', 'FF', '10110')"),
                "from_base" to Schema.integer(description = "Source radix (2-36, default 10)"),
                "to_base" to Schema.integer(description = "Target radix (2-36, default 16)")
            ),
            optionalParameters = listOf("from_base", "to_base")
        ),
        VoiceToolRegistry.fn(
            name = "convert_color_codes",
            description = "Convert colors between Hex (#RGB / #RRGGBB), RGB, and HSL and recommend accessible White/Black foreground text contrast.",
            parameters = mapOf(
                "color_input" to Schema.string(description = "Hex color like '#3B82F6' or '#F53', or RGB like '59, 130, 246'")
            )
        ),

        // --- 41..50: Randomization, Web/Links, Android Intents, Currency & QR ---
        VoiceToolRegistry.fn(
            name = "roll_dice_or_pick_random",
            description = "Fair cryptographic random generator: roll NdM dice (e.g. '2d6', '1d20'), flip a coin, pick a random integer, or pick/shuffle comma-separated options.",
            parameters = mapOf(
                "mode" to Schema.enumeration(
                    values = listOf("dice", "coin", "range", "pick", "shuffle"),
                    description = "Randomization mode"
                ),
                "options_csv" to Schema.string(description = "Comma-separated choices for 'pick' or 'shuffle'"),
                "min_val" to Schema.integer(description = "Minimum integer for 'range' (default 1)"),
                "max_val" to Schema.integer(description = "Maximum integer for 'range' (default 100)"),
                "dice_expr" to Schema.string(description = "Dice expression like '1d6' or '2d20' for 'dice'")
            ),
            optionalParameters = listOf("options_csv", "min_val", "max_val", "dice_expr")
        ),
        VoiceToolRegistry.fn(
            name = "convert_unix_timestamp",
            description = "Convert Unix epoch timestamps (seconds or milliseconds) to human local/UTC time, or convert an ISO date into Unix epoch.",
            parameters = mapOf(
                "timestamp" to Schema.string(description = "Unix epoch timestamp string (optional if date_iso is supplied)"),
                "date_iso" to Schema.string(description = "ISO date/time such as '2026-12-18' or '2026-12-18T14:30:00'"),
                "unit" to Schema.enumeration(values = listOf("auto", "sec", "ms"), description = "Timestamp unit (default auto)")
            ),
            optionalParameters = listOf("timestamp", "date_iso", "unit")
        ),
        VoiceToolRegistry.fn(
            name = "parse_and_clean_url",
            description = "Parse a URL's components and strip tracking parameters such as utm_*, fbclid, gclid, igshid, and si.",
            parameters = mapOf(
                "url" to Schema.string(description = "Full URL to inspect and clean")
            )
        ),
        VoiceToolRegistry.fn(
            name = "generate_whatsapp_direct_link",
            description = "Create a direct wa.me WhatsApp chat link from a phone number or saved contact name (supports 11-digit BD numbers) and optionally open it.",
            parameters = mapOf(
                "phone_or_name" to Schema.string(description = "Phone number with country code (or 01... BD number / contact name)"),
                "message" to Schema.string(description = "Optional pre-filled chat message"),
                "open_link" to Schema.boolean(description = "True to immediately open WhatsApp with this chat (default false)")
            ),
            optionalParameters = listOf("message", "open_link")
        ),
        VoiceToolRegistry.fn(
            name = "share_text_intent",
            description = "Open Android's native Share Sheet so the user can send text, notes, links, or summaries to any installed app.",
            parameters = mapOf(
                "text" to Schema.string(description = "Text body to share"),
                "subject" to Schema.string(description = "Optional share title/subject")
            ),
            optionalParameters = listOf("subject")
        ),
        VoiceToolRegistry.fn(
            name = "open_play_store_search",
            description = "Open Google Play Store directly to search for a specific Android app or game.",
            parameters = mapOf(
                "query" to Schema.string(description = "App name or search keywords")
            )
        ),
        VoiceToolRegistry.fn(
            name = "calculate_fuel_trip_cost",
            description = "Calculate fuel liters required, total fuel cost, and per-person split for a journey.",
            parameters = mapOf(
                "distance_km" to Schema.double(description = "Trip distance in kilometers"),
                "efficiency_km_per_l" to Schema.double(description = "Vehicle mileage in km per liter"),
                "fuel_price_per_l" to Schema.double(description = "Fuel price per liter"),
                "passengers" to Schema.integer(description = "Number of people sharing the trip cost (default 1)")
            ),
            optionalParameters = listOf("passengers")
        ),
        VoiceToolRegistry.fn(
            name = "check_website_status",
            description = "Check whether a live website or domain is online, measure HTTP response latency, final redirected URL, and page title.",
            parameters = mapOf(
                "url" to Schema.string(description = "Website URL or domain (e.g. 'openai.com' or 'https://example.com')")
            )
        ),
        VoiceToolRegistry.fn(
            name = "convert_currency_live",
            description = "Convert money between real-world currencies (e.g. USD to BDT, EUR to BDT, SAR to BDT, INR to USD) using live internet exchange rates with automatic fallback.",
            parameters = mapOf(
                "amount" to Schema.double(description = "Amount of money to convert"),
                "from_currency" to Schema.string(description = "Source 3-letter currency code (e.g. USD, EUR, SAR, GBP, INR)"),
                "to_currency" to Schema.string(description = "Target 3-letter currency code (e.g. BDT, USD, EUR)")
            )
        ),
        VoiceToolRegistry.fn(
            name = "generate_qr_payload",
            description = "Generate a standard formatted QR code payload string for Wi-Fi sharing, vCard contacts, URLs, emails, phone numbers, or plain text.",
            parameters = mapOf(
                "type" to Schema.enumeration(
                    values = listOf("wifi", "vcard", "url", "email", "phone", "text"),
                    description = "QR payload format type"
                ),
                "primary_value" to Schema.string(description = "Main value: Wi-Fi SSID, contact name, URL, email, phone, or text"),
                "secondary_value" to Schema.string(description = "Optional: Wi-Fi password, contact phone, or email subject"),
                "encryption" to Schema.enumeration(
                    values = listOf("WPA", "WEP", "nopass"),
                    description = "Wi-Fi security type when type is 'wifi' (default WPA)"
                )
            ),
            optionalParameters = listOf("secondary_value", "encryption")
        )
    )
}
