package com.example.voice.commands

import com.example.alarms.AlarmTimerKind
import com.example.alarms.AlarmTimerManager
import com.example.automation.AutomationActionType
import com.example.automation.AutomationEngine
import com.example.automation.AutomationTriggerType
import com.example.data.repository.SettingsRepository
import com.example.device.DeviceActionResult
import com.example.device.DeviceCommandEngine
import com.example.domain.model.ThemeMode
import com.example.imagegen.ImageGenAspectRatio
import com.example.imagegen.ImageGenStylePreset
import com.example.imagegen.ImageGeneratorRepository
import com.example.personality.BehaviorProfileRepository
import com.example.personality.PersonalityMode
import com.example.personality.PersonalityModeManager
import com.example.reminders.ReminderRecurrence
import com.example.reminders.ReminderScheduler
import com.example.tasks.AgentItemType
import com.example.tasks.AgentTaskRepository
import com.example.videogen.VideoGeneratorRepository
import com.example.voice.personality.VoicePersonalityPreset
import com.example.voice.personality.VoiceResponseStyle
import com.example.voice.selection.VoiceCatalog
import com.example.tools.SmartUtilityEngine
import com.example.web.WebSearchAndNewsRepository
import android.graphics.Bitmap
import com.google.firebase.ai.type.FunctionCallPart
import com.google.firebase.ai.type.FunctionResponsePart
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

data class VoiceToolExecutionReport(
    val responsePart: FunctionResponsePart,
    val summaryNote: String,
    val requiresSessionRefresh: Boolean = false,
    val attachedImageBitmap: Bitmap? = null,
    val missingPermission: String? = null,
    val generatedMediaUri: String? = null,
    val generatedMediaIsVideo: Boolean = false,
    val generatedMediaTitle: String? = null
)

