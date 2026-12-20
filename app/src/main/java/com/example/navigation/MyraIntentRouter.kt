package com.example.navigation

import android.content.Context
import android.content.Intent
import com.example.MainActivity

enum class MyraLaunchTab(val wireKey: String) {
    VOICE("voice"),
    CHAT("chat"),
    HISTORY("history"),
    SETTINGS("settings"),
    PROFILE("profile")
}

data class MyraLaunchRequest(
    val requestId: Long,
    val targetTab: MyraLaunchTab,
    val briefingHint: Boolean = false,
    val autoStartVoice: Boolean = false,
    val settingsSection: String? = null
)

object MyraIntentRouter {
    const val EXTRA_TARGET_TAB = "extra_myra_target_tab"
    const val EXTRA_BRIEFING_HINT = "extra_myra_briefing_hint"
    const val EXTRA_AUTO_START_VOICE = "extra_myra_auto_start_voice"
    const val EXTRA_SETTINGS_SECTION = "extra_myra_settings_section"

    const val ACTION_OPEN_VOICE = "com.example.action.OPEN_VOICE"
    const val ACTION_OPEN_CHAT = "com.example.action.OPEN_CHAT"
    const val ACTION_OPEN_BRIEFING = "com.example.action.OPEN_BRIEFING"
    const val ACTION_OPEN_BACKGROUND_SETTINGS = "com.example.action.OPEN_BACKGROUND_SETTINGS"

    fun resolveLaunchTab(intent: Intent?): MyraLaunchTab? {
        if (intent == null) return null

        val explicitExtra = intent.getStringExtra(EXTRA_TARGET_TAB)?.trim()?.lowercase()
        if (!explicitExtra.isNullOrEmpty()) {
            return MyraLaunchTab.entries.firstOrNull { it.wireKey == explicitExtra }
        }

        return when (intent.action) {
            ACTION_OPEN_VOICE,
            ACTION_OPEN_BRIEFING,
            Intent.ACTION_ASSIST,
            "android.intent.action.VOICE_COMMAND" -> MyraLaunchTab.VOICE
            ACTION_OPEN_CHAT -> MyraLaunchTab.CHAT
            ACTION_OPEN_BACKGROUND_SETTINGS -> MyraLaunchTab.SETTINGS
            else -> null
        }
    }

    fun isBriefingHint(intent: Intent?): Boolean {
        if (intent == null) return false
        return intent.action == ACTION_OPEN_BRIEFING ||
            intent.getBooleanExtra(EXTRA_BRIEFING_HINT, false)
    }

    fun isAutoStartVoice(intent: Intent?): Boolean {
        if (intent == null) return false
        return intent.getBooleanExtra(EXTRA_AUTO_START_VOICE, false) ||
            intent.action == Intent.ACTION_ASSIST ||
            intent.action == "android.intent.action.VOICE_COMMAND"
    }

    fun resolveSettingsSection(intent: Intent?): String? {
        if (intent == null) return null
        val explicit = intent.getStringExtra(EXTRA_SETTINGS_SECTION)?.trim()
        if (!explicit.isNullOrEmpty()) return explicit
        return if (intent.action == ACTION_OPEN_BACKGROUND_SETTINGS) {
            "BACKGROUND_MONITORING"
        } else {
            null
        }
    }

    fun buildLaunchIntent(
        context: Context,
        tab: MyraLaunchTab,
        briefingHint: Boolean = false,
        autoStartVoice: Boolean = false
    ): Intent {
        val action = when {
            briefingHint -> ACTION_OPEN_BRIEFING
            tab == MyraLaunchTab.CHAT -> ACTION_OPEN_CHAT
            else -> ACTION_OPEN_VOICE
        }
        return Intent(context, MainActivity::class.java).apply {
            this.action = action
            putExtra(EXTRA_TARGET_TAB, tab.wireKey)
            putExtra(EXTRA_BRIEFING_HINT, briefingHint)
            putExtra(EXTRA_AUTO_START_VOICE, autoStartVoice)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
    }

    fun buildBackgroundMonitorLaunchIntent(context: Context): Intent =
        Intent(context, MainActivity::class.java).apply {
            action = ACTION_OPEN_BACKGROUND_SETTINGS
            putExtra(EXTRA_TARGET_TAB, MyraLaunchTab.SETTINGS.wireKey)
            putExtra(EXTRA_SETTINGS_SECTION, "BACKGROUND_MONITORING")
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP
        }

    fun buildAssistLaunchIntent(context: Context): Intent =
        Intent(context, MainActivity::class.java).apply {
            action = Intent.ACTION_ASSIST
            putExtra(EXTRA_TARGET_TAB, MyraLaunchTab.VOICE.wireKey)
            putExtra(EXTRA_AUTO_START_VOICE, true)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
}
