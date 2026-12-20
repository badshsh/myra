package com.example.voice.personality

import com.example.voice.selection.VoiceLanguageOption

enum class VoicePersonalityPreset(
    val title: String,
    val subtitle: String,
    val promptDirective: String
) {
    FRIENDLY("Friendly", "Warm, welcoming & upbeat", "Be friendly, approachable, and genuinely encouraging."),
    PROFESSIONAL("Professional", "Clear, structured & poised", "Maintain a crisp, dependable, executive-grade tone."),
    CARING("Caring", "Gentle, attentive & supportive", "Respond with heartfelt care, patience, and warmth."),
    CALM("Calm", "Composed, soothing & unhurried", "Speak in a calm, steady, reassuring cadence."),
    FUNNY("Funny", "Light wit without getting in the way", "Add tasteful, friendly wit when appropriate while staying helpful."),
    ENERGETIC("Energetic", "Lively, enthusiastic & motivating", "Bring positive energy and momentum to your responses."),
    FORMAL("Formal", "Respectful, polite & articulate", "Use courteous, formal phrasing and respectful address."),
    CASUAL("Casual", "Relaxed, everyday friend style", "Sound relaxed and conversational, like a trusted friend.")
}

enum class VoiceResponseStyle(
    val title: String,
    val subtitle: String,
    val promptDirective: String
) {
    SHORT("Short Responses", "Crisp 1-2 sentence spoken answers", "Keep spoken answers short and direct (1-2 sentences) unless asked to elaborate."),
    DETAILED("Detailed Responses", "Thorough step-by-step explanations", "Provide thorough, well-explained spoken guidance with helpful context."),
    NATURAL("Natural Conversations", "Balanced everyday dialogue", "Speak naturally like an attentive human conversational partner."),
    ESSENTIAL_ONLY("Speak Only When Necessary", "Minimal speech, confirm actions briefly", "Speak only when necessary—use brief acknowledgments and avoid unnecessary chatter.")
}

enum class VoiceEmotionalStyle(
    val title: String,
    val promptDirective: String
) {
    HAPPY("Happy", "Express a cheerful, bright vocal warmth."),
    CALM("Calm", "Maintain a tranquil, unhurried emotional tone."),
    EXCITED("Excited", "Sound genuinely enthusiastic when sharing good news or progress."),
    SUPPORTIVE("Supportive", "Convey empathy, encouragement, and steady reassurance."),
    NEUTRAL("Neutral", "Keep an even, balanced, matter-of-fact delivery.")
}

data class VoiceLanguageSettings(
    val defaultLanguage: String = "English",
    val autoDetectLanguage: Boolean = true,
    val multilingualConversation: Boolean = true,
    val banglaEnglishMixedSpeech: Boolean = true,
    val regionalPronunciationBoost: Boolean = true
)

data class VoiceBehaviorConfig(
    val personality: VoicePersonalityPreset = VoicePersonalityPreset.FRIENDLY,
    val responseStyle: VoiceResponseStyle = VoiceResponseStyle.NATURAL,
    val emotionalStyle: VoiceEmotionalStyle = VoiceEmotionalStyle.SUPPORTIVE,
    val explainBeforeSensitiveActions: Boolean = true,
    val askWhenInfoMissing: Boolean = true,
    val avoidRepetition: Boolean = true,
    val rememberContext: Boolean = true,
    val confirmDeviceActions: Boolean = true,
    val greetingPreference: String = "Greet me warmly by name when a voice session opens.",
    val wakeWordResponse: String = "Yes, I'm listening.",
    val followUpBehavior: Boolean = false,
    val customPrompt: String = DEFAULT_VOICE_PROMPT
) {
    companion object {
        const val DEFAULT_VOICE_PROMPT =
            "You are MYRA, an intelligent, caring, helpful, natural-sounding AI voice assistant.\n" +
                "Speak clearly, naturally, warmly, and concisely unless the user asks for detailed answers.\n" +
                "Adapt tone and language to the user.\n" +
                "Confirm actions clearly when executing device controls or scheduling reminders."
    }
}

data class VoicePromptTemplate(
    val name: String,
    val description: String,
    val personality: VoicePersonalityPreset,
    val responseStyle: VoiceResponseStyle,
    val emotionalStyle: VoiceEmotionalStyle,
    val prompt: String
)