class VoiceToolExecutor(
    private val deviceCommandEngine: DeviceCommandEngine,
    private val reminderScheduler: ReminderScheduler,
    private val alarmTimerManager: AlarmTimerManager,
    private val automationEngine: AutomationEngine,
    private val settingsRepository: SettingsRepository,
    private val agentTaskRepository: AgentTaskRepository,
    private val personalityModeManager: PersonalityModeManager = PersonalityModeManager(
        settingsRepository,
        BehaviorProfileRepository()
    ),
    private val webSearchAndNewsRepository: WebSearchAndNewsRepository = WebSearchAndNewsRepository(OkHttpClient()),
    private val imageGeneratorRepository: ImageGeneratorRepository? = null,
    private val videoGeneratorRepository: VideoGeneratorRepository? = null,
    private val geminiTextService: com.example.gemini.GeminiTextService? = null,
    private val httpClient: OkHttpClient = OkHttpClient()
) {
    private val recentMutatingCalls = ConcurrentHashMap<String, Long>()

    @Volatile
    internal var visualDecisionOverride: (suspend (com.example.device.ScreenAnalysisResult, String, List<String>) -> com.example.brain.VisualScreenDecision?)? = null

    @Volatile
    internal var sensitiveConfirmHandler: (suspend (String, String) -> Boolean)? = null

    suspend fun execute(call: FunctionCallPart): VoiceToolExecutionReport {
        val name = call.name
        val args = call.args

        val isGetPersonality = name == "manage_personality_mode" &&
            args.strArg("action")?.equals("get_active_mode", ignoreCase = true) == true
        val isClipboardRead = name == "manage_clipboard" &&
            (args.strArg("action")?.lowercase() ?: "read") == "read"
        val isSocialReadOrStop = (name == "facebook_post_action" &&
            args.strArg("action")?.lowercase() in setOf(
                "stop", "read_notifications", "scroll_next", "scroll_previous",
                "find_post", "discover_posts", "open_post_comments"
            )) ||
            (name == "manage_social_automation" &&
                args.strArg("action")?.lowercase() in setOf("get_policy", "get_history", "emergency_stop"))
        val isReadOnlySettingDiagnosis = name == "diagnose_device_setting" && (args.boolArg("apply_fix") != true)
        val isScreenTimeoutRead = name == "set_screen_timeout" && (args.intArg("timeout_seconds") ?: 0) <= 0
        val isPomodoroPlanOnly = name == "generate_pomodoro_plan" && args.boolArg("start_first_timer") != true
        val isWhatsAppLinkOnly = name == "generate_whatsapp_direct_link" && args.boolArg("open_link") != true
        val isExportReadOnly = name == "export_notes_and_tasks_summary" && args.boolArg("copy_to_clipboard") == false
        val isBriefingRoutine = name == "run_smart_routine" &&
            (args.strArg("routine") ?: args.strArg("routine_id") ?: "MORNING_BRIEFING")
                .equals("MORNING_BRIEFING", ignoreCase = true)
        if (isMutatingCommand(name) &&
            !isGetPersonality &&
            !isClipboardRead &&
            !isSocialReadOrStop &&
            !isReadOnlySettingDiagnosis &&
            !isScreenTimeoutRead &&
            !isPomodoroPlanOnly &&
            !isWhatsAppLinkOnly &&
            !isExportReadOnly &&
            !isBriefingRoutine
        ) {
            val fingerprint = "$name:${args.entries.sortedBy { it.key }.joinToString(",") { "${it.key}=${it.value}" }}"
            val now = System.currentTimeMillis()
            val previous = recentMutatingCalls[fingerprint]
            if (previous != null && now - previous < DUPLICATE_COOLDOWN_MS) {
                val json = buildJsonObject {
                    put("success", false)
                    put("deduplicated", true)
                    put("message", "Ignored duplicate command '$name' within cooldown window.")
                }
                return VoiceToolExecutionReport(
                    responsePart = FunctionResponsePart(name, json, call.id),
                    summaryNote = "Skipped duplicate $name command."
                )
            }
            recentMutatingCalls[fingerprint] = now
        }

        var refreshVoiceSession = false
        var attachedScreenBitmap: Bitmap? = null
        var missingRuntimePermission: String? = null
        var generatedMediaUri: String? = null
        var generatedMediaIsVideo = false
        var generatedMediaTitle: String? = null
        val outcome: Pair<JsonObject, String> = when (name) {
            "control_flashlight" -> {
                val enabled = args.boolArg("enabled") ?: true
                val res = deviceCommandEngine.setFlashlight(enabled)
                res.toJson() to res.message
            }
            "get_device_status" -> {
                val aspect = args.strArg("aspect")?.lowercase().orEmpty()
                when (aspect) {
                    "battery" -> {
                        val threshold = settingsRepository.settingsFlow.first().lowBatteryThresholdPercent
                        deviceCommandEngine.getBatteryStatus(threshold).let { it.toJson() to it.message }
                    }
                    "wifi" -> deviceCommandEngine.getWifiStatus().let { it.toJson() to it.message }
                    "bluetooth" -> deviceCommandEngine.getBluetoothStatus().let { it.toJson() to it.message }
                    "network" -> deviceCommandEngine.getNetworkStatus().let { it.toJson() to it.message }
                    "volume" -> deviceCommandEngine.getVolumeStatus().let { it.toJson() to it.message }
                    "device_admin" -> deviceCommandEngine.getDeviceAdminStatus().let { it.toJson() to it.message }
                    "accessibility" -> deviceCommandEngine.getAccessibilityStatus().let { it.toJson() to it.message }
                    "dnd" -> deviceCommandEngine.getDndAndRingerStatus().let { it.toJson() to it.message }
                    "brightness" -> deviceCommandEngine.getBrightnessAndRotationStatus().let { it.toJson() to it.message }
                    "flashlight" -> {
                        val state = deviceCommandEngine.getFlashlightStatus()
                        val msg = "Flashlight status: $state."
                        buildJsonObject {
                            put("success", true)
                            put("verifiedState", state)
                            put("message", msg)
                        } to msg
                    }
                    else -> {
                        val formatted = SimpleDateFormat("EEEE, MMMM d, yyyy 'at' h:mm a", Locale.getDefault())
                            .format(Date())
                        val msg = "Current date and time: $formatted."
                        buildJsonObject {
                            put("success", true)
                            put("verifiedState", formatted)
                            put("message", msg)
                        } to msg
                    }
                }
            }
            "control_wifi" -> {
                val enable = args.boolArg("enable") ?: true
                val res = deviceCommandEngine.requestWifiChange(enable)
                res.toJson() to res.message
            }
            "control_bluetooth" -> {
                val enable = args.boolArg("enable") ?: true
                val res = deviceCommandEngine.requestBluetoothChange(enable)
                missingRuntimePermission = res.missingPermission
                res.toJson() to res.message
            }
            "set_device_volume" -> {
                val stream = args.strArg("stream") ?: "media"
                val percent = args.intArg("percent") ?: 50
                val res = deviceCommandEngine.setVolume(stream, percent)
                res.toJson() to res.message
            }
            "adjust_volume_step" -> {
                val stream = args.strArg("stream") ?: "media"
                val action = args.strArg("action") ?: "up"
                val res = deviceCommandEngine.adjustVolumeStep(stream, action)
                res.toJson() to res.message
            }
            "set_screen_brightness" -> {
                val percent = args.intArg("percent") ?: 60
                val res = deviceCommandEngine.setBrightness(percent)
                res.toJson() to res.message
            }
            "vibrate_device" -> {
                val ms = (args.intArg("duration_ms") ?: 250).toLong()
                val res = deviceCommandEngine.vibrate(ms)
                res.toJson() to res.message
            }
            "lock_device" -> {
                val res = deviceCommandEngine.lockDevice()
                res.toJson() to res.message
            }
            "control_media_playback" -> {
                val action = args.strArg("action") ?: "play_pause"
                val res = deviceCommandEngine.controlMediaPlayback(action)
                res.toJson() to res.message
            }
            "facebook_post_action" -> {
                val action = args.strArg("action") ?: "like"
                val postText = args.strArg("post_text").orEmpty()
                val commentText = args.strArg("comment_text").orEmpty()
                val reaction = args.strArg("reaction").orEmpty()
                val imagePrompt = args.strArg("image_prompt").orEmpty()
                val attachPhoto = args.boolArg("attach_photo") ?: false
                val targetName = args.strArg("target_name").orEmpty()
                val query = args.strArg("query").orEmpty()
                val postQuery = args.strArg("post_query").orEmpty()
                val commentTarget = args.strArg("comment_target").orEmpty()
                val preferNonPinned = args.boolArg("prefer_non_pinned") ?: false
                val feedSection = args.strArg("feed_section").orEmpty()
                val confirmed = args.boolArg("confirmed") ?: false
                val currentSettings = settingsRepository.settingsFlow.first()
                val res = deviceCommandEngine.performFacebookAction(
                    action = action,
                    commentText = commentText,
                    postText = postText,
                    reaction = reaction,
                    imagePrompt = imagePrompt,
                    attachPhoto = attachPhoto,
                    targetName = targetName,
                    query = query,
                    feedSection = feedSection,
                    confirmed = confirmed,
                    appSettings = currentSettings,
                    postQuery = postQuery,
                    commentTarget = commentTarget,
                    preferNonPinned = preferNonPinned
                )
                missingRuntimePermission = res.missingPermission
                res.toJson() to res.message
            }
            "manage_social_automation" -> {
                handleManageSocialAutomation(args.strArg("action") ?: "get_policy")
            }
            "youtube_control" -> {
                val action = args.strArg("action") ?: "open_youtube"
                val query = args.strArg("query").orEmpty()
                val res = deviceCommandEngine.controlYouTube(action = action, query = query)
                missingRuntimePermission = res.missingPermission
                res.toJson() to res.message
            }
            "control_device_toggle" -> {
                val feature = args.strArg("feature")?.lowercase().orEmpty()
                val enable = args.boolArg("enable") ?: true
                val res = when (feature) {
                    "flashlight", "torch" -> deviceCommandEngine.setFlashlight(enable)
                    "wifi" -> deviceCommandEngine.requestWifiChange(enable)
                    "bluetooth" -> deviceCommandEngine.requestBluetoothChange(enable)
                    "dnd", "do_not_disturb" -> deviceCommandEngine.setDoNotDisturb(enable)
                    "silent_mode", "silent" -> deviceCommandEngine.setRingerMode(if (enable) "silent" else "normal")
                    "vibrate_mode", "vibrate" -> deviceCommandEngine.setRingerMode(if (enable) "vibrate" else "normal")
                    "mute_media" -> deviceCommandEngine.adjustVolumeStep("media", if (enable) "mute" else "unmute")
                    "auto_brightness" -> deviceCommandEngine.setAutoBrightness(enable)
                    "auto_rotate", "rotation" -> deviceCommandEngine.setAutoRotate(enable)
                    "dark_mode" -> {
                        settingsRepository.setThemeMode(if (enable) ThemeMode.DARK else ThemeMode.LIGHT)
                        DeviceActionResult(
                            success = true,
                            verifiedState = if (enable) "dark" else "light",
                            message = if (enable) "MYRA Dark Mode turned on." else "MYRA Light Mode turned on."
                        )
                    }
                    else -> deviceCommandEngine.requestSystemPanelToggle(feature, enable)
                }
                missingRuntimePermission = res.missingPermission
                res.toJson() to res.message
            }
            "open_app" -> {
                val appName = args.strArg("app_name").orEmpty()
                val res = deviceCommandEngine.openApp(appName)
                res.toJson() to res.message
            }
            "find_installed_apps" -> {
                val query = args.strArg("query").orEmpty()
                val matches = deviceCommandEngine.findApps(query).take(10)
                val summary = if (matches.isEmpty()) {
                    "No installed launchable apps matched '$query'."
                } else {
                    "Found apps: " + matches.joinToString(", ") { it.label }
                }
                buildJsonObject {
                    put("success", true)
                    put("count", matches.size)
                    put("apps", matches.joinToString(", ") { "${it.label} (${it.packageName})" })
                    put("message", summary)
                } to summary
            }
            "open_system_settings" -> {
                val section = args.strArg("section").orEmpty()
                val res = deviceCommandEngine.openSystemSettings(section)
                res.toJson() to res.message
            }
            "create_reminder" -> {
                val title = args.strArg("title")?.takeIf { it.isNotBlank() } ?: "MYRA Reminder"
                val delayMinutes = args.intArg("delay_minutes")
                val parsedPair = AlarmTimerManager.parseFlexibleTime(args.strArg("time_expression"))
                val hour = args.intArg("hour") ?: parsedPair?.first
                val minute = args.intArg("minute") ?: parsedPair?.second
                val recStr = args.strArg("recurrence")?.uppercase()
                val recurrence = enumValues<ReminderRecurrence>()
                    .firstOrNull { it.name == recStr } ?: ReminderRecurrence.ONCE

                val triggerMillis = when {
                    delayMinutes != null && delayMinutes > 0 ->
                        System.currentTimeMillis() + delayMinutes * 60_000L
                    hour != null -> {
                        Calendar.getInstance().apply {
                            set(Calendar.HOUR_OF_DAY, hour.coerceIn(0, 23))
                            set(Calendar.MINUTE, (minute ?: 0).coerceIn(0, 59))
                            set(Calendar.SECOND, 0)
                            set(Calendar.MILLISECOND, 0)
                            if (timeInMillis <= System.currentTimeMillis()) {
                                add(Calendar.DAY_OF_YEAR, 1)
                            }
                        }.timeInMillis
                    }
                    else -> System.currentTimeMillis() + 10 * 60_000L
                }

                val scheduled = reminderScheduler.createAndSchedule(title, triggerMillis, recurrence)
                val whenStr = SimpleDateFormat("MMM d 'at' h:mm a", Locale.getDefault())
                    .format(Date(scheduled.item.triggerAtMillis))
                val msg = "Reminder '${scheduled.item.title}' scheduled for $whenStr (${recurrence.label})" +
                    if (!scheduled.exactScheduled) " using standard Android alarm timing (exact alarm permission not enabled)." else "."
                buildJsonObject {
                    put("success", true)
                    put("id", scheduled.item.id)
                    put("exact", scheduled.exactScheduled)
                    put("message", msg)
                } to msg
            }
            "list_reminders" -> {
                handleListReminders()
            }
            "cancel_reminder" -> {
                val q = args.strArg("query_or_latest").orEmpty().ifBlank { "latest" }
                val cancelled = if (q.equals("latest", ignoreCase = true) || q.equals("last", ignoreCase = true)) {
                    reminderScheduler.cancelLatest()
                } else {
                    reminderScheduler.cancelReminder(q)
                }
                val msg = if (cancelled != null) {
                    "Cancelled reminder '${cancelled.title}'."
                } else {
                    "No matching active reminder found for '$q'."
                }
                buildJsonObject {
                    put("success", cancelled != null)
                    put("message", msg)
                } to msg
            }
            "set_alarm" -> {
                val parsedPair = AlarmTimerManager.parseFlexibleTime(args.strArg("time_expression"))
                val hour = args.intArg("hour") ?: parsedPair?.first ?: 7
                val minute = args.intArg("minute") ?: parsedPair?.second ?: 0
                val label = args.strArg("label") ?: "MYRA Alarm"
                val repeat = args.boolArg("repeating_daily") ?: false
                val res = alarmTimerManager.setAlarm(
                    hour = hour,
                    minute = minute,
                    label = label,
                    repeatingDaily = repeat,
                    scheduleSystemClockApp = true
                )
                val whenStr = SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(res.item.triggerAtMillis))
                val targetApp = if (res.scheduledInClockApp) " in your Clock app" else ""
                val msg = "Alarm '${res.item.label}' set$targetApp for $whenStr" +
                    if (repeat) " repeating daily." else "."
                buildJsonObject {
                    put("success", true)
                    put("id", res.item.id)
                    put("exact", res.exactScheduled)
                    put("clockAppScheduled", res.scheduledInClockApp)
                    put("message", msg)
                } to msg
            }
            "start_timer" -> {
                val seconds = (args.intArg("duration_seconds") ?: 60).toLong()
                val label = args.strArg("label") ?: "MYRA Timer"
                val res = alarmTimerManager.startTimer(
                    durationSeconds = seconds,
                    label = label,
                    scheduleSystemClockApp = true
                )
                val targetApp = if (res.scheduledInClockApp) " in your Clock app" else ""
                val msg = "Started timer '${res.item.label}'$targetApp for ${formatDuration(seconds)}."
                buildJsonObject {
                    put("success", true)
                    put("id", res.item.id)
                    put("exact", res.exactScheduled)
                    put("clockAppScheduled", res.scheduledInClockApp)
                    put("message", msg)
                } to msg
            }
            "cancel_alarm_or_timer" -> {
                val kind = when (args.strArg("kind")?.uppercase()) {
                    "ALARM" -> AlarmTimerKind.ALARM
                    "TIMER" -> AlarmTimerKind.TIMER
                    else -> null
                }
                val q = args.strArg("query_or_latest").orEmpty().ifBlank { "latest" }
                val cancelled = if (q.equals("latest", ignoreCase = true) || q.equals("last", ignoreCase = true)) {
                    alarmTimerManager.cancelLast(kind)
                } else {
                    alarmTimerManager.cancelByIdOrLabel(q, kind)
                }
                val msg = if (cancelled != null) {
                    "Cancelled ${cancelled.kind.name.lowercase()} '${cancelled.label}'."
                } else {
                    "No matching active alarm or timer found."
                }
                buildJsonObject {
                    put("success", cancelled != null)
                    put("message", msg)
                } to msg
            }
            "list_alarms_and_timers" -> {
                val active = alarmTimerManager.listActive()
                val fmt = SimpleDateFormat("h:mm:ss a", Locale.getDefault())
                val msg = if (active.isEmpty()) {
                    "You have no active alarms or timers."
                } else {
                    "Active alarms/timers: " + active.joinToString("; ") {
                        "${it.kind.name.lowercase()} '${it.label}' at ${fmt.format(Date(it.triggerAtMillis))}"
                    }
                }
                buildJsonObject {
                    put("success", true)
                    put("count", active.size)
                    put("message", msg)
                } to msg
            }
            "create_automation_rule" -> {
                val ruleName = args.strArg("name").orEmpty().ifBlank { "Voice Automation" }
                val trigStr = args.strArg("trigger_type")?.uppercase().orEmpty()
                val actStr = args.strArg("action_type")?.uppercase().orEmpty()
                val trigger = enumValues<AutomationTriggerType>().firstOrNull { it.name == trigStr }
                    ?: AutomationTriggerType.SCHEDULED_TIME
                val action = enumValues<AutomationActionType>().firstOrNull { it.name == actStr }
                    ?: AutomationActionType.ANNOUNCE_OR_NOTIFY
                val rule = automationEngine.createRule(
                    name = ruleName,
                    triggerType = trigger,
                    thresholdPercent = args.intArg("threshold_percent"),
                    triggerHour = args.intArg("hour"),
                    triggerMinute = args.intArg("minute"),
                    actionType = action,
                    actionPayload = args.strArg("action_payload").orEmpty()
                )
                val msg = "Automation rule '${rule.name}' saved (${rule.triggerType.label} -> ${rule.actionType.label})."
                buildJsonObject {
                    put("success", true)
                    put("id", rule.id)
                    put("message", msg)
                } to msg
            }
            "list_automation_rules" -> {
                val rules = automationEngine.listRules()
                val msg = if (rules.isEmpty()) {
                    "No voice automation rules are configured yet."
                } else {
                    "Automation rules: " + rules.joinToString("; ") {
                        "${it.name} (${it.triggerType.label}, ${if (it.enabled) "enabled" else "paused"})"
                    }
                }
                buildJsonObject {
                    put("success", true)
                    put("count", rules.size)
                    put("message", msg)
                } to msg
            }
            "delete_automation_rule" -> {
                val q = args.strArg("query").orEmpty()
                val removed = automationEngine.deleteRule(q)
                val msg = if (removed != null) {
                    "Deleted automation rule '${removed.name}'."
                } else {
                    "No automation rule matched '$q'."
                }
                buildJsonObject {
                    put("success", removed != null)
                    put("message", msg)
                } to msg
            }
            "update_voice_settings" -> {
                val current = settingsRepository.settingsFlow.first()
                val changes = mutableListOf<String>()

                args.strArg("voice_query")?.takeIf { it.isNotBlank() }?.let { query ->
                    val matchedVoice = VoiceCatalog.resolveByVoiceCommand(query)
                    if (matchedVoice != null) {
                        settingsRepository.setSelectedVoiceName(matchedVoice.apiVoiceName)
                        changes += "voice switched to ${matchedVoice.displayName} (${matchedVoice.category.label})"
                        refreshVoiceSession = true
                    } else {
                        changes += "requested voice '$query' did not match an available MYRA Live voice"
                    }
                }

                args.strArg("language")?.takeIf { it.isNotBlank() }?.let { rawLang ->
                    val normalizedLang = when {
                        rawLang.contains("bangla", true) || rawLang.contains("bengali", true) -> "Bangla"
                        rawLang.contains("hindi", true) -> "Hindi"
                        else -> "English"
                    }
                    settingsRepository.updateVoiceLanguageSettings(
                        current.voiceLanguageSettings.copy(defaultLanguage = normalizedLang)
                    )
                    changes += "voice language set to $normalizedLang"
                    refreshVoiceSession = true
                }

                val rawPersonality = args.strArg("personality")?.trim().orEmpty()
                val resolvedUnifiedMode = if (rawPersonality.isNotBlank()) {
                    PersonalityMode.fromInput(rawPersonality) ?: enumValues<VoicePersonalityPreset>().firstOrNull {
                        it.name.equals(rawPersonality, true) || it.title.equals(rawPersonality, true)
                    }?.let { BehaviorProfileRepository.migrateLegacy(null, it.name) }
                } else {
                    null
                }
                if (resolvedUnifiedMode != null) {
                    val activation = personalityModeManager.activateMode(
                        resolvedUnifiedMode,
                        explicitUserAction = true
                    )
                    if (activation.success) {
                        changes += "personality set to ${resolvedUnifiedMode.displayName} (locked across Text & Voice)"
                        refreshVoiceSession = true
                    }
                }

                val newStyle = args.strArg("response_style")?.let { s ->
                    enumValues<VoiceResponseStyle>().firstOrNull {
                        it.name.equals(s.trim(), true) || it.title.contains(s.trim(), true)
                    }
                }
                val newPrompt = args.strArg("custom_prompt")?.takeIf { it.isNotBlank() }
                if (newStyle != null || newPrompt != null) {
                    val latest = settingsRepository.settingsFlow.first()
                    settingsRepository.updateVoiceBehaviorConfig(
                        latest.voiceBehavior.copy(
                            responseStyle = newStyle ?: latest.voiceBehavior.responseStyle,
                            customPrompt = newPrompt ?: latest.voiceBehavior.customPrompt
                        )
                    )
                    newStyle?.let { changes += "response style set to ${it.title}" }
                    if (newPrompt != null) changes += "custom prompt updated"
                    refreshVoiceSession = true
                }

                args.doubleArg("speaking_speed")?.let { spd ->
                    val clamped = spd.toFloat().coerceIn(0.75f, 1.5f)
                    val latest = settingsRepository.settingsFlow.first()
                    settingsRepository.updateVoiceAudioPreferences(
                        speakingSpeed = clamped,
                        outputVolume = latest.voiceOutputVolume,
                        micSensitivityGain = latest.micSensitivityGain,
                        audioQuality = latest.audioQuality,
                        vadSensitivity = latest.vadSensitivity,
                        interruptionEnabled = latest.interruptionEnabled,
                        autoGainControl = latest.autoGainControl,
                        noiseSuppressionEnabled = latest.noiseSuppressionEnabled,
                        echoCancellationEnabled = latest.echoCancellationEnabled,
                        backgroundListeningEnabled = latest.backgroundListeningEnabled,
                        wakePhraseEnabled = latest.wakePhraseEnabled
                    )
                    changes += "speaking speed set to ${"%.2f".format(clamped)}x"
                    refreshVoiceSession = true
                }

                val msg = if (changes.isEmpty()) {
                    "No voice settings were modified."
                } else {
                    "Updated settings: ${changes.joinToString(", ")}."
                }
                buildJsonObject {
                    put("success", changes.isNotEmpty())
                    put("refreshRecommended", refreshVoiceSession)
                    put("message", msg)
                } to msg
            }
            "manage_personality_mode" -> {
                val action = args.strArg("action")?.lowercase()?.trim()
                val requestedMode = args.strArg("mode")?.trim().orEmpty()
                if (action == "get_active_mode" || (action.isNullOrBlank() && requestedMode.isBlank())) {
                    val active = personalityModeManager.getActiveMode()
                    val msg = "MYRA is currently in ${active.displayName} (locked across Text Chat and Live Voice). Communication style: ${active.communicationStyle}. Voice style: ${active.voiceStyle}."
                    buildJsonObject {
                        put("success", true)
                        put("activeMode", active.displayName)
                        put("modeKey", active.name)
                        put("communicationStyle", active.communicationStyle)
                        put("voiceStyle", active.voiceStyle)
                        put("locked", true)
                        put("message", msg)
                    } to msg
                } else {
                    val activation = personalityModeManager.activateFromCommand(requestedMode)
                    if (activation.success) {
                        refreshVoiceSession = true
                    }
                    buildJsonObject {
                        put("success", activation.success)
                        put("activeMode", activation.activeMode.displayName)
                        put("modeKey", activation.activeMode.name)
                        put("locked", true)
                        put("refreshRecommended", refreshVoiceSession)
                        put("message", activation.message)
                    } to activation.message
                }
            }
            "search_contacts" -> {
                val query = args.strArg("query").orEmpty()
                val res = deviceCommandEngine.searchContacts(query)
                if (!res.permissionGranted) {
                    missingRuntimePermission = android.Manifest.permission.READ_CONTACTS
                    val msg = "Contacts permission is required to search saved contacts."
                    buildJsonObject {
                        put("success", false)
                        put("verifiedState", "contacts_permission_required")
                        put("requiresUserAction", true)
                        put("missingPermission", android.Manifest.permission.READ_CONTACTS)
                        put("message", msg)
                    } to msg
                } else if (res.matches.isEmpty()) {
                    val msg = "No saved contacts matched '$query'."
                    buildJsonObject {
                        put("success", true)
                        put("count", 0)
                        put("message", msg)
                    } to msg
                } else {
                    val summary = "Found ${res.matches.size} contact(s): " +
                        res.matches.joinToString("; ") { "${it.displayName} (${it.phoneTypeLabel}: ${it.phoneNumber})" }
                    buildJsonObject {
                        put("success", true)
                        put("count", res.matches.size)
                        put("contacts", summary)
                        put("message", summary)
                    } to summary
                }
            }
            "agent_communicate" -> {
                val action = args.strArg("action") ?: "dial_call"
                val recipient = args.strArg("recipient").orEmpty()
                val subject = args.strArg("subject").orEmpty()
                val message = args.strArg("message").orEmpty()
                val res = deviceCommandEngine.communicate(action, recipient, subject, message)
                missingRuntimePermission = res.missingPermission
                res.toJson() to res.message
            }
            "schedule_calendar_event" -> {
                val title = args.strArg("title").orEmpty().ifBlank { "MYRA Meeting" }
                val hour = (args.intArg("hour") ?: 10).coerceIn(0, 23)
                val minute = (args.intArg("minute") ?: 0).coerceIn(0, 59)
                val dayOffset = (args.intArg("day_offset") ?: 0).coerceIn(0, 365)
                val durationMin = (args.intArg("duration_minutes") ?: 60).coerceIn(5, 720)
                val cal = Calendar.getInstance().apply {
                    add(Calendar.DAY_OF_YEAR, dayOffset)
                    set(Calendar.HOUR_OF_DAY, hour)
                    set(Calendar.MINUTE, minute)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }
                val startMillis = cal.timeInMillis
                val endMillis = startMillis + durationMin * 60_000L
                val res = deviceCommandEngine.scheduleCalendarEvent(
                    title = title,
                    startMillis = startMillis,
                    endMillis = endMillis,
                    location = args.strArg("location").orEmpty(),
                    description = args.strArg("description").orEmpty(),
                    attendeeEmail = args.strArg("attendee_email").orEmpty()
                )
                res.toJson() to res.message
            }
            "web_search" -> {
                handleLiveWebSearch(
                    query = args.strArg("query").orEmpty(),
                    openInBrowser = args.boolArg("open_in_browser") ?: false
                )
            }
            "get_latest_news" -> {
                handleLatestNews(
                    topic = args.strArg("topic").orEmpty(),
                    language = args.strArg("language").orEmpty()
                )
            }
            "agent_search_and_navigate" -> {
                val mode = args.strArg("mode") ?: "web_search"
                val query = args.strArg("query").orEmpty()
                val travelMode = args.strArg("travel_mode").orEmpty()
                if (mode.equals("web_search", ignoreCase = true)) {
                    handleLiveWebSearch(query = query, openInBrowser = false)
                } else {
                    val res = deviceCommandEngine.searchAndNavigate(mode, query, travelMode)
                    res.toJson() to res.message
                }
            }
            "manage_personal_tasks" -> {
                handleManagePersonalTasks(args)
            }
            "get_daily_briefing" -> {
                handleDailyBriefing()
            }
            "configure_low_battery_alert" -> {
                val enabledArg = args.boolArg("enabled")
                val thresholdArg = args.intArg("threshold_percent")?.coerceIn(5, 50)
                settingsRepository.setLowBatteryAlertConfig(
                    enabled = enabledArg,
                    thresholdPercent = thresholdArg
                )
                val latest = settingsRepository.settingsFlow.first()
                automationEngine.syncBatteryMonitorSchedule(latest.lowBatteryAlertsEnabled)
                val evaluation = deviceCommandEngine.evaluateLowBattery(latest.lowBatteryThresholdPercent)
                val statusWord = if (latest.lowBatteryAlertsEnabled) "enabled" else "paused"
                val msg = "Low-battery monitor is $statusWord at ${latest.lowBatteryThresholdPercent}% threshold. ${evaluation.actionResult.message}"
                buildJsonObject {
                    put("success", true)
                    put("enabled", latest.lowBatteryAlertsEnabled)
                    put("thresholdPercent", latest.lowBatteryThresholdPercent)
                    put("currentBatteryPercent", evaluation.snapshot.percent)
                    put("isLowNow", evaluation.shouldAlert)
                    put("message", msg)
                } to msg
            }
            "analyze_screen" -> {
                val focus = args.strArg("focus") ?: "summary"
                val question = args.strArg("question").orEmpty()
                val includeScreenshot = args.boolArg("include_screenshot") ?: true
                val openSettingsIfMissing = args.boolArg("open_settings_if_missing") ?: true
                val res = deviceCommandEngine.analyzeCurrentScreen(
                    focus = focus,
                    question = question,
                    includeScreenshotBitmap = includeScreenshot,
                    openAccessibilityIfMissing = openSettingsIfMissing
                )
                attachedScreenBitmap = res.screenshotBitmap
                val visualDecision = if (res.actionResult.success && question.isNotBlank()) {
                    visualDecisionOverride?.invoke(res, question, emptyList())
                        ?: if (geminiTextService != null && res.screenshotBitmap != null) {
                            val currentSettings = settingsRepository.settingsFlow.first()
                            geminiTextService.analyzeScreenVisualContext(
                                bitmap = res.screenshotBitmap,
                                structuredScreenText = res.structuredPromptContext,
                                userGoal = question,
                                settings = currentSettings,
                                snapshot = res.snapshot
                            ).getOrNull()
                        } else null
                } else null
                val json = buildJsonObject {
                    put("success", res.actionResult.success)
                    put("verifiedState", res.actionResult.verifiedState)
                    put("requiresUserAction", res.actionResult.requiresUserAction)
                    if (!res.actionResult.missingPermission.isNullOrBlank()) {
                        put("missingPermission", res.actionResult.missingPermission)
                    }
                    put("appLabel", res.snapshot?.appLabel.orEmpty())
                    put("packageName", res.snapshot?.packageName.orEmpty())
                    put("inferredSection", res.snapshot?.inferredSection.orEmpty())
                    put("hasScrollableContent", res.snapshot?.hasScrollableContent ?: false)
                    put("sponsoredCount", res.snapshot?.sponsoredCount ?: 0)
                    put("screenContent", res.structuredPromptContext)
                    put("interactiveElements", buildJsonArray {
                        res.snapshot?.interactiveElements.orEmpty().forEach { add(JsonPrimitive(it)) }
                    })
                    put("visibleTexts", buildJsonArray {
                        res.snapshot?.visibleTexts.orEmpty().take(30).forEach { add(JsonPrimitive(it)) }
                    })
                    put("ocrTexts", buildJsonArray {
                        res.snapshot?.ocrTexts.orEmpty().take(25).forEach { add(JsonPrimitive(it)) }
                    })
                    if (visualDecision != null) {
                        put(
                            "visualAnalysis",
                            buildJsonObject {
                                put("currentSection", visualDecision.currentSection)
                                put("screenSummary", visualDecision.screenSummary)
                                put("recommendedAction", visualDecision.recommendedAction)
                                put("targetLabel", visualDecision.targetLabel)
                                put("reasoning", visualDecision.reasoning)
                            }
                        )
                    }
                    put("hasScreenshotImage", res.screenshotBitmap != null)
                    put("message", res.actionResult.message)
                }
                json to res.actionResult.message
            }
            "calculate_or_convert" -> {
                val expr = args.strArg("expression").orEmpty()
                val calc = SmartUtilityEngine.calculateOrConvert(expr)
                buildJsonObject {
                    put("success", calc.success)
                    put("result", calc.formattedResult)
                    calc.numericValue?.let { put("numericValue", it) }
                    put("message", calc.message)
                } to calc.message
            }
            "manage_clipboard" -> {
                val action = args.strArg("action") ?: "read"
                val text = args.strArg("text").orEmpty()
                val res = deviceCommandEngine.manageClipboard(action, text)
                val normalizedAction = action.trim().lowercase()
                buildJsonObject {
                    put("success", res.success)
                    put("verifiedState", res.verifiedState)
                    put("message", res.message)
                    if (normalizedAction !in setOf("write", "copy", "set", "clear", "empty") && res.success) {
                        put("text", res.verifiedState)
                    }
                    res.missingPermission?.let { put("missingPermission", it) }
                } to res.message
            }
            "run_smart_routine" -> {
                val routineId = (args.strArg("routine") ?: args.strArg("routine_id") ?: "MORNING_BRIEFING")
                    .trim()
                    .uppercase()
                val routineOutcome = handleSmartRoutine(routineId)
                missingRuntimePermission = routineOutcome.missingPermission
                routineOutcome.json to routineOutcome.summary
            }
            "screen_interact" -> {
                val action = args.strArg("action") ?: "click_element"
                val targetText = args.strArg("target_text").orEmpty()
                val inputText = args.strArg("input_text").orEmpty()
                val xPct = args.doubleArg("x_percent")
                val yPct = args.doubleArg("y_percent")
                val direction = args.strArg("direction") ?: "down"
                val occIdx = args.intArg("occurrence_index") ?: 0
                val submit = args.boolArg("submit") ?: false
                val verifyAfter = args.boolArg("verify_after") ?: false
                val expectedHint = args.strArg("expected_ui_hint").orEmpty()
                val res = deviceCommandEngine.performScreenInteraction(
                    action = action,
                    targetText = targetText,
                    inputText = inputText,
                    xPercent = xPct,
                    yPercent = yPct,
                    direction = direction,
                    occurrenceIndex = occIdx,
                    submit = submit,
                    verifyAfter = verifyAfter,
                    expectedUiHint = expectedHint
                )
                missingRuntimePermission = res.missingPermission
                res.toJson() to res.message
            }
            "generate_image" -> {
                val prompt = args.strArg("prompt").orEmpty().trim()
                val aspectRatio = resolveAspectRatio(args.strArg("aspect_ratio"), default = ImageGenAspectRatio.SQUARE_1_1)
                val style = resolveStylePreset(args.strArg("style"))
                val repo = imageGeneratorRepository
                if (repo == null) {
                    val msg = "Image generator is not available in this context."
                    buildJsonObject {
                        put("success", false)
                        put("message", msg)
                    } to msg
                } else if (prompt.isBlank()) {
                    val msg = "Please tell me what photo or image you want me to generate."
                    buildJsonObject {
                        put("success", false)
                        put("message", msg)
                    } to msg
                } else {
                    val currentSettings = settingsRepository.settingsFlow.first()
                    val result = repo.generateImage(
                        prompt = prompt,
                        aspectRatio = aspectRatio,
                        style = style,
                        preferredModelId = currentSettings.imageModelId
                    )
                    result.fold(
                        onSuccess = { record ->
                            generatedMediaUri = record.imageUri
                            generatedMediaIsVideo = false
                            generatedMediaTitle = "Image: ${record.prompt.take(36)}"
                            val msg = "Generated your photo (${record.aspectRatioLabel}, ${record.styleLabel}) and saved it to your phone gallery (Pictures/MYRA)."
                            buildJsonObject {
                                put("success", true)
                                put("imageUri", record.imageUri)
                                put("aspectRatio", record.aspectRatioLabel)
                                put("style", record.styleLabel)
                                put("savedOnPhoneOnly", true)
                                put("message", msg)
                            } to msg
                        },
                        onFailure = { err ->
                            val msg = err.localizedMessage?.takeIf { it.isNotBlank() }
                                ?: "Could not generate the image right now."
                            buildJsonObject {
                                put("success", false)
                                put("message", msg)
                            } to msg
                        }
                    )
                }
            }
            "generate_video" -> {
                val prompt = args.strArg("prompt").orEmpty().trim()
                val aspectRatio = resolveAspectRatio(args.strArg("aspect_ratio"), default = ImageGenAspectRatio.LANDSCAPE_16_9)
                val repo = videoGeneratorRepository
                if (repo == null) {
                    val msg = "Video generator is not available in this context."
                    buildJsonObject {
                        put("success", false)
                        put("message", msg)
                    } to msg
                } else if (prompt.isBlank()) {
                    val msg = "Please describe the video scene you want me to create."
                    buildJsonObject {
                        put("success", false)
                        put("message", msg)
                    } to msg
                } else {
                    val result = repo.generateVideo(
                        prompt = prompt,
                        aspectRatio = aspectRatio
                    )
                    result.fold(
                        onSuccess = { record ->
                            generatedMediaUri = record.videoUri
                            generatedMediaIsVideo = true
                            generatedMediaTitle = "Video: ${record.prompt.take(36)}"
                            val msg = "Generated your ${record.durationSeconds}-second MP4 video (${record.aspectRatioLabel}) and saved it to your phone gallery (Movies/MYRA)."
                            buildJsonObject {
                                put("success", true)
                                put("videoUri", record.videoUri)
                                put("durationSeconds", record.durationSeconds)
                                put("aspectRatio", record.aspectRatioLabel)
                                put("savedOnPhoneOnly", true)
                                put("message", msg)
                            } to msg
                        },
                        onFailure = { err ->
                            val msg = err.localizedMessage?.takeIf { it.isNotBlank() }
                                ?: "Could not synthesize the video right now."
                            buildJsonObject {
                                put("success", false)
                                put("message", msg)
                            } to msg
                        }
                    )
                }
            }
            "save_contact" -> {
                val contactName = args.strArg("name").orEmpty()
                val phone = args.strArg("phone_number") ?: args.strArg("phone").orEmpty()
                val email = args.strArg("email").orEmpty()
                val note = args.strArg("note").orEmpty()
                val confirmed = args.boolArg("confirmed") ?: false
                val allowIntentFallback = args.boolArg("allow_intent_fallback") ?: false
                val res = deviceCommandEngine.saveContact(
                    name = contactName,
                    phoneNumber = phone,
                    email = email,
                    note = note,
                    confirmed = confirmed,
                    allowIntentFallback = allowIntentFallback
                )
                missingRuntimePermission = res.missingPermission
                res.toJson() to res.message
            }
            "diagnose_device_setting" -> {
                val area = args.strArg("setting_area") ?: "general"
                val issue = args.strArg("issue_description").orEmpty()
                val applyFix = args.boolArg("apply_fix") ?: false
                val confirmed = args.boolArg("confirmed") ?: false
                val res = deviceCommandEngine.diagnoseAndFixSetting(
                    settingArea = area,
                    issueDescription = issue,
                    applyFix = applyFix,
                    confirmed = confirmed
                )
                missingRuntimePermission = res.missingPermission
                res.toJson() to res.message
            }
            "autonomous_screen_task" -> {
                val goal = args.strArg("goal") ?: args.strArg("user_request").orEmpty()
                val maxSteps = (args.intArg("max_steps") ?: 6).coerceIn(1, 10)
                val preConfirmed = args.boolArg("confirmed") ?: false
                val executor = com.example.brain.AutonomousScreenLoopExecutor(maxSteps = maxSteps)
                val currentSettings = settingsRepository.settingsFlow.first()
                val report = executor.run(
                    userGoal = goal,
                    observeScreen = { step ->
                        deviceCommandEngine.analyzeCurrentScreen(
                            focus = "interactive_elements",
                            question = goal,
                            includeScreenshotBitmap = true,
                            openAccessibilityIfMissing = step == 1
                        )
                    },
                    decideNextAction = { analysis, g, hist ->
                        visualDecisionOverride?.invoke(analysis, g, hist)
                            ?: geminiTextService?.analyzeScreenVisualContext(
                                bitmap = analysis.screenshotBitmap,
                                structuredScreenText = analysis.structuredPromptContext,
                                userGoal = g,
                                settings = currentSettings,
                                actionHistory = hist,
                                snapshot = analysis.snapshot
                            )?.getOrNull()
                            ?: com.example.brain.VisualScreenHeuristicAnalyzer.analyze(analysis.snapshot, g, hist)
                    },
                    confirmSensitiveAction = { reason, _ ->
                        if (preConfirmed) true
                        else sensitiveConfirmHandler?.invoke("autonomous_screen_task", reason) ?: false
                    },
                    executeDecision = { decision, _ ->
                        executeVisualScreenDecision(decision)
                    }
                )
                missingRuntimePermission = report.missingPermission
                val json = buildJsonObject {
                    put("success", report.success)
                    put("verifiedState", report.verifiedState)
                    put("stepsTaken", report.stepsTaken)
                    put("requiresUserAction", report.requiresUserAction)
                    if (!report.missingPermission.isNullOrBlank()) {
                        put("missingPermission", report.missingPermission)
                    }
                    put("actionHistory", buildJsonArray {
                        report.actionHistory.forEach { add(JsonPrimitive(it)) }
                    })
                    put("message", report.message)
                }
                json to report.message
            }
            "propose_new_tool" -> {
                val suggested = args.strArg("suggested_tool_name").orEmpty().ifBlank { "Custom Automation" }
                val summary = args.strArg("capability_summary")
                    ?: args.strArg("user_request")
                    ?: "Custom workflow"
                val msg = "Tool proposal '$suggested' ($summary) requires AI Brain orchestration in Settings -> AI Brain & Auto Tools."
                buildJsonObject {
                    put("success", false)
                    put("requiresUserAction", true)
                    put("message", msg)
                } to msg
            }
            else -> {
                ExtendedToolDispatcher.dispatch(
                    name = name,
                    args = args,
                    deviceCommandEngine = deviceCommandEngine,
                    alarmTimerManager = alarmTimerManager,
                    agentTaskRepository = agentTaskRepository,
                    reminderScheduler = reminderScheduler,
                    httpClient = httpClient
                ) ?: run {
                    val msg = "Unsupported voice tool '$name'."
                    buildJsonObject {
                        put("success", false)
                        put("message", msg)
                    } to msg
                }
            }
        }

        if (missingRuntimePermission == null) {
            missingRuntimePermission = (outcome.first["missingPermission"] as? JsonPrimitive)
                ?.takeIf { it !is kotlinx.serialization.json.JsonNull && it.content.isNotBlank() }
                ?.content
        }

        return VoiceToolExecutionReport(
            responsePart = FunctionResponsePart(name, outcome.first, call.id),
            summaryNote = outcome.second,
            requiresSessionRefresh = refreshVoiceSession,
            attachedImageBitmap = attachedScreenBitmap,
            missingPermission = missingRuntimePermission,
            generatedMediaUri = generatedMediaUri,
            generatedMediaIsVideo = generatedMediaIsVideo,
            generatedMediaTitle = generatedMediaTitle
        )
    }

    private fun resolveAspectRatio(raw: String?, default: ImageGenAspectRatio): ImageGenAspectRatio =
        when (raw?.trim()) {
            "1:1" -> ImageGenAspectRatio.SQUARE_1_1
            "16:9" -> ImageGenAspectRatio.LANDSCAPE_16_9
            "9:16" -> ImageGenAspectRatio.PORTRAIT_9_16
            "4:3" -> ImageGenAspectRatio.CLASSIC_4_3
            else -> default
        }

    private fun resolveStylePreset(raw: String?): ImageGenStylePreset =
        enumValues<ImageGenStylePreset>().firstOrNull {
            it.label.equals(raw?.trim(), ignoreCase = true) || it.name.equals(raw?.trim(), ignoreCase = true)
        } ?: ImageGenStylePreset.NATURAL

    private suspend fun handleListReminders(): Pair<JsonObject, String> {
        // Query active reminders from scheduler's repository via injected ReminderRepository?
        // Actually ReminderScheduler owns repository — let's expose active listing on ReminderScheduler!
        val active = listActiveRemindersInternal()
        val fmt = SimpleDateFormat("MMM d 'at' h:mm a", Locale.getDefault())
        val msg = if (active.isEmpty()) {
            "You have no active reminders."
        } else {
            "Active reminders: " + active.joinToString("; ") {
                "'${it.title}' on ${fmt.format(Date(it.triggerAtMillis))} (${it.recurrence.label})"
            }
        }
        return buildJsonObject {
            put("success", true)
            put("count", active.size)
            put("message", msg)
        } to msg
    }

    private suspend fun listActiveRemindersInternal() =
        reminderScheduler.listActiveReminders()

    private suspend fun handleManagePersonalTasks(args: Map<String, JsonElement>): Pair<JsonObject, String> {
        val action = args.strArg("action")?.lowercase().orEmpty()
        val title = args.strArg("title").orEmpty()
        val details = args.strArg("details").orEmpty()
        return when (action) {
            "add_task" -> {
                val created = agentTaskRepository.addItem(AgentItemType.TASK, title, details)
                val msg = "Added task '${created.title}' to your personal task list."
                buildJsonObject {
                    put("success", true)
                    put("id", created.id)
                    put("message", msg)
                } to msg
            }
            "complete_task" -> {
                val done = agentTaskRepository.completeTask(title.ifBlank { "latest" })
                val msg = if (done != null) {
                    "Marked task '${done.title}' as completed."
                } else {
                    "No pending task matched '${title.ifBlank { "latest" }}'."
                }
                buildJsonObject {
                    put("success", done != null)
                    put("message", msg)
                } to msg
            }
            "list_tasks" -> {
                val pending = agentTaskRepository.getPendingTasks()
                val msg = if (pending.isEmpty()) {
                    "You have no pending tasks right now."
                } else {
                    "Pending tasks (${pending.size}): " + pending.take(8).joinToString("; ") { it.title }
                }
                buildJsonObject {
                    put("success", true)
                    put("count", pending.size)
                    put("message", msg)
                } to msg
            }
            "delete_task" -> {
                val removed = agentTaskRepository.deleteItem(title.ifBlank { "latest" }, AgentItemType.TASK)
                val msg = if (removed != null) {
                    "Deleted task '${removed.title}'."
                } else {
                    "No task matched '${title.ifBlank { "latest" }}'."
                }
                buildJsonObject {
                    put("success", removed != null)
                    put("message", msg)
                } to msg
            }
            "add_note" -> {
                val created = agentTaskRepository.addItem(AgentItemType.NOTE, title, details)
                val msg = "Saved quick note '${created.title}'."
                buildJsonObject {
                    put("success", true)
                    put("id", created.id)
                    put("message", msg)
                } to msg
            }
            "list_notes" -> {
                val notes = agentTaskRepository.getNotes()
                val msg = if (notes.isEmpty()) {
                    "You have no saved quick notes yet."
                } else {
                    "Saved notes (${notes.size}): " + notes.take(6).joinToString("; ") {
                        if (it.details.isNotBlank()) "${it.title}: ${it.details}" else it.title
                    }
                }
                buildJsonObject {
                    put("success", true)
                    put("count", notes.size)
                    put("message", msg)
                } to msg
            }
            "delete_note" -> {
                val removed = agentTaskRepository.deleteItem(title.ifBlank { "latest" }, AgentItemType.NOTE)
                val msg = if (removed != null) {
                    "Deleted note '${removed.title}'."
                } else {
                    "No note matched '${title.ifBlank { "latest" }}'."
                }
                buildJsonObject {
                    put("success", removed != null)
                    put("message", msg)
                } to msg
            }
            else -> {
                val msg = "Unsupported task/note action '$action'."
                buildJsonObject {
                    put("success", false)
                    put("message", msg)
                } to msg
            }
        }
    }

    private suspend fun handleDailyBriefing(): Pair<JsonObject, String> = coroutineScope {
        val nowFormatted = SimpleDateFormat("EEEE, MMMM d, yyyy 'at' h:mm a", Locale.getDefault()).format(Date())
        val threshold = withTimeoutOrNull(1500L) {
            settingsRepository.settingsFlow.first().lowBatteryThresholdPercent
        } ?: 20
        val batteryDeferred = async {
            withTimeoutOrNull(1500L) { deviceCommandEngine.getBatteryStatus(threshold) }
                ?: DeviceActionResult(false, "timeout", "Battery status unavailable.")
        }
        val networkDeferred = async {
            withTimeoutOrNull(1500L) { deviceCommandEngine.getNetworkStatus() }
                ?: DeviceActionResult(false, "timeout", "Network status unavailable.")
        }
        val remindersDeferred = async {
            withTimeoutOrNull(2000L) { reminderScheduler.listActiveReminders() }.orEmpty()
        }
        val alarmsDeferred = async {
            withTimeoutOrNull(2000L) { alarmTimerManager.listActive() }.orEmpty()
        }
        val tasksDeferred = async {
            withTimeoutOrNull(2000L) { agentTaskRepository.getPendingTasks() }.orEmpty()
        }
        val notesDeferred = async {
            withTimeoutOrNull(2000L) { agentTaskRepository.getNotes() }.orEmpty()
        }

        val battery = batteryDeferred.await()
        val network = networkDeferred.await()
        val reminders = remindersDeferred.await()
        val alarms = alarmsDeferred.await()
        val tasks = tasksDeferred.await()
        val notes = notesDeferred.await()
        val timeFmt = SimpleDateFormat("h:mm a", Locale.getDefault())

        val msg = buildString {
            append("Here is your MYRA Personal Briefing for $nowFormatted. ")
            append("${battery.message} ${network.message} ")
            append(
                if (tasks.isEmpty()) "You have no pending tasks. "
                else "You have ${tasks.size} pending task(s): ${tasks.take(3).joinToString(", ") { it.title }}. "
            )
            append(
                if (reminders.isEmpty()) "No active reminders. "
                else "Next reminder: '${reminders.first().title}' at ${timeFmt.format(Date(reminders.first().triggerAtMillis))}. "
            )
            append(
                if (alarms.isEmpty()) "No active alarms or timers."
                else "${alarms.size} active alarm/timer(s), starting with '${alarms.first().label}' at ${timeFmt.format(Date(alarms.first().triggerAtMillis))}."
            )
        }.trim()

        buildJsonObject {
            put("success", true)
            put("pendingTasks", tasks.size)
            put("savedNotes", notes.size)
            put("activeReminders", reminders.size)
            put("activeAlarmsAndTimers", alarms.size)
            put("message", msg)
        } to msg
    }

    private data class RoutineExecutionOutcome(
        val json: JsonObject,
        val summary: String,
        val missingPermission: String? = null
    )

    private suspend fun handleSmartRoutine(routineId: String): RoutineExecutionOutcome {
        return when (routineId) {
            "MORNING_BRIEFING" -> {
                val (json, msg) = handleDailyBriefing()
                RoutineExecutionOutcome(json = json, summary = msg)
            }
            "FOCUS_MODE" -> {
                val deviceRes = deviceCommandEngine.executeSmartRoutine("FOCUS_MODE")
                val timerRes = alarmTimerManager.startTimer(
                    durationSeconds = 25 * 60L,
                    label = "Deep Focus Pomodoro",
                    scheduleSystemClockApp = false
                )
                val combined = "Focus Mode active: ${deviceRes.message} Started 25-minute timer '${timerRes.item.label}'."
                val json = buildJsonObject {
                    put("success", true)
                    put("routine", routineId)
                    put("timerId", timerRes.item.id)
                    if (!deviceRes.missingPermission.isNullOrBlank()) {
                        put("missingPermission", deviceRes.missingPermission)
                    }
                    put("message", combined)
                }
                RoutineExecutionOutcome(json, combined, deviceRes.missingPermission)
            }
            "SLEEP_NIGHT_MODE" -> {
                val deviceRes = deviceCommandEngine.executeSmartRoutine("SLEEP_NIGHT_MODE")
                val alarms = alarmTimerManager.listActive(AlarmTimerKind.ALARM)
                val timeFmt = SimpleDateFormat("h:mm a", Locale.getDefault())
                val alarmSuffix = if (alarms.isEmpty()) {
                    " No morning alarm is currently scheduled."
                } else {
                    " Next alarm: '${alarms.first().label}' at ${timeFmt.format(Date(alarms.first().triggerAtMillis))}."
                }
                val combined = "Night & Sleep Mode ready: ${deviceRes.message}$alarmSuffix"
                val json = buildJsonObject {
                    put("success", deviceRes.success || alarms.isNotEmpty())
                    put("routine", routineId)
                    put("activeAlarms", alarms.size)
                    put("message", combined)
                }
                RoutineExecutionOutcome(json, combined, deviceRes.missingPermission)
            }
            else -> {
                val deviceRes = deviceCommandEngine.executeSmartRoutine(routineId)
                RoutineExecutionOutcome(
                    json = deviceRes.toJson(),
                    summary = deviceRes.message,
                    missingPermission = deviceRes.missingPermission
                )
            }
        }
    }

    private suspend fun handleLiveWebSearch(
        query: String,
        openInBrowser: Boolean
    ): Pair<JsonObject, String> {
        val currentSettings = settingsRepository.settingsFlow.first()
        val langHint = currentSettings.voiceLanguageSettings.defaultLanguage
            .ifBlank { currentSettings.preferredLanguage }
        val report = webSearchAndNewsRepository.searchWeb(
            query = query,
            languageHint = langHint,
            maxResults = 6
        )
        var browserOpened = false
        var browserMessage = ""
        if (openInBrowser && query.isNotBlank()) {
            val browserRes = deviceCommandEngine.searchAndNavigate("web_search", query)
            browserOpened = browserRes.success
            browserMessage = browserRes.message
        }
        val json = buildJsonObject {
            put("success", report.success || browserOpened)
            put("query", report.query)
            put("retrievedAt", report.retrievedAt)
            put("count", report.results.size)
            put("browserOpened", browserOpened)
            if (browserMessage.isNotBlank()) put("browserMessage", browserMessage)
            put(
                "results",
                buildJsonArray {
                    report.results.forEach { item ->
                        add(
                            buildJsonObject {
                                put("title", item.title)
                                put("source", item.source)
                                put("publishedAt", item.publishedAt)
                                put("snippet", item.snippet)
                                put("url", item.url)
                            }
                        )
                    }
                }
            )
            put("summary", report.summaryText)
            put("message", report.summaryText)
        }
        val statusSummary = if (report.success) {
            "Found ${report.results.size} live web results for '${report.query}'"
        } else {
            report.summaryText
        }
        return json to statusSummary
    }

    private suspend fun handleLatestNews(
        topic: String,
        language: String
    ): Pair<JsonObject, String> {
        val currentSettings = settingsRepository.settingsFlow.first()
        val effectiveLanguage = language.takeIf {
            it.isNotBlank() && !it.equals("auto", ignoreCase = true)
        } ?: currentSettings.voiceLanguageSettings.defaultLanguage
            .ifBlank { currentSettings.preferredLanguage }
        val report = webSearchAndNewsRepository.fetchLatestNews(
            topic = topic,
            languageOrRegion = effectiveLanguage,
            maxItems = 8
        )
        val json = buildJsonObject {
            put("success", report.success)
            put("topic", report.topic)
            put("region", report.regionLabel)
            put("retrievedAt", report.retrievedAt)
            put("count", report.articles.size)
            put(
                "articles",
                buildJsonArray {
                    report.articles.forEach { article ->
                        add(
                            buildJsonObject {
                                put("title", article.title)
                                put("source", article.source)
                                put("publishedAt", article.publishedAt)
                                put("summary", article.summary)
                                put("url", article.url)
                            }
                        )
                    }
                }
            )
            put("summary", report.summaryText)
            put("message", report.summaryText)
        }
        val statusSummary = if (report.success) {
            "Loaded ${report.articles.size} latest headlines (${report.topic})"
        } else {
            report.summaryText
        }
        return json to statusSummary
    }

    private fun DeviceActionResult.toJson(): JsonObject = buildJsonObject {
        put("success", success)
        put("verifiedState", verifiedState)
        put("requiresUserAction", requiresUserAction)
        if (!missingPermission.isNullOrBlank()) put("missingPermission", missingPermission)
        put("message", message)
    }

    fun checkAndTriggerSocialEmergencyStop(utterance: String): Boolean =
        deviceCommandEngine.emergencyStopSocialIfMatched(utterance)

    private suspend fun handleManageSocialAutomation(rawAction: String): Pair<JsonObject, String> {
        val norm = rawAction.trim().lowercase()
        when (norm) {
            "emergency_stop", "stop" -> {
                deviceCommandEngine.emergencyStopSocial("Stopped via voice command ('Myra Stop').")
                val msg = "Stopped all social media automation immediately."
                return buildJsonObject {
                    put("success", true)
                    put("verifiedState", "stopped_by_user")
                    put("message", msg)
                } to msg
            }
            "enable_auto_publish" -> settingsRepository.setSocialAutomationPolicy(autoPublishEnabled = true)
            "disable_auto_publish" -> settingsRepository.setSocialAutomationPolicy(autoPublishEnabled = false)
            "enable_confirmation" -> settingsRepository.setSocialAutomationPolicy(confirmPublicActions = true)
            "disable_confirmation" -> settingsRepository.setSocialAutomationPolicy(confirmPublicActions = false)
            "clear_history" -> {
                deviceCommandEngine.clearSocialActionHistory()
                val msg = "Cleared social media automation action history."
                return buildJsonObject {
                    put("success", true)
                    put("message", msg)
                } to msg
            }
            "get_history" -> {
                val entries = deviceCommandEngine.getSocialActionHistory(limit = 8)
                val summary = if (entries.isEmpty()) {
                    "No social media automation actions have been logged yet."
                } else {
                    "Recent Facebook automation history (${entries.size}): " +
                        entries.joinToString("; ") { "${it.action} [${it.status}]: ${it.summary}" }
                }
                return buildJsonObject {
                    put("success", true)
                    put("count", entries.size)
                    put(
                        "history",
                        buildJsonArray {
                            entries.forEach { e ->
                                add(
                                    buildJsonObject {
                                        put("action", e.action)
                                        put("target", e.target)
                                        put("status", e.status)
                                        put("verifiedState", e.verifiedState)
                                        put("summary", e.summary)
                                        put("timestampMillis", e.timestampMillis)
                                    }
                                )
                            }
                        }
                    )
                    put("message", summary)
                } to summary
            }
        }

        val updated = settingsRepository.settingsFlow.first()
        val statusMsg = buildString {
            append("Social automation policy: automatic publishing is ")
            append(if (updated.socialAutoPublishEnabled) "ON" else "OFF")
            append(", confirmation before public posts/comments/shares is ")
            append(if (updated.socialConfirmPublicActions) "ON" else "OFF")
            append(".")
        }
        return buildJsonObject {
            put("success", true)
            put("autoPublishEnabled", updated.socialAutoPublishEnabled)
            put("confirmPublicActions", updated.socialConfirmPublicActions)
            put("message", statusMsg)
        } to statusMsg
    }

    private suspend fun executeVisualScreenDecision(decision: com.example.brain.VisualScreenDecision): DeviceActionResult {
        return when (decision.actionType()) {
            com.example.brain.ScreenNextActionType.CLICK_ELEMENT,
            com.example.brain.ScreenNextActionType.OPEN_MENU -> deviceCommandEngine.performScreenInteraction(
                action = "click_element",
                targetText = decision.targetLabel,
                xPercent = decision.xPercent.takeIf { it in 0f..100f }?.toDouble(),
                yPercent = decision.yPercent.takeIf { it in 0f..100f }?.toDouble(),
                verifyAfter = true,
                expectedUiHint = decision.expectedVerificationHint
            )
            com.example.brain.ScreenNextActionType.TAP_COORDINATES -> deviceCommandEngine.performScreenInteraction(
                action = "tap_coordinates",
                xPercent = decision.xPercent.coerceIn(1f, 99f).toDouble(),
                yPercent = decision.yPercent.coerceIn(1f, 99f).toDouble(),
                verifyAfter = true,
                expectedUiHint = decision.expectedVerificationHint
            )
            com.example.brain.ScreenNextActionType.TYPE_TEXT -> deviceCommandEngine.performScreenInteraction(
                action = "type_text",
                targetText = decision.targetLabel,
                inputText = decision.inputText,
                submit = decision.submitAfterTyping,
                verifyAfter = true,
                expectedUiHint = decision.expectedVerificationHint.ifBlank { decision.inputText.take(20) }
            )
            com.example.brain.ScreenNextActionType.SCROLL_DOWN -> deviceCommandEngine.performScreenInteraction(action = "scroll", direction = "down")
            com.example.brain.ScreenNextActionType.SCROLL_UP -> deviceCommandEngine.performScreenInteraction(action = "scroll", direction = "up")
            com.example.brain.ScreenNextActionType.SCROLL_LEFT -> deviceCommandEngine.performScreenInteraction(action = "scroll", direction = "left")
            com.example.brain.ScreenNextActionType.SCROLL_RIGHT -> deviceCommandEngine.performScreenInteraction(action = "scroll", direction = "right")
            com.example.brain.ScreenNextActionType.NAVIGATE_BACK -> deviceCommandEngine.performScreenInteraction(action = "back")
            com.example.brain.ScreenNextActionType.WAIT_FOR_CONTENT -> {
                kotlinx.coroutines.delay(500L)
                DeviceActionResult(true, "waited_for_content", "Waited briefly for dynamic screen content.")
            }
            else -> DeviceActionResult(false, "unsupported_visual_action", decision.reasoning.ifBlank { "Unsupported screen decision." })
        }
    }

    private fun isMutatingCommand(name: String): Boolean = name in setOf(
        "control_flashlight",
        "control_wifi",
        "control_bluetooth",
        "set_device_volume",
        "adjust_volume_step",
        "set_screen_brightness",
        "vibrate_device",
        "lock_device",
        "control_device_toggle",
        "control_media_playback",
        "facebook_post_action",
        "manage_social_automation",
        "youtube_control",
        "open_app",
        "create_reminder",
        "cancel_reminder",
        "set_alarm",
        "start_timer",
        "cancel_alarm_or_timer",
        "create_automation_rule",
        "delete_automation_rule",
        "update_voice_settings",
        "manage_personality_mode",
        "save_contact",
        "diagnose_device_setting",
        "agent_communicate",
        "schedule_calendar_event",
        "agent_search_and_navigate",
        "manage_personal_tasks",
        "configure_low_battery_alert",
        "manage_clipboard",
        "run_smart_routine",
        "screen_interact",
        "autonomous_screen_task",
        "generate_image",
        "generate_video",
        "set_screen_timeout",
        "play_sound_signal",
        "generate_pomodoro_plan",
        "create_checklist_from_items",
        "export_notes_and_tasks_summary",
        "generate_whatsapp_direct_link",
        "share_text_intent",
        "open_play_store_search"
    )

    private fun formatDuration(totalSeconds: Long): String {
        val hrs = totalSeconds / 3600
        val mins = (totalSeconds % 3600) / 60
        val secs = totalSeconds % 60
        return buildList {
            if (hrs > 0) add("$hrs hr")
            if (mins > 0) add("$mins min")
            if (secs > 0 || isEmpty()) add("$secs sec")
        }.joinToString(" ")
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
        return when (prim.content.trim().lowercase(Locale.US)) {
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
        val normalized = SmartUtilityEngine.normalizeDigits(prim.content)
            .trim()
            .removeSuffix("%")
            .replace(",", "")
        return normalized.toIntOrNull() ?: normalized.toDoubleOrNull()?.toInt()
    }

    private fun Map<String, JsonElement>.doubleArg(key: String): Double? {
        val prim = (this[key] as? JsonPrimitive) ?: return null
        if (prim is kotlinx.serialization.json.JsonNull) return null
        prim.doubleOrNull?.let { return it }
        val normalized = SmartUtilityEngine.normalizeDigits(prim.content)
            .trim()
            .removeSuffix("%")
            .replace(",", "")
        return normalized.toDoubleOrNull()
    }

    private companion object {
        const val DUPLICATE_COOLDOWN_MS = 2500L
    }
}
