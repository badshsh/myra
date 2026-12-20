package com.example.gemini

import com.example.brain.DynamicToolDescriptor
import com.example.brain.ToolParamType
import com.example.brain.ToolParameterSpec
import com.google.firebase.ai.type.FunctionDeclaration
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.Tool
import org.json.JSONArray
import org.json.JSONObject

object VoiceToolRegistry {

    data class BuiltInToolInfo(
        val name: String,
        val description: String,
        val parameters: List<ToolParameterSpec>
    )

    internal data class ToolEntry(
        val name: String,
        val description: String,
        val parameters: Map<String, Schema>,
        val optionalParameters: List<String> = emptyList(),
        val parameterSpecs: List<ToolParameterSpec> = emptyList()
    ) {
        fun toDeclaration() = FunctionDeclaration(
            name = name,
            description = description,
            parameters = parameters,
            optionalParameters = optionalParameters
        )

        fun toJsonObject(): JSONObject = JSONObject().apply {
            put("name", name)
            put("description", description)
            if (parameters.isNotEmpty()) {
                val propsJson = JSONObject()
                parameters.forEach { (paramName, schema) ->
                    propsJson.put(paramName, schemaToJson(schema))
                }
                val requiredKeys = parameters.keys.filterNot { it in optionalParameters }
                put("parameters", JSONObject().apply {
                    put("type", "OBJECT")
                    put("properties", propsJson)
                    if (requiredKeys.isNotEmpty()) {
                        put("required", JSONArray(requiredKeys))
                    }
                })
            }
        }
        fun toOpenAiToolObject(): JSONObject = JSONObject().apply {
            put("type", "function")
            put("function", JSONObject().apply {
                put("name", name)
                put("description", description)
                val propsJson = JSONObject()
                parameters.forEach { (paramName, schema) ->
                    propsJson.put(paramName, schemaToOpenAiJson(schema))
                }
                val requiredKeys = parameters.keys.filterNot { it in optionalParameters }
                put("parameters", JSONObject().apply {
                    put("type", "object")
                    put("properties", propsJson)
                    if (requiredKeys.isNotEmpty()) {
                        put("required", JSONArray(requiredKeys))
                    }
                })
            })
        }
    }

    private fun schemaToJson(schema: Schema): JSONObject = JSONObject().apply {
        put("type", schema.type)
        schema.description?.takeIf { it.isNotBlank() }?.let { put("description", it) }
        schema.format?.takeIf { it.isNotBlank() }?.let { put("format", it) }
        schema.nullable?.let { put("nullable", it) }
        schema.enum?.takeIf { it.isNotEmpty() }?.let { put("enum", JSONArray(it)) }
        schema.items?.let { put("items", schemaToJson(it)) }
        schema.properties?.takeIf { it.isNotEmpty() }?.let { props ->
            val nested = JSONObject()
            props.forEach { (k, v) -> nested.put(k, schemaToJson(v)) }
            put("properties", nested)
        }
        schema.required?.takeIf { it.isNotEmpty() }?.let { put("required", JSONArray(it)) }
    }

    private fun schemaToOpenAiJson(schema: Schema): JSONObject = JSONObject().apply {
        val normalizedType = when (schema.type.toString().uppercase()) {
            "INTEGER" -> "integer"
            "NUMBER" -> "number"
            "BOOLEAN" -> "boolean"
            "ARRAY" -> "array"
            "OBJECT" -> "object"
            else -> "string"
        }
        put("type", normalizedType)
        schema.description?.takeIf { it.isNotBlank() }?.let { put("description", it) }
        schema.enum?.takeIf { it.isNotEmpty() }?.let { put("enum", JSONArray(it)) }
        schema.items?.let { put("items", schemaToOpenAiJson(it)) }
        schema.properties?.takeIf { it.isNotEmpty() }?.let { props ->
            val nested = JSONObject()
            props.forEach { (k, v) -> nested.put(k, schemaToOpenAiJson(v)) }
            put("properties", nested)
        }
        schema.required?.takeIf { it.isNotEmpty() }?.let { put("required", JSONArray(it)) }
    }

    internal fun fn(
        name: String,
        description: String,
        parameters: Map<String, Schema> = emptyMap(),
        optionalParameters: List<String> = emptyList()
    ): ToolEntry {
        val specs = parameters.entries.map { (paramName, schema) ->
            val pType = when (schema.type.toString().uppercase()) {
                "BOOLEAN" -> ToolParamType.BOOLEAN
                "INTEGER" -> ToolParamType.INTEGER
                "NUMBER" -> ToolParamType.NUMBER
                else -> if (!schema.enum.isNullOrEmpty()) ToolParamType.ENUM else ToolParamType.STRING
            }
            ToolParameterSpec(
                name = paramName,
                type = pType,
                description = schema.description.orEmpty(),
                required = paramName !in optionalParameters,
                enumValues = schema.enum.orEmpty()
            )
        }
        return ToolEntry(name, description, parameters, optionalParameters, specs)
    }