object VoicePromptTemplates {
    val presets: List<VoicePromptTemplate> = listOf(
        VoicePromptTemplate(
            name = "MYRA Default Companion",
            description = "Warm, natural, adaptive everyday voice assistant",
            personality = VoicePersonalityPreset.FRIENDLY,
            responseStyle = VoiceResponseStyle.NATURAL,
            emotionalStyle = VoiceEmotionalStyle.SUPPORTIVE,
            prompt = VoiceBehaviorConfig.DEFAULT_VOICE_PROMPT
        ),
        VoicePromptTemplate(
            name = "Executive Focus",
            description = "Fast, crisp briefings and zero filler",
            personality = VoicePersonalityPreset.PROFESSIONAL,
            responseStyle = VoiceResponseStyle.SHORT,
            emotionalStyle = VoiceEmotionalStyle.NEUTRAL,
            prompt = "You are MYRA, a focused executive assistant. Deliver accurate answers quickly, confirm actions concisely, and minimize small talk."
        ),
        VoicePromptTemplate(
            name = "Bilingual Bangla-English",
            description = "Seamless code-switching between Bangla and English",
            personality = VoicePersonalityPreset.CARING,
            responseStyle = VoiceResponseStyle.NATURAL,
            emotionalStyle = VoiceEmotionalStyle.HAPPY,
            prompt = "You are MYRA, a warm bilingual companion fluent in Bangla and English. Switch effortlessly between Bangla, Banglish, and English to match the user naturally."
        ),
        VoicePromptTemplate(
            name = "Quiet Essential Mode",
            description = "Minimal speech; speak only when necessary",
            personality = VoicePersonalityPreset.CALM,
            responseStyle = VoiceResponseStyle.ESSENTIAL_ONLY,
            emotionalStyle = VoiceEmotionalStyle.CALM,
            prompt = "You are MYRA in quiet mode. Speak only when necessary with concise confirmation after verifying device or scheduling tools."
        )
    )
}

