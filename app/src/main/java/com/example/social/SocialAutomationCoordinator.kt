package com.example.social

import android.content.Context
import android.graphics.Bitmap
import com.example.domain.model.AppSettings
import com.example.memory.MemorySecuritySanitizer
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

data class SocialActionHistoryEntry(
    val id: String = UUID.randomUUID().toString(),
    val timestampMillis: Long = System.currentTimeMillis(),
    val platform: String = "Facebook",
    val action: String,
    val target: String = "",
    val summary: String,
    val status: String,
    val verifiedState: String
)

data class SocialPolicyDecision(
    val allowed: Boolean,
    val reason: String,
    val requiresUserConfirmation: Boolean = false,
    val message: String = ""
)

/**
 * Coordinates security, explicit user authorization, "Myra Stop" emergency interruption,
 * duplicate post/comment prevention, and transparent audit history for voice social automation.
 */
@Singleton
class SocialAutomationCoordinator @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val emergencyStopFlag = AtomicBoolean(false)
    @Volatile
    private var activeAutomationJob: Job? = null
    @Volatile
    var latestAttachedBitmap: Bitmap? = null
        private set

    private val publishedSignatures = ConcurrentHashMap<String, Long>()
    private val historyLock = Any()
    private val _history = MutableStateFlow<List<SocialActionHistoryEntry>>(emptyList())
    val history: StateFlow<List<SocialActionHistoryEntry>> = _history.asStateFlow()

    private val historyFile: File by lazy {
        File(context.filesDir, "myra_social_action_history.json")
    }

    init {
        loadPersistedHistory()
    }

    fun cacheAttachedPhoto(bitmap: Bitmap?) {
        latestAttachedBitmap = bitmap
    }

    fun isEmergencyStopPhrase(utterance: String): Boolean {
        val clean = utterance.trim().lowercase()
        if (clean.isEmpty()) return false
        return EMERGENCY_STOP_PHRASES.any { phrase ->
            clean == phrase || clean.contains(phrase)
        }
    }

    fun requestEmergencyStop(reason: String = "Immediate voice stop requested ('Myra Stop')."): Boolean {
        val firstTrigger = emergencyStopFlag.compareAndSet(false, true)
        activeAutomationJob?.cancel(CancellationException(reason))
        activeAutomationJob = null
        if (firstTrigger) {
            recordAction(
                action = "emergency_stop",
                target = "Social Automation",
                summary = reason,
                status = "ABORTED_BY_USER",
                verifiedState = "stopped_by_user"
            )
        }
        return true
    }

    fun prepareNewRun(job: Job?) {
        emergencyStopFlag.set(false)
        activeAutomationJob = job
    }

    fun finishRun(job: Job?) {
        if (activeAutomationJob === job) {
            activeAutomationJob = null
        }
    }

    fun isStopRequested(): Boolean = emergencyStopFlag.get()

    fun throwIfStopped() {
        if (emergencyStopFlag.get()) {
            throw CancellationException("Social media automation halted immediately by 'Myra Stop'.")
        }
    }

    fun checkSensitiveContent(text: String): String? {
        val clean = text.trim()
        if (clean.isEmpty()) return null
        if (MemorySecuritySanitizer.containsSensitiveCredential(clean)) {
            return "Contains API keys, passwords, OTPs, or secret tokens."
        }
        if (SENSITIVE_PRIVACY_REGEXES.any { it.containsMatchIn(clean) }) {
            return "Contains private financial, NID/SSN, OTP verification, or personal contact credentials."
        }
        return null
    }

    fun evaluateAuthorizationPolicy(
        settings: AppSettings,
        action: String,
        explicitConfirmationProvided: Boolean
    ): SocialPolicyDecision {
        val norm = action.trim().lowercase()
        if (norm in NON_DESTRUCTIVE_ACTIONS) {
            return SocialPolicyDecision(allowed = true, reason = "read_or_navigation_allowed")
        }

        if (norm in PUBLISHING_ACTIONS) {
            if (!settings.socialAutoPublishEnabled && !explicitConfirmationProvided) {
                return SocialPolicyDecision(
                    allowed = false,
                    reason = "auto_publish_disabled",
                    requiresUserConfirmation = true,
                    message = "Automatic social publishing is currently off. Say 'Confirm and publish' to post this, or say 'Enable automatic Facebook publishing' to turn on auto-publish."
                )
            }
            if (settings.socialConfirmPublicActions && !explicitConfirmationProvided) {
                return SocialPolicyDecision(
                    allowed = false,
                    reason = "confirmation_required",
                    requiresUserConfirmation = true,
                    message = "Confirmation is required before publishing or sharing publicly on Facebook. Say 'Yes, publish it' to confirm."
                )
            }
        } else if (norm in PUBLIC_ENGAGEMENT_ACTIONS && settings.socialConfirmPublicActions && !explicitConfirmationProvided) {
            return SocialPolicyDecision(
                allowed = false,
                reason = "confirmation_required",
                requiresUserConfirmation = true,
                message = "Confirmation policy is active for public comments. Say 'Yes, post that comment' to confirm."
            )
        }

        return SocialPolicyDecision(allowed = true, reason = "authorized")
    }

    fun isDuplicateContent(action: String, content: String, target: String = "", nowMs: Long = System.currentTimeMillis()): Boolean {
        val normAction = action.trim().lowercase()
        if (normAction !in DEDUP_ACTIONS) return false
        val normContent = content.trim().lowercase().replace(Regex("\\s+"), " ")
        if (normContent.isEmpty()) return false
        val sig = buildSignature(normAction, normContent, target)
        val previous = publishedSignatures[sig] ?: return false
        return (nowMs - previous) < DUPLICATE_COOLDOWN_MS
    }

    fun markContentPublished(action: String, content: String, target: String = "", nowMs: Long = System.currentTimeMillis()) {
        val normAction = action.trim().lowercase()
        val normContent = content.trim().lowercase().replace(Regex("\\s+"), " ")
        if (normContent.isEmpty()) return
        val sig = buildSignature(normAction, normContent, target)
        publishedSignatures[sig] = nowMs
        // Prune stale signatures cleanly
        publishedSignatures.entries.removeIf { (_, ts) -> nowMs - ts > DUPLICATE_COOLDOWN_MS }
    }

    fun recordAction(
        action: String,
        target: String = "",
        summary: String,
        status: String,
        verifiedState: String
    ) {
        val entry = SocialActionHistoryEntry(
            action = action,
            target = target.take(80),
            summary = summary.take(260),
            status = status,
            verifiedState = verifiedState
        )
        synchronized(historyLock) {
            val updated = (listOf(entry) + _history.value).take(MAX_HISTORY_ENTRIES)
            _history.value = updated
            persistHistoryLocked(updated)
        }
    }

    fun getRecentHistory(limit: Int = 10): List<SocialActionHistoryEntry> =
        _history.value.take(limit.coerceIn(1, MAX_HISTORY_ENTRIES))

    fun clearHistory() {
        synchronized(historyLock) {
            _history.value = emptyList()
            runCatching { historyFile.delete() }
        }
    }

    private fun buildSignature(action: String, normalizedContent: String, target: String): String {
        val canonicalAction = if (action in PUBLISHING_ACTIONS) "publish_post" else "comment"
        val raw = "$canonicalAction|${target.trim().lowercase()}|$normalizedContent"
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun persistHistoryLocked(entries: List<SocialActionHistoryEntry>) {
        runCatching {
            val array = JSONArray()
            entries.forEach { item ->
                array.put(
                    JSONObject().apply {
                        put("id", item.id)
                        put("timestampMillis", item.timestampMillis)
                        put("platform", item.platform)
                        put("action", item.action)
                        put("target", item.target)
                        put("summary", item.summary)
                        put("status", item.status)
                        put("verifiedState", item.verifiedState)
                    }
                )
            }
            historyFile.writeText(array.toString())
        }
    }

    private fun loadPersistedHistory() {
        synchronized(historyLock) {
            runCatching {
                if (!historyFile.exists()) return
                val raw = historyFile.readText().trim()
                if (raw.isEmpty()) return
                val array = JSONArray(raw)
                val loaded = ArrayList<SocialActionHistoryEntry>(array.length())
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    loaded += SocialActionHistoryEntry(
                        id = obj.optString("id", UUID.randomUUID().toString()),
                        timestampMillis = obj.optLong("timestampMillis", 0L),
                        platform = obj.optString("platform", "Facebook"),
                        action = obj.optString("action", "unknown"),
                        target = obj.optString("target", ""),
                        summary = obj.optString("summary", ""),
                        status = obj.optString("status", "UNKNOWN"),
                        verifiedState = obj.optString("verifiedState", "")
                    )
                }
                _history.value = loaded.take(MAX_HISTORY_ENTRIES)
            }
        }
    }

    companion object {
        private const val DUPLICATE_COOLDOWN_MS = 10 * 60_000L
        private const val MAX_HISTORY_ENTRIES = 50

        private val NON_DESTRUCTIVE_ACTIONS = setOf(
            "open_facebook",
            "open",
            "open_home_feed",
            "open_videos",
            "open_profile_or_page",
            "search_posts_or_pages",
            "read_notifications",
            "navigate_feed",
            "scroll_next",
            "scroll_previous",
            "find_post",
            "discover_posts",
            "open_post_comments",
            "like",
            "react",
            "stop"
        )

        private val PUBLISHING_ACTIONS = setOf(
            "create_post",
            "create_photo_post",
            "post",
            "make_post",
            "publish_post",
            "new_post",
            "write_post",
            "share"
        )

        private val PUBLIC_ENGAGEMENT_ACTIONS = setOf(
            "comment",
            "like_and_comment",
            "reply",
            "reply_comment"
        )

        private val DEDUP_ACTIONS = setOf(
            "create_post",
            "create_photo_post",
            "post",
            "make_post",
            "publish_post",
            "new_post",
            "write_post",
            "comment",
            "like_and_comment",
            "reply",
            "reply_comment"
        )

        private val EMERGENCY_STOP_PHRASES = listOf(
            "myra stop",
            "stop myra",
            "hey myra stop",
            "মাইরা থামো",
            "মাইরা স্টপ",
            "মায়রা থামো",
            "থামো মাইরা",
            "stop posting",
            "stop facebook",
            "cancel social",
            "emergency stop"
        )

        private val SENSITIVE_PRIVACY_REGEXES = listOf(
            Regex("""\b(?:\d[ -]*?){13,19}\b"""), // Payment card numbers
            Regex("""(?i)\b(?:otp|pin|cvv|nid|ssn|bank\s*account|routing\s*number|private\s*key)\b\s*[:=\-]?\s*\d{3,}"""),
            Regex("""(?i)\b(?:my|amar|আমার)\s+(?:password|pin|otp|bank|card|nid|পাসওয়ার্ড|পিন|ওটিপি)\b""")
        )
    }
}