    private val entries: List<ToolEntry> = listOf(
        fn(
            name = "control_flashlight",
            description = "Turn the device camera flashlight (torch) on or off and verify hardware state.",
            parameters = mapOf(
                "enabled" to Schema.boolean(description = "True to turn flashlight on, false to turn it off")
            ),
            optionalParameters = emptyList()
        ),
        fn(
            name = "get_device_status",
            description = "Inspect live Android device status: battery percentage/charging, wifi, bluetooth, network, volume, flashlight, device_admin, accessibility, dnd, brightness, or current date and time.",
            parameters = mapOf(
                "aspect" to Schema.enumeration(
                    values = listOf("battery", "wifi", "bluetooth", "network", "volume", "flashlight", "device_admin", "accessibility", "dnd", "brightness", "date_time"),
                    description = "Which device aspect to inspect (default: date_time)"
                )
            ),
            optionalParameters = emptyList()
        ),
        fn(
            name = "control_wifi",
            description = "Check Wi-Fi state or open the Android Wi-Fi quick toggle panel when the user asks to turn Wi-Fi on or off.",
            parameters = mapOf(
                "enable" to Schema.boolean(description = "Desired Wi-Fi state (true = on, false = off)")
            ),
            optionalParameters = emptyList()
        ),
        fn(
            name = "control_bluetooth",
            description = "Check Bluetooth permission/state or open Bluetooth enable/settings prompt when requested.",
            parameters = mapOf(
                "enable" to Schema.boolean(description = "Desired Bluetooth state (true = on, false = off)")
            ),
            optionalParameters = emptyList()
        ),
        fn(
            name = "set_device_volume",
            description = "Set a specific Android audio volume stream percentage (0-100) and verify the resulting level.",
            parameters = mapOf(
                "stream" to Schema.enumeration(
                    values = listOf("media", "alarm", "ring", "notification", "call"),
                    description = "Audio stream to adjust"
                ),
                "percent" to Schema.integer(description = "Target volume percentage from 0 to 100")
            ),
            optionalParameters = emptyList()
        ),
        fn(
            name = "set_screen_brightness",
            description = "Set Android screen brightness percentage (5-100) if Write Settings permission is granted, or open the permission screen.",
            parameters = mapOf(
                "percent" to Schema.integer(description = "Brightness percentage from 5 to 100")
            ),
            optionalParameters = emptyList()
        ),
        fn(
            name = "vibrate_device",
            description = "Trigger a short haptic vibration on the phone.",
            parameters = mapOf(
                "duration_ms" to Schema.integer(description = "Vibration duration in milliseconds (100-1000)")
            ),
            optionalParameters = listOf("duration_ms")
        ),
        fn(
            name = "lock_device",
            description = "Lock the phone screen immediately using MYRA Device Administrator permission, or open the Device Admin activation prompt if not enabled yet.",
            parameters = emptyMap(),
            optionalParameters = emptyList()
        ),
        fn(
            name = "control_device_toggle",
            description = "Turn a device feature on or off by voice command (including flashlight, wifi, bluetooth, dnd, silent_mode, vibrate_mode, mute_media, auto_brightness, auto_rotate, dark_mode, mobile_data, hotspot, location, airplane_mode, battery_saver, or nfc).",
            parameters = mapOf(
                "feature" to Schema.enumeration(
                    values = listOf(
                        "flashlight",
                        "wifi",
                        "bluetooth",
                        "dnd",
                        "silent_mode",
                        "vibrate_mode",
                        "mute_media",
                        "auto_brightness",
                        "auto_rotate",
                        "dark_mode",
                        "mobile_data",
                        "hotspot",
                        "location",
                        "airplane_mode",
                        "battery_saver",
                        "nfc"
                    ),
                    description = "Device feature or mode to toggle on or off"
                ),
                "enable" to Schema.boolean(description = "True to turn feature on, false to turn feature off")
            ),
            optionalParameters = emptyList()
        ),
        fn(
            name = "adjust_volume_step",
            description = "Step audio volume up, down, mute, or unmute cleanly for a given stream.",
            parameters = mapOf(
                "stream" to Schema.enumeration(
                    values = listOf("media", "alarm", "ring", "notification", "call"),
                    description = "Audio stream to adjust"
                ),
                "action" to Schema.enumeration(
                    values = listOf("up", "down", "mute", "unmute"),
                    description = "Volume step direction or mute state"
                )
            ),
            optionalParameters = emptyList()
        ),
        fn(
            name = "control_media_playback",
            description = "Control active music or video playback (play_pause, play, pause, next, previous, stop).",
            parameters = mapOf(
                "action" to Schema.enumeration(
                    values = listOf("play_pause", "play", "pause", "next", "previous", "stop"),
                    description = "Media playback control action"
                )
            ),
            optionalParameters = emptyList()
        ),
        fn(
            name = "facebook_post_action",
            description = "Fully automated voice-controlled Facebook action system via Accessibility Service: open Facebook (`open_facebook`), write & publish posts (`create_post`), upload/generate and publish photo posts (`create_photo_post`), like (`like`), react with Love/Care/Haha/Wow/Sad/Angry (`react`), comment (`comment`, `like_and_comment`), reply to a comment (`reply_comment`), share (`share`), open profile or page (`open_profile_or_page`), discover posts on a profile (`discover_posts`), find a post by position/keyword (`find_post`), open a matched post's comment section (`open_post_comments`), search posts/pages (`search_posts_or_pages`), read visible notifications (`read_notifications`), navigate feeds (`navigate_feed`, `scroll_next`, `scroll_previous`), or immediately stop automation (`stop`).",
            parameters = mapOf(
                "action" to Schema.enumeration(
                    values = listOf(
                        "open_facebook",
                        "create_post",
                        "create_photo_post",
                        "like",
                        "react",
                        "comment",
                        "like_and_comment",
                        "reply_comment",
                        "share",
                        "open_profile_or_page",
                        "discover_posts",
                        "find_post",
                        "open_post_comments",
                        "search_posts_or_pages",
                        "read_notifications",
                        "navigate_feed",
                        "scroll_next",
                        "scroll_previous",
                        "stop"
                    ),
                    description = "Social media automation action to execute"
                ),
                "post_text" to Schema.string(description = "Engaging post text to write and publish (or optional share caption). Generate an attractive status in the user's language if they ask for a morning/birthday/general post without dictating exact words."),
                "comment_text" to Schema.string(description = "Comment or reply text to write and submit"),
                "reaction" to Schema.enumeration(
                    values = listOf("like", "love", "care", "haha", "wow", "sad", "angry"),
                    description = "Reaction type when action is 'react'"
                ),
                "image_prompt" to Schema.string(description = "Optional visual English prompt to generate an AI image and attach to the post when the user asks for an image/picture with their post"),
                "attach_photo" to Schema.boolean(description = "True when user wants to attach their latest photo/selected image or generated image"),
                "target_name" to Schema.string(description = "Profile or Page name to open when action is 'open_profile_or_page' (or 'my profile')"),
                "query" to Schema.string(description = "Search query for Facebook posts, pages, or profiles"),
                "post_query" to Schema.string(description = "Target post descriptor such as 'first post', 'latest post', 'pinned post', or keywords inside the post"),
                "comment_target" to Schema.string(description = "Target comment author or keyword to reply to when action is 'reply_comment' (defaults to top visible comment)"),
                "prefer_non_pinned" to Schema.boolean(description = "True to skip pinned posts when locating the first/latest ordinary post on a profile"),
                "feed_section" to Schema.enumeration(
                    values = listOf("home", "videos", "scroll_next", "scroll_previous"),
                    description = "Feed navigation target when action is 'navigate_feed'"
                ),
                "confirmed" to Schema.boolean(description = "True when the user explicitly instructed publishing/commenting/replying/sharing or confirmed the public action")
            ),
            optionalParameters = listOf(
                "post_text",
                "comment_text",
                "reaction",
                "image_prompt",
                "attach_photo",
                "target_name",
                "query",
                "post_query",
                "comment_target",
                "prefer_non_pinned",
                "feed_section",
                "confirmed"
            )
        ),
        fn(
            name = "manage_social_automation",
            description = "Inspect or configure voice social media automation authorization policy, view verified social action history, or trigger emergency stop ('Myra Stop').",
            parameters = mapOf(
                "action" to Schema.enumeration(
                    values = listOf(
                        "get_policy",
                        "enable_auto_publish",
                        "disable_auto_publish",
                        "enable_confirmation",
                        "disable_confirmation",
                        "get_history",
                        "clear_history",
                        "emergency_stop"
                    ),
                    description = "Policy, history, or emergency stop control operation"
                )
            ),
            optionalParameters = emptyList()
        ),
        fn(
            name = "open_app",
            description = "Verify if an app is installed and launch it by name or package name.",
            parameters = mapOf(
                "app_name" to Schema.string(description = "Human app name like YouTube, WhatsApp, Camera, or Chrome")
            ),
            optionalParameters = emptyList()
        ),
        fn(
            name = "find_installed_apps",
            description = "Search launchable installed apps on this device matching a query.",
            parameters = mapOf(
                "query" to Schema.string(description = "Search term for app label or empty string for top apps")
            ),
            optionalParameters = emptyList()
        ),
        fn(
            name = "open_system_settings",
            description = "Open an Android system settings page such as wifi, bluetooth, sound, display, battery, battery_optimization, accessibility, assistant, notifications, alarms, or permissions.",
            parameters = mapOf(
                "section" to Schema.string(description = "Target settings page name")
            ),
            optionalParameters = emptyList()
        ),
        fn(
            name = "create_reminder",
            description = "Schedule a persistent reminder with optional recurrence (once, daily, weekly, monthly). Provide delay_minutes, time_expression (e.g. '7:30 PM'), OR hour and minute.",
            parameters = mapOf(
                "title" to Schema.string(description = "What to remind the user about"),
                "delay_minutes" to Schema.integer(description = "Minutes from now to trigger, e.g. 15"),
                "hour" to Schema.integer(description = "24-hour clock hour (0-23) if scheduling for a clock time"),
                "minute" to Schema.integer(description = "Minute of hour (0-59)"),
                "time_expression" to Schema.string(description = "Optional natural time string like '7:30 pm' or '21:15'"),
                "recurrence" to Schema.enumeration(
                    values = listOf("ONCE", "DAILY", "WEEKLY", "MONTHLY"),
                    description = "Optional recurrence frequency"
                )
            ),
            optionalParameters = listOf("delay_minutes", "hour", "minute", "time_expression", "recurrence")
        ),
        fn(
            name = "list_reminders",
            description = "List all currently active reminders.",
            parameters = emptyMap(),
            optionalParameters = emptyList()
        ),
        fn(
            name = "cancel_reminder",
            description = "Cancel an active reminder by title keyword, ID, or 'latest'.",
            parameters = mapOf(
                "query_or_latest" to Schema.string(description = "Reminder title keyword, ID, or 'latest'")
            ),
            optionalParameters = emptyList()
        ),
        fn(
            name = "set_alarm",
            description = "Schedule an Android alarm at a specific hour (0-23) and minute (0-59), or provide a natural time_expression like '6:30 am'.",
            parameters = mapOf(
                "hour" to Schema.integer(description = "24-hour clock hour 0-23"),
                "minute" to Schema.integer(description = "Minute 0-59"),
                "time_expression" to Schema.string(description = "Optional natural time string like '6:30 am' or '22:00'"),
                "label" to Schema.string(description = "Optional alarm label"),
                "repeating_daily" to Schema.boolean(description = "True to repeat every day")
            ),
            optionalParameters = listOf("hour", "minute", "time_expression", "label", "repeating_daily")
        ),
        fn(
            name = "start_timer",
            description = "Start a countdown timer for a number of seconds.",
            parameters = mapOf(
                "duration_seconds" to Schema.integer(description = "Duration in seconds (e.g. 300 for 5 minutes)"),
                "label" to Schema.string(description = "Optional timer label")
            ),
            optionalParameters = listOf("label")
        ),
        fn(
            name = "cancel_alarm_or_timer",
            description = "Cancel an active alarm or timer by label/ID or cancel the most recent one.",
            parameters = mapOf(
                "kind" to Schema.enumeration(
                    values = listOf("ALARM", "TIMER", "ANY"),
                    description = "Whether to cancel an alarm, timer, or either"
                ),
                "query_or_latest" to Schema.string(description = "Label keyword or 'latest'")
            ),
            optionalParameters = listOf("kind", "query_or_latest")
        ),
        fn(
            name = "list_alarms_and_timers",
            description = "List all currently active alarms and countdown timers.",
            parameters = emptyMap(),
            optionalParameters = emptyList()
        ),
        fn(
            name = "create_automation_rule",
            description = "Create a background event or scheduled automation rule (managed purely via voice). For example, announce today's date at 7 AM, or notify on low battery or charger connection.",
            parameters = mapOf(
                "name" to Schema.string(description = "Short descriptive rule name"),
                "trigger_type" to Schema.enumeration(
                    values = listOf(
                        "CHARGING_CONNECTED",
                        "CHARGING_DISCONNECTED",
                        "BATTERY_LOW",
                        "BATTERY_HIGH",
                        "BLUETOOTH_CONNECTED",
                        "BLUETOOTH_DISCONNECTED",
                        "WIFI_CONNECTED",
                        "NETWORK_OFFLINE",
                        "SCHEDULED_TIME",
                        "REMINDER_EVENT"
                    ),
                    description = "Event or schedule that fires this automation"
                ),
                "action_type" to Schema.enumeration(
                    values = listOf(
                        "ANNOUNCE_OR_NOTIFY",
                        "TOGGLE_FLASHLIGHT",
                        "OPEN_APP",
                        "SET_VOLUME",
                        "SAY_DATE_TIME_SUMMARY"
                    ),
                    description = "Action MYRA runs when the trigger fires"
                ),
                "action_payload" to Schema.string(description = "Optional message, app name, volume percent, or flashlight on/off"),
                "threshold_percent" to Schema.integer(description = "Battery percentage threshold for BATTERY_LOW or BATTERY_HIGH"),
                "hour" to Schema.integer(description = "24-hour clock hour (0-23) for SCHEDULED_TIME"),
                "minute" to Schema.integer(description = "Minute (0-59) for SCHEDULED_TIME")
            ),
            optionalParameters = listOf("action_payload", "threshold_percent", "hour", "minute")
        ),
        fn(
            name = "list_automation_rules",
            description = "List all voice-created automation rules and whether they are enabled.",
            parameters = emptyMap(),
            optionalParameters = emptyList()
        ),
        fn(
            name = "delete_automation_rule",
            description = "Delete an existing automation rule by name or ID.",
            parameters = mapOf(
                "query" to Schema.string(description = "Rule name keyword or ID")
            ),
            optionalParameters = emptyList()
        ),
        fn(
            name = "update_voice_settings",
            description = "Change MYRA's voice (Male/Female voice name or number), voice language (Bangla/English/Hindi), personality, response style, speaking speed, or custom prompt by voice command.",
            parameters = mapOf(
                "voice_query" to Schema.string(description = "Requested voice name or category like 'Puck', 'Aoede', 'male voice 2', 'female voice 1'"),
                "language" to Schema.string(description = "Requested voice language: English, Bangla, or Hindi"),
                "personality" to Schema.string(description = "Unified personality mode: Default, Caring, Friendly, Funny, Dramatic, Professional, AI Assistant, Teacher, Motivational, Calm, Sci-Fi, or Affectionate"),
                "response_style" to Schema.string(description = "Response style: SHORT, DETAILED, NATURAL, or ESSENTIAL_ONLY"),
                "speaking_speed" to Schema.double(description = "Speaking speed from 0.75 to 1.5"),
                "custom_prompt" to Schema.string(description = "New custom voice behavior prompt if explicitly dictated")
            ),
            optionalParameters = listOf("voice_query", "language", "personality", "response_style", "speaking_speed", "custom_prompt")
        ),
        fn(
            name = "manage_personality_mode",
            description = "Activate or inspect MYRA's centralized Personality Mode (Default, Caring, Friendly, Funny, Dramatic, Professional, AI Assistant, Teacher, Motivational, Calm, Sci-Fi, or Affectionate). Applies identically across Text Chat and Live Voice.",
            parameters = mapOf(
                "action" to Schema.enumeration(
                    values = listOf("set_mode", "get_active_mode"),
                    description = "Whether to switch to a requested personality mode or check which mode is currently locked"
                ),
                "mode" to Schema.string(description = "Target personality mode name, e.g. 'Default', 'Caring', 'Friendly', 'Funny', 'Dramatic', 'Professional', 'AI Assistant', 'Teacher', 'Motivational', 'Calm', 'Sci-Fi', or 'Affectionate'")
            ),
            optionalParameters = listOf("mode")
        ),
        fn(
            name = "search_contacts",
            description = "Search saved Android Contacts by name to look up phone numbers before calling, texting, or sending a WhatsApp message.",
            parameters = mapOf(
                "query" to Schema.string(description = "Contact name or partial name to search for")
            ),
            optionalParameters = emptyList()
        ),
        fn(
            name = "save_contact",
            description = "Save a new contact (full name, phone number, optional email/note) into Android Contacts and verify it was saved, with optional Contacts app form fallback if WRITE_CONTACTS is not granted.",
            parameters = mapOf(
                "name" to Schema.string(description = "Contact's full name"),
                "phone_number" to Schema.string(description = "Phone number with optional country code"),
                "email" to Schema.string(description = "Optional email address"),
                "note" to Schema.string(description = "Optional note"),
                "confirmed" to Schema.boolean(description = "Set true only after user confirmation"),
                "allow_intent_fallback" to Schema.boolean(description = "True to open pre-filled Android Contacts insert form if WRITE_CONTACTS permission is missing (default false)")
            ),
            optionalParameters = listOf("email", "note", "confirmed", "allow_intent_fallback")
        ),
        fn(
            name = "agent_communicate",
            description = "Call a saved contact by name or phone number, draft an SMS, start a WhatsApp message, or compose an email. Supports contact names directly (e.g. 'Mom', 'Sabbir').",
            parameters = mapOf(
                "action" to Schema.enumeration(
                    values = listOf("dial_call", "send_sms", "send_whatsapp", "send_email"),
                    description = "Communication action to initiate"
                ),
                "recipient" to Schema.string(description = "Contact name (e.g. 'Mom', 'Sabbir'), phone number, or email address"),
                "subject" to Schema.string(description = "Optional email subject"),
                "message" to Schema.string(description = "Optional SMS, WhatsApp, or email body text")
            ),
            optionalParameters = listOf("recipient", "subject", "message")
        ),
        fn(
            name = "schedule_calendar_event",
            description = "Open Android Calendar pre-filled to schedule a meeting, appointment, or event.",
            parameters = mapOf(
                "title" to Schema.string(description = "Event or meeting title"),
                "hour" to Schema.integer(description = "24-hour clock start hour (0-23)"),
                "minute" to Schema.integer(description = "Start minute (0-59)"),
                "day_offset" to Schema.integer(description = "Days from today (0 = today, 1 = tomorrow)"),
                "duration_minutes" to Schema.integer(description = "Event duration in minutes (default 60)"),
                "location" to Schema.string(description = "Optional meeting location or video link"),
                "description" to Schema.string(description = "Optional event notes"),
                "attendee_email" to Schema.string(description = "Optional attendee email address")
            ),
            optionalParameters = listOf("hour", "minute", "day_offset", "duration_minutes", "location", "description", "attendee_email")
        ),
        fn(
            name = "web_search",
            description = "Search the live internet for real-time facts, current events, weather, match scores, prices, documentation, or general web information and return live search results directly so MYRA can answer the user in voice or text. Set open_in_browser=true only if the user explicitly asks to open Chrome or a browser.",
            parameters = mapOf(
                "query" to Schema.string(description = "Search query in English, Bangla, or Banglish"),
                "open_in_browser" to Schema.boolean(description = "Optional: true only if user explicitly wants to open the web browser on screen; default false")
            ),
            optionalParameters = listOf("open_in_browser")
        ),
        fn(
            name = "get_latest_news",
            description = "Fetch today's real-time updated news headlines, breaking stories, and latest updates from live news feeds (Bangladesh, World, Tech, Sports, Cricket, Business, Entertainment, or any topic) so MYRA can read and summarize current news directly.",
            parameters = mapOf(
                "topic" to Schema.string(description = "Optional news topic or category such as 'top', 'bangladesh', 'world', 'technology', 'cricket', 'sports', 'business', or specific search keywords"),
                "language" to Schema.string(description = "Optional preferred news language or region such as 'auto', 'Bangla', 'English', or 'Hindi'")
            ),
            optionalParameters = listOf("topic", "language")
        ),
        fn(
            name = "agent_search_and_navigate",
            description = "Open a specific website URL in the browser, search Google Maps or start turn-by-turn navigation, open YouTube search list (`youtube_search`, ONLY when user explicitly says search rather than play), play music, or open a web search tab in Chrome. Whenever the user wants to PLAY any YouTube video or song, ALWAYS use `youtube_control` with `action='play_video'` instead.",
            parameters = mapOf(
                "mode" to Schema.enumeration(
                    values = listOf("web_search", "open_url", "maps_search", "navigate_to", "youtube_search", "play_music"),
                    description = "Discovery or navigation mode"
                ),
                "query" to Schema.string(description = "Search query, destination address/place, URL, or song/video name"),
                "travel_mode" to Schema.enumeration(
                    values = listOf("driving", "walking", "two_wheeler", "bicycling", "transit"),
                    description = "Optional travel mode for navigate_to directions"
                )
            ),
            optionalParameters = listOf("travel_mode")
        ),
        fn(
            name = "youtube_control",
            description = "Control the YouTube app directly: directly PLAY a requested video or song (`action='play_video'`, `query=...`), open YouTube (`open_youtube`), search videos (`search`), pause/resume playback (`play`/`pause`/`play_pause`), skip/previous video, forward/rewind, skip ads, like video, subscribe to channel, toggle fullscreen, or swipe to next YouTube Short.",
            parameters = mapOf(
                "action" to Schema.enumeration(
                    values = listOf(
                        "open_youtube",
                        "search",
                        "play_video",
                        "play",
                        "pause",
                        "play_pause",
                        "next",
                        "previous",
                        "forward",
                        "rewind",
                        "skip_ad",
                        "like",
                        "subscribe",
                        "fullscreen",
                        "next_short"
                    ),
                    description = "YouTube action to perform (use 'play_video' whenever user asks to play a song or video)"
                ),
                "query" to Schema.string(description = "Video title, channel, or song query when action is 'play_video' or 'search'")
            ),
            optionalParameters = listOf("query")
        ),
        fn(
            name = "manage_personal_tasks",
            description = "Manage the user's persistent personal to-do tasks and quick notes purely via voice.",
            parameters = mapOf(
                "action" to Schema.enumeration(
                    values = listOf("add_task", "complete_task", "list_tasks", "delete_task", "add_note", "list_notes", "delete_note"),
                    description = "Task or note management operation"
                ),
                "title" to Schema.string(description = "Task/note title or keyword to complete/delete"),
                "details" to Schema.string(description = "Optional extra notes or details")
            ),
            optionalParameters = listOf("title", "details")
        ),
        fn(
            name = "get_daily_briefing",
            description = "Compile a personalized daily agent briefing with current date & time, battery, connectivity, pending tasks, notes, active reminders, and scheduled alarms/timers.",
            parameters = emptyMap(),
            optionalParameters = emptyList()
        ),
        fn(
            name = "configure_low_battery_alert",
            description = "Enable or disable MYRA's background low-battery monitor or change the low-battery alert threshold percentage (5-50%).",
            parameters = mapOf(
                "enabled" to Schema.boolean(description = "True to enable low-battery background alerts, false to pause them"),
                "threshold_percent" to Schema.integer(description = "Battery percentage threshold (5 to 50) at which MYRA triggers low-battery alerts")
            ),
            optionalParameters = listOf("enabled", "threshold_percent")
        ),
        fn(
            name = "analyze_screen",
            description = "Read and analyze what is currently visible on the user's phone screen (or recent external app window / assist capture) using Accessibility Screen Analysis and optional screenshot capture.",
            parameters = mapOf(
                "focus" to Schema.enumeration(
                    values = listOf("summary", "read_text", "explain", "interactive_elements", "troubleshoot"),
                    description = "Type of screen analysis requested"
                ),
                "question" to Schema.string(description = "Specific question about what is on the user's screen"),
                "include_screenshot" to Schema.boolean(description = "True to attach a live visual screenshot when supported (default true)"),
                "open_settings_if_missing" to Schema.boolean(description = "True to open Accessibility Settings if no screen context is available yet (default true)")
            ),
            optionalParameters = listOf("focus", "question", "include_screenshot", "open_settings_if_missing")
        ),
        fn(
            name = "calculate_or_convert",
            description = "Evaluate mathematical expressions (arithmetic, Bangla/English digits, '18% of 2450', powers, sqrt, abs, log, ln, round) or convert units (temperature, length, weight, data, speed, time, area including sqft/sqm/acre/katha/bigha).",
            parameters = mapOf(
                "expression" to Schema.string(description = "Math expression or unit conversion query (e.g. '100 F to C', '5 bigha to sqft', 'sqrt(144) + 8')")
            ),
            optionalParameters = emptyList()
        ),
        fn(
            name = "manage_clipboard",
            description = "Read, copy text to, or clear the Android device clipboard.",
            parameters = mapOf(
                "action" to Schema.enumeration(
                    values = listOf("read", "copy", "clear"),
                    description = "Clipboard operation"
                ),
                "text" to Schema.string(description = "Text to copy into the clipboard when action is 'copy'")
            ),
            optionalParameters = listOf("text")
        ),
        fn(
            name = "run_smart_routine",
            description = "Execute a multi-step MYRA Smart Routine preset (MORNING_BRIEFING, FOCUS_MODE with 25-min timer + DND, SLEEP_NIGHT_MODE, BATTERY_SAVER_ROUTINE, or DRIVING_PREP).",
            parameters = mapOf(
                "routine" to Schema.enumeration(
                    values = listOf(
                        "MORNING_BRIEFING",
                        "FOCUS_MODE",
                        "SLEEP_NIGHT_MODE",
                        "BATTERY_SAVER_ROUTINE",
                        "DRIVING_PREP"
                    ),
                    description = "Smart Routine preset to run"
                )
            ),
            optionalParameters = emptyList()
        ),
        fn(
            name = "screen_interact",
            description = "Touch, click, long-press, scroll, type into an input box, or navigate Android screens (back, home, recents, notifications, quick_settings) via MYRA Accessibility Service. Works across any app or screen.",
            parameters = mapOf(
                "action" to Schema.enumeration(
                    values = listOf(
                        "click_element",
                        "tap_coordinates",
                        "long_press",
                        "scroll",
                        "type_text",
                        "back",
                        "home",
                        "recents",
                        "notifications",
                        "quick_settings"
                    ),
                    description = "Screen touch, input, scroll, or navigation action to perform"
                ),
                "target_text" to Schema.string(description = "Visible button/link/label/icon text or input field hint to click or focus (for click_element or type_text)"),
                "input_text" to Schema.string(description = "Text to type when action is 'type_text'"),
                "x_percent" to Schema.double(description = "Horizontal screen position 0-100 percent from left (for tap_coordinates or long_press)"),
                "y_percent" to Schema.double(description = "Vertical screen position 0-100 percent from top (for tap_coordinates or long_press)"),
                "direction" to Schema.enumeration(
                    values = listOf("down", "up", "left", "right", "top", "bottom"),
                    description = "Scroll or swipe direction when action is 'scroll'"
                ),
                "occurrence_index" to Schema.integer(description = "0-based match index if multiple identical labels exist on screen (default 0)"),
                "submit" to Schema.boolean(description = "True to press send/search/submit after typing text"),
                "verify_after" to Schema.boolean(description = "True to automatically verify screen UI transition/state after performing this touch or input action"),
                "expected_ui_hint" to Schema.string(description = "Optional visible text or screen label expected after this interaction when verify_after is true")
            ),
            optionalParameters = listOf("target_text", "input_text", "x_percent", "y_percent", "direction", "occurrence_index", "submit", "verify_after", "expected_ui_hint")
        ),
        fn(
            name = "generate_image",
            description = "Generate a high-quality AI photo/image from a prompt using MYRA's image engine (Nano Banana / Flow AI fallback) and save it locally on the user's phone (never synced to cloud).",
            parameters = mapOf(
                "prompt" to Schema.string(description = "Detailed visual English description of the photo or illustration to generate"),
                "aspect_ratio" to Schema.enumeration(
                    values = listOf("1:1", "16:9", "9:16", "4:3"),
                    description = "Optional image aspect ratio (default 1:1)"
                ),
                "style" to Schema.enumeration(
                    values = listOf("Natural", "Photoreal", "Anime", "3D Render", "Minimal", "Watercolor"),
                    description = "Optional visual art style preset (default Natural)"
                )
            ),
            optionalParameters = listOf("aspect_ratio", "style")
        ),
        fn(
            name = "generate_video",
            description = "Generate a smooth 6-second H.264 MP4 AI video clip from a prompt and save it locally on the user's phone (never synced to cloud).",
            parameters = mapOf(
                "prompt" to Schema.string(description = "Vivid English visual scene & motion prompt describing the video to generate"),
                "aspect_ratio" to Schema.enumeration(
                    values = listOf("16:9", "9:16", "1:1", "4:3"),
                    description = "Optional video aspect ratio (default 16:9)"
                )
            ),
            optionalParameters = listOf("aspect_ratio")
        ),
        fn(
            name = "propose_new_tool",
            description = "When the user asks for a custom automation or capability not covered by existing tools, propose a new reusable MYRA tool specification for owner review and approval.",
            parameters = mapOf(
                "capability_summary" to Schema.string(description = "Clear summary of the requested new capability or multi-step workflow"),
                "suggested_tool_name" to Schema.string(description = "Short human-friendly name for the proposed tool"),
                "user_request" to Schema.string(description = "Exact original user request triggering this capability gap")
            ),
            optionalParameters = listOf("suggested_tool_name")
        ),
        fn(
            name = "autonomous_screen_task",
            description = "Run MYRA's Gemini-powered Universal Visual Screen Intelligence loop (OBSERVE -> ANALYZE -> SCROLL/NAVIGATE -> INTERACT -> VERIFY) to accomplish multi-step goals in any open Android app while skipping Sponsored ads and confirming sensitive actions.",
            parameters = mapOf(
                "goal" to Schema.string(description = "Clear description of what the user wants to accomplish on the active screen or target app"),
                "max_steps" to Schema.integer(description = "Optional maximum navigation/interaction steps (default 6, max 10)"),
                "confirmed" to Schema.boolean(description = "Set true if the user already confirmed a sensitive action")
            ),
            optionalParameters = listOf("max_steps", "confirmed")
        ),
        fn(
            name = "diagnose_device_setting",
            description = "Diagnose why a device setting or feature is not working properly (e.g., no sound/muted/DND, Wi-Fi/Bluetooth issue, dim/locked display, battery drain, missing Accessibility/permissions), explain the root cause, and optionally apply an authorized fix with verification.",
            parameters = mapOf(
                "setting_area" to Schema.string(description = "Setting or problem area such as 'sound', 'wifi', 'bluetooth', 'display', 'battery', 'accessibility', or 'general'"),
                "issue_description" to Schema.string(description = "User's description of what is wrong"),
                "apply_fix" to Schema.boolean(description = "True to apply an authorized fix after checking/confirming"),
                "confirmed" to Schema.boolean(description = "True only after explicit user confirmation for important setting changes")
            ),
            optionalParameters = listOf("issue_description", "apply_fix", "confirmed")
        )
    ) + ExtendedToolDeclarations.buildEntries()