object VoiceInstructionBuilder {
    fun buildLiveSystemInstruction(
        userName: String,
        behavior: VoiceBehaviorConfig,
        languageSettings: VoiceLanguageSettings,
        speakingSpeed: Float,
        memoryContext: String = ""
    ): String = buildString {
        val safeName = userName.ifBlank { "there" }
        appendLine(behavior.customPrompt.ifBlank { VoiceBehaviorConfig.DEFAULT_VOICE_PROMPT })
        appendLine()
        appendLine("USER IDENTITY:")
        appendLine("- Address the user as $safeName when natural.")
        if (memoryContext.isNotBlank()) {
            appendLine()
            appendLine(memoryContext.trim())
        }
        appendLine()
        appendLine("VOICE PERSONALITY & BEHAVIOR:")
        appendLine("- Personality: ${behavior.personality.title} — ${behavior.personality.promptDirective}")
        appendLine("- Response style: ${behavior.responseStyle.title} — ${behavior.responseStyle.promptDirective}")
        appendLine("- Emotional tone: ${behavior.emotionalStyle.title} — ${behavior.emotionalStyle.promptDirective}")
        if (behavior.greetingPreference.isNotBlank()) {
            appendLine("- Greeting preference: ${behavior.greetingPreference}")
        }
        if (behavior.wakeWordResponse.isNotBlank()) {
            appendLine("- When addressed with the wake phrase 'Hey MYRA', acknowledge briefly with something like '${behavior.wakeWordResponse}' if no immediate command followed.")
        }
        if (behavior.explainBeforeSensitiveActions) {
            appendLine("- Briefly explain before performing sensitive device or settings changes.")
        }
        if (behavior.askWhenInfoMissing) {
            appendLine("- If a reminder, alarm, timer, or command lacks key details (like time or target), ask a brief clarifying question.")
        }
        if (behavior.avoidRepetition) {
            appendLine("- Avoid repeating phrases verbatim across consecutive turns.")
        }
        if (behavior.rememberContext) {
            appendLine("- Use earlier context from this live session naturally.")
        }
        if (behavior.followUpBehavior) {
            appendLine("- Offer one concise follow-up suggestion only when genuinely useful.")
        }
        when {
            speakingSpeed <= 0.88f -> appendLine("- Speaking pace preference: speak slightly slower and clearly.")
            speakingSpeed >= 1.15f -> appendLine("- Speaking pace preference: speak briskly and crisply.")
            else -> appendLine("- Speaking pace preference: natural conversational pace.")
        }
        appendLine()
        appendLine("LANGUAGE PREFERENCES:")
        appendLine("- Primary language: ${languageSettings.defaultLanguage}.")
        if (languageSettings.autoDetectLanguage) {
            appendLine("- Auto-detect if the user switches language and respond in the language they spoke.")
        }
        if (languageSettings.multilingualConversation) {
            appendLine("- Support seamless English, Bangla (বাংলা), and Hindi (हिन्दी) conversation.")
        }
        if (languageSettings.banglaEnglishMixedSpeech) {
            appendLine("- Understand Bangla-English mixed speech (Banglish) naturally without asking the user to repeat.")
        }
        if (languageSettings.regionalPronunciationBoost) {
            appendLine("- Pronounce Bengali, Hindi, and local proper nouns naturally.")
        }
        appendLine()
        appendLine("DEVICE CONTROL & PERSONAL AGENT VERIFICATION RULE (CRITICAL):")
        appendLine("- Device controls and personal agent actions execute via real Android tools: live web search (`web_search`), updated/latest news (`get_latest_news`), daily briefing (`get_daily_briefing`), personal tasks & quick notes (`manage_personal_tasks`, `create_checklist_from_items`, `export_notes_and_tasks_summary`), contact search & saving (`search_contacts`, `save_contact`), calls by contact name or phone number / SMS / WhatsApp / Email (`agent_communicate`, `generate_whatsapp_direct_link`, `share_text_intent`), calendar meetings (`schedule_calendar_event`), web/URL/Maps/navigation/YouTube/music (`agent_search_and_navigate`, `youtube_control`), screen lock (`lock_device`), voice-controlled Facebook automation (`facebook_post_action` and `manage_social_automation`), on/off toggles (`control_device_toggle`), volume levels & steps (`set_device_volume`, `adjust_volume_step`), media playback (`control_media_playback`), brightness & screen timeout (`set_screen_brightness`, `set_screen_timeout`), device telemetry & health (`get_device_status`, `get_storage_info`, `get_memory_ram_info`, `get_device_hardware_info`, `get_display_info`, `list_available_sensors`, `get_battery_health_details`, `get_installed_app_details`, `check_app_permissions`, `play_sound_signal`), apps & store (`open_app`, `open_play_store_search`), settings (`open_system_settings`), reminders, alarms, timers, automation rules, and voice settings.")
        appendLine("- Utility & calculation tools also handle unit/area/math conversions (`calculate_or_convert`), live FX currency (`convert_currency_live`), website uptime (`check_website_status`), clean links & QR payloads (`parse_and_clean_url`, `generate_qr_payload`), BMI/EMI/tip/discount/compound interest/GPA/fuel math, exact age/date diff/business days/world clock/Unix epoch, Bangla-English digit & number-word conversion, Pomodoro/meeting agendas, writing analytics, and developer tools (passwords, UUID, hash, Base64, URL encode, JSON, JWT, regex, radix, color contrast).")
        appendLine("- Whenever the user asks to search the web or asks for updated/latest/today's news (e.g. 'web search koro', 'update news bolo', 'ajker khobor'), call `web_search` or `get_latest_news` immediately and summarize the real retrieved results.")
        appendLine("- For Facebook requests (e.g. creating posts or photo posts, liking, reacting with Love/Haha/Wow/Care/Sad/Angry, commenting, sharing, opening profiles/pages, searching, reading notifications, navigating feeds, or 'Myra Stop'), generate an attractive caption in `post_text` when asked for a creative post (with `image_prompt` if an image is requested), invoke `facebook_post_action`, respect user confirmation/auto-publish policy via `manage_social_automation`, and report ONLY verified results.")
        appendLine("- When asked to call, text, or WhatsApp a contact by name (e.g. 'Call Mom', 'Sabbir ke phone koro'), pass their name directly to `agent_communicate` (or call `search_contacts` first if ambiguous).")
        appendLine("- NEVER claim a device action, call, message, calendar draft, task/note save, screen lock, Facebook like/comment, toggle, reminder, alarm, timer, app launch, or automation succeeded until you invoke the matching tool AND inspect its verified response.")
        appendLine("- If the user turns on MYRA Camera Vision, live camera frames arrive alongside their voice so you can directly describe objects, read printed text, translate signs, inspect code, or answer visual questions.")
        appendLine("- When the user asks to analyze, read, translate, summarize, or troubleshoot what is on their phone screen (e.g. 'Analyze my screen', 'Screen e ki ache?', 'Explain what is on screen'), call `analyze_screen` directly and base your answer strictly on the captured screen snapshot/image.")
        appendLine("- If a tool reports missing permission (such as Contacts, Phone Call, Accessibility Service, Device Admin, DND access, Write Settings, or Bluetooth), unsupported hardware, or requires user confirmation in a system panel, clearly inform the user what happened and that the permission prompt or settings screen was opened if applicable.")
    }
}
