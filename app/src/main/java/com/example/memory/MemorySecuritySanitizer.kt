package com.example.memory

/**
 * Prevents API keys, auth tokens, passwords, OTPs, PINs, and private keys
 * from ever being persisted into long-term chat memory or conversation summaries.
 */
object MemorySecuritySanitizer {

    private val apiKeyAndTokenRegexes = listOf(
        Regex("""AIza[0-9A-Za-z\-_]{18,}"""),
        Regex("""sk-or-(?:v1-)?[0-9A-Za-z\-_]{10,}"""),
        Regex("""sk-(?:proj-|live-|test-)?[0-9A-Za-z\-_]{12,}"""),
        Regex("""gsk_[0-9A-Za-z\-_]{12,}"""),
        Regex("""xai-[0-9A-Za-z\-_]{12,}"""),
        Regex("""hf_[0-9A-Za-z\-_]{12,}"""),
        Regex("""ghp_[0-9A-Za-z]{16,}"""),
        Regex("""Bearer\s+[A-Za-z0-9\-._~+/=]{10,}""", RegexOption.IGNORE_CASE),
        Regex("""eyJ[A-Za-z0-9\-_]{8,}\.[A-Za-z0-9\-_]{8,}\.[A-Za-z0-9\-_]{6,}"""),
        Regex("""-----BEGIN [A-Z ]*PRIVATE KEY-----[\s\S]*?-----END [A-Z ]*PRIVATE KEY-----""")
    )

    private val secretAssignmentRegex = Regex(
        """(?i)(password|passcode|pin|otp|secret(?:\s*key)?|api[\s_-]*key|access[\s_-]*token|refresh[\s_-]*token|auth[\s_-]*token|পাসওয়ার্ড|পাসওয়ার্ড|পিন|ওটিপি|টোকেন|সিক্রেট)\s*(?:is|হলো|হল|হলও|:|=|->)?\s*["'`]?([A-Za-z0-9!@#${'$'}%^&*()_+\-=.]{3,})["'`]?"""
    )

    private val pureSecretIntentRegex = Regex(
        """(?i)(?:my|amar|this|use|set|একটা|আমার)\s+(?:[a-z]+\s+){0,2}(?:api\s*key|password|passcode|pin|otp|token|secret|key|পাসওয়ার্ড|পাসওয়ার্ড|পিন|ওটিপি|টোকেন|এপিআই\s*কী)(?:\s|$|:|।|!|\.|,)"""
    )

    fun containsSensitiveCredential(text: String): Boolean {
        if (text.isBlank()) return false
        return apiKeyAndTokenRegexes.any { it.containsMatchIn(text) } ||
            secretAssignmentRegex.containsMatchIn(text)
    }

    /**
     * Returns null if the text is primarily a credential disclosure (so the candidate is blocked),
     * or returns redacted safe text if an otherwise valid note contained an inline token.
     */
    fun sanitizeOrReject(text: String): String? {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return null

        val hasHardToken = apiKeyAndTokenRegexes.any { it.containsMatchIn(trimmed) }
        val hasAssignment = secretAssignmentRegex.containsMatchIn(trimmed)

        if (!hasHardToken && !hasAssignment) {
            return trimmed
        }

        var cleaned = trimmed
        apiKeyAndTokenRegexes.forEach { regex ->
            cleaned = cleaned.replace(regex, "[REDACTED_CREDENTIAL]")
        }
        cleaned = secretAssignmentRegex.replace(cleaned) { match ->
            val label = match.groupValues.getOrNull(1).orEmpty()
            "$label [REDACTED_CREDENTIAL]"
        }

        if (pureSecretIntentRegex.containsMatchIn(trimmed)) {
            return null
        }

        val strippedRemainder = cleaned
            .replace("[REDACTED_CREDENTIAL]", "")
            .replace(
                Regex("""(?i)\b(remember|note|this|that|is|and|my|key|token|api|password|passcode|pin|otp|secret|use|gemini|openrouter|openai|bearer|হলো|হল|আমার|এটা|মনে|রেখো)\b"""),
                ""
            )
            .replace(Regex("""[:;,.!?।\-_]+"""), "")
            .trim()
        if (strippedRemainder.length < 18) {
            return null
        }
        return cleaned.trim()
    }
}