    @Volatile
    private var dynamicEntries: List<ToolEntry> = emptyList()

    @Volatile
    private var disabledBuiltInNames: Set<String> = emptySet()

    @Volatile
    private var customDescriptions: Map<String, String> = emptyMap()

    fun builtInToolsInfo(): List<BuiltInToolInfo> = entries.map { entry ->
        BuiltInToolInfo(
            name = entry.name,
            description = customDescriptions[entry.name] ?: entry.description,
            parameters = entry.parameterSpecs
        )
    }

    fun isBuiltInToolName(name: String): Boolean = entries.any { it.name == name }

    fun syncDynamicConfiguration(
        approvedDynamicTools: List<DynamicToolDescriptor>,
        disabledBuiltIns: Set<String>,
        descriptionOverrides: Map<String, String> = emptyMap()
    ) {
        disabledBuiltInNames = disabledBuiltIns
        customDescriptions = descriptionOverrides
        dynamicEntries = approvedDynamicTools
            .filter { it.isEnabled && !isBuiltInToolName(it.toolId) }
            .map { tool ->
                val paramMap = linkedMapOf<String, Schema>()
                val optList = mutableListOf<String>()
                tool.parameters.forEach { spec ->
                    val schema = when (spec.type) {
                        ToolParamType.BOOLEAN -> Schema.boolean(description = spec.description)
                        ToolParamType.INTEGER -> Schema.integer(description = spec.description)
                        ToolParamType.NUMBER -> Schema.double(description = spec.description)
                        ToolParamType.ENUM -> if (spec.enumValues.isNotEmpty()) {
                            Schema.enumeration(values = spec.enumValues, description = spec.description)
                        } else {
                            Schema.string(description = spec.description)
                        }
                        ToolParamType.STRING -> Schema.string(description = spec.description)
                    }
                    paramMap[spec.name] = schema
                    if (!spec.required) optList += spec.name
                }
                ToolEntry(
                    name = tool.toolId,
                    description = tool.description,
                    parameters = paramMap,
                    optionalParameters = optList,
                    parameterSpecs = tool.parameters
                )
            }
    }

    private fun activeEntries(): List<ToolEntry> {
        val disabled = disabledBuiltInNames
        val descMap = customDescriptions
        val builtIns = entries.filterNot { it.name in disabled }.map { entry ->
            val override = descMap[entry.name]
            if (!override.isNullOrBlank()) entry.copy(description = override) else entry
        }
        return builtIns + dynamicEntries
    }

    val declarations: List<FunctionDeclaration>
        get() = activeEntries().map { it.toDeclaration() }

    val voiceTool: Tool
        get() = Tool.functionDeclarations(declarations)

    fun jsonDeclarations(): JSONArray = JSONArray().apply {
        activeEntries().forEach { put(it.toJsonObject()) }
    }

    fun openAiToolsJsonArray(): JSONArray = JSONArray().apply {
        activeEntries().forEach { put(it.toOpenAiToolObject()) }
    }
}
