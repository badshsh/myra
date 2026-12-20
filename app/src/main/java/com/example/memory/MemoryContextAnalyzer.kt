package com.example.memory

import java.util.UUID

/**
 * Analyzes user/assistant turns across English, Bangla, and Banglish without adding any UI.
 * Performs:
 * 1) Natural language memory intent recognition (remember, forget, recall, update, continue project)
 * 2) Important-information extraction into 9 logical categories
 * 3) Trivial chit-chat filtering & importance scoring
 * 4) Deterministic topic-slot resolution for smart versioned updates
 * 5) Structured extractive conversation summarization
 */
object MemoryContextAnalyzer {

    private val trivialOnlyRegex = Regex(
        """^(hi+|hello+|hey+|ok+|okay|cool|nice|thanks|thank you|thx|hmm+|yep|yes|no|bye|good morning|good night|assalamu alaikum|walaikum assalam|হাই|হ্যালো|ওকে|ঠিক আছে|ধন্যবাদ|আচ্ছা|হুম|হ্যাঁ|না|জি|ভালো)\W*$""",
        RegexOption.IGNORE_CASE
    )

    private val rememberIntentRegex = Regex(
        """(?i)(remember\s+this|don['’]?t\s+forget|keep\s+in\s+mind|note\s+that|save\s+this\s+in\s+memory|এটা\s+মনে\s+রেখো|মনে\s+রেখো|মনে\s+রাখবা|মনে\s+রাখিস|ভুলে\s+যাবে\s+না|mone\s+rekho|mone\s+rakhba)"""
    )

    private val forgetIntentRegex = Regex(
        """(?i)(forget\s+that|forget\s+about|forget\s+what\s+i\s+said|stop\s+remembering|erase\s+memory|delete\s+(?:the\s+)?memory|remove\s+(?:that\s+)?info|এই\s+তথ্যটা\s+আর\s+মনে\s+রেখো\s+না|আর\s+মনে\s+রেখো\s+না|মনে\s+রাখবে\s+না|ভুলে\s+যাও|মুছে\s+দাও|ডিলিট\s+করো|mone\s+rekho\s+na|bhule\s+jao|vule\s+jao)"""
    )

    private val continueProjectRegex = Regex(
        """(?i)(where\s+did\s+(?:we|i)\s+(?:stop|leave\s+off)|continue\s+(?:my\s+|the\s+)?(?:previous|last)?\s*(?:project|work)|resume\s+(?:my\s+)?project|আগের\s+কাজটা\s+কোথায়\s+শেষ|কাজটা\s+কোথায়\s+শেষ\s+করেছিলাম|আগের\s+project|আগের\s+প্রজেক্ট|আগের\s+কাজ\s+চালিয়ে\s+যাও|আগের\s+কাজ\s+শুরু)"""
    )

    private val recallIntentRegex = Regex(
        """(?i)(what\s+did\s+i\s+(?:say|tell\s+you)|do\s+you\s+remember|what\s+was\s+my\s+(?:previous|last)|previous\s+status\s+of\s+my\s+project|আমি\s+আগে\s+কী\s+বলেছিলাম|আগে\s+কী\s+বলেছিলাম|আমার\s+project-?এর\s+আগের\s+অবস্থা|আমার\s+প্রজেক্টের\s+আগের\s+অবস্থা|মনে\s+আছে\s+কি|ki\s+bolechilam)"""
    )

    private val updateIntentRegex = Regex(
        """(?i)(আপডেট\s+করো|আপডেট\s+করে\s+দাও|update\s+(?:this|that|my)|actually\s+i\s+switched\s+to|instead\s+of\s+.+\s+use|now\s+i\s+(?:use|prefer|work\s+on)|পরিবর্তন\s+করে|বদলে\s+দাও|এখন\s+ব্যবহার\s+করছি|ekhon\s+ami\s+.*use\s+korchi)"""
    )

    fun detectIntent(userText: String): NaturalLanguageMemoryIntent {
        val text = userText.trim()
        if (text.isEmpty()) return NaturalLanguageMemoryIntent.NONE
        return when {
            forgetIntentRegex.containsMatchIn(text) -> NaturalLanguageMemoryIntent.FORGET
            continueProjectRegex.containsMatchIn(text) -> NaturalLanguageMemoryIntent.CONTINUE_PROJECT
            recallIntentRegex.containsMatchIn(text) -> NaturalLanguageMemoryIntent.RECALL
            updateIntentRegex.containsMatchIn(text) -> NaturalLanguageMemoryIntent.UPDATE
            rememberIntentRegex.containsMatchIn(text) -> NaturalLanguageMemoryIntent.REMEMBER
            else -> NaturalLanguageMemoryIntent.NONE
        }
    }

    fun analyzeTurn(
        userText: String,
        assistantText: String = "",
        historySnippets: List<String> = emptyList()
    ): MemoryAnalysisResult {
        val rawUser = userText.trim()
        if (rawUser.isEmpty()) {
            return MemoryAnalysisResult(intent = NaturalLanguageMemoryIntent.NONE, shouldSkipBlindSave = true)
        }

        val intent = detectIntent(rawUser)

        if (intent == NaturalLanguageMemoryIntent.FORGET) {
            val strippedTarget = extractForgetTarget(rawUser)
            return MemoryAnalysisResult(
                intent = NaturalLanguageMemoryIntent.FORGET,
                forgetQuery = strippedTarget.ifBlank { historySnippets.lastOrNull().orEmpty() }
            )
        }

        if (intent == NaturalLanguageMemoryIntent.RECALL || intent == NaturalLanguageMemoryIntent.CONTINUE_PROJECT) {
            return MemoryAnalysisResult(
                intent = intent,
                recallQuery = rawUser
            )
        }

        // Security gate: redact or reject credentials/API keys immediately
        val sanitizedUser = MemorySecuritySanitizer.sanitizeOrReject(rawUser)
            ?: return MemoryAnalysisResult(intent = intent, shouldSkipBlindSave = true)

        if (trivialOnlyRegex.matches(sanitizedUser) && intent == NaturalLanguageMemoryIntent.NONE) {
            return MemoryAnalysisResult(intent = intent, shouldSkipBlindSave = true)
        }

        val candidates = mutableListOf<MemoryCandidate>()
        val isExplicitRemember = intent == NaturalLanguageMemoryIntent.REMEMBER
        val isExplicitUpdate = intent == NaturalLanguageMemoryIntent.UPDATE

        // Split multi-sentence inputs cleanly so distinct facts become clean candidates
        val clauses = sanitizedUser
            .split(Regex("""(?<=[.!?।;\n])\s+"""))
            .map { it.trim() }
            .filter { it.length >= 8 }
            .ifEmpty { listOf(sanitizedUser) }

        for (clause in clauses) {
            val cleanedClause = stripMemoryCommandPrefix(clause).trim()
            if (cleanedClause.length < 6 || trivialOnlyRegex.matches(cleanedClause)) continue

            // Extract specific structured patterns first
            extractUserIdentityCandidate(cleanedClause, isExplicitRemember || isExplicitUpdate)?.let {
                candidates += it
            }
            extractPreferenceCandidate(cleanedClause, isExplicitRemember || isExplicitUpdate)?.let {
                candidates += it
            }
            extractInstructionCandidate(cleanedClause, isExplicitRemember || isExplicitUpdate)?.let {
                candidates += it
            }
            extractDecisionOrWorkflowOrEventCandidate(cleanedClause, isExplicitRemember || isExplicitUpdate)?.let {
                candidates += it
            }
            extractProjectOrTechCandidate(cleanedClause, isExplicitRemember || isExplicitUpdate)?.let {
                candidates += it
            }

            // If user explicitly asked to remember/update something not matched above, store as confirmed memory
            if ((isExplicitRemember || isExplicitUpdate) && candidates.none { it.content == cleanedClause }) {
                val category = classifyCategory(cleanedClause)
                candidates += MemoryCandidate(
                    category = category,
                    content = cleanedClause,
                    summary = summarizeSingleFact(cleanedClause),
                    topicKey = deriveTopicKey(category, cleanedClause),
                    baseImportance = 0.88f,
                    confidence = 0.94f,
                    isUserConfirmed = true,
                    isExplicitUpdate = isExplicitUpdate
                )
            }
        }

        // Also capture durable project/decision confirmations when no explicit prefix was used,
        // if clause contains meaningful substance (> 24 chars and not a simple transient question).
        if (candidates.isEmpty() && !isPureQuestion(sanitizedUser) && sanitizedUser.length >= 24) {
            val category = classifyCategory(sanitizedUser)
            val evaluated = evaluateImportance(category, sanitizedUser, isUserConfirmed = false)
            if (evaluated >= IMPORTANCE_THRESHOLD) {
                candidates += MemoryCandidate(
                    category = category,
                    content = sanitizedUser,
                    summary = summarizeSingleFact(sanitizedUser),
                    topicKey = deriveTopicKey(category, sanitizedUser),
                    baseImportance = evaluated,
                    confidence = 0.78f,
                    isUserConfirmed = false,
                    isExplicitUpdate = isExplicitUpdate
                )
            }
        }

        // Also extract high-signal assistant decisions/plans only if user didn't negate them and assistant is non-trivial
        val cleanAssistant = MemorySecuritySanitizer.sanitizeOrReject(assistantText).orEmpty()
        if (cleanAssistant.isNotBlank() && candidates.any { it.category == MemoryCategory.PROJECT || it.category == MemoryCategory.TASK_WORKFLOW }) {
            extractAssistantNextStep(cleanAssistant)?.let { step ->
                candidates += step
            }
        }

        val dedupedByContent = candidates
            .distinctBy { it.content.lowercase() }
            .filter { it.baseImportance >= IMPORTANCE_THRESHOLD }

        return MemoryAnalysisResult(
            intent = intent,
            candidates = dedupedByContent,
            shouldSkipBlindSave = dedupedByContent.isEmpty()
        )
    }

    fun evaluateImportance(
        category: MemoryCategory,
        text: String,
        isUserConfirmed: Boolean
    ): Float {
        if (trivialOnlyRegex.matches(text.trim())) return 0.10f
        var score = when (category) {
            MemoryCategory.USER_PROFILE -> 0.86f
            MemoryCategory.INSTRUCTION -> 0.84f
            MemoryCategory.PROJECT -> 0.80f
            MemoryCategory.TECHNICAL -> 0.78f
            MemoryCategory.DECISION -> 0.76f
            MemoryCategory.PERSONAL_PREFERENCE -> 0.74f
            MemoryCategory.TASK_WORKFLOW -> 0.72f
            MemoryCategory.IMPORTANT_EVENT -> 0.70f
            MemoryCategory.CONVERSATION -> 0.48f
        }
        if (isUserConfirmed) score += 0.14f
        if (text.length in 30..240) score += 0.04f
        if (isPureQuestion(text) && !isUserConfirmed) score -= 0.30f
        return score.coerceIn(0f, 1.0f)
    }

    fun buildExtractiveSummary(
        userId: String,
        conversationId: String,
        turns: List<Pair<String, String>>
    ): ConversationSummaryRecord? {
        val cleanTurns = turns.mapNotNull { (u, a) ->
            val su = MemorySecuritySanitizer.sanitizeOrReject(u)
            val sa = MemorySecuritySanitizer.sanitizeOrReject(a) ?: ""
            if (su == null && sa.isBlank()) null else (su ?: "") to sa
        }
        if (cleanTurns.isEmpty()) return null

        val userStatements = cleanTurns.map { it.first }.filter { it.isNotBlank() && !trivialOnlyRegex.matches(it) }
        if (userStatements.isEmpty()) return null

        val learnedFacts = linkedSetOf<String>()
        val decisions = linkedSetOf<String>()
        val unfinished = linkedSetOf<String>()
        val nextInstructions = linkedSetOf<String>()

        for ((u, a) in cleanTurns) {
            val analysis = analyzeTurn(u, a)
            for (c in analysis.candidates) {
                when (c.category) {
                    MemoryCategory.DECISION -> decisions += c.summary
                    MemoryCategory.INSTRUCTION -> nextInstructions += c.summary
                    MemoryCategory.TASK_WORKFLOW, MemoryCategory.PROJECT -> {
                        if (looksUnfinished(u) || looksUnfinished(a)) {
                            unfinished += c.summary
                        } else {
                            learnedFacts += c.summary
                        }
                    }
                    else -> learnedFacts += c.summary
                }
            }
            if (looksUnfinished(u)) {
                unfinished += summarizeSingleFact(u)
            }
        }

        val topicHint = userStatements.take(3).joinToString(" | ") { summarizeSingleFact(it, 90) }
        val discussion = "Topics covered (${cleanTurns.size} turns): $topicHint"

        return ConversationSummaryRecord(
            id = UUID.nameUUIDFromBytes("$userId:$conversationId".toByteArray()).toString(),
            userId = userId,
            conversationId = conversationId,
            discussionSummary = discussion,
            learnedFacts = learnedFacts.take(5),
            decisionsMade = decisions.take(4),
            unfinishedWork = unfinished.take(4),
            nextInstructions = nextInstructions.take(4),
            messageCount = cleanTurns.size * 2,
            updatedAtMillis = System.currentTimeMillis()
        )
    }

    private fun extractUserIdentityCandidate(clause: String, confirmed: Boolean): MemoryCandidate? {
        val namePatterns = listOf(
            Regex("""(?i)\b(?:my\s+name\s+is|call\s+me|i\s+am|i['’]m)\s+([A-Za-z][A-Za-z .'-]{1,28})\b"""),
            Regex("""(?:আমার\s+নাম|আমাকে\s+ডাকবে|আমি\s+হলাম)\s+([^\s,.!?।]{2,28})""")
        )
        for (regex in namePatterns) {
            val match = regex.find(clause)
            val candidateName = match?.groupValues?.getOrNull(1)?.trim()
            if (!candidateName.isNullOrBlank() &&
                candidateName.lowercase() !in setOf("building", "working", "using", "trying", "making", "doing", "a", "an", "the")
            ) {
                val fact = "User's name/identity: $candidateName (from: $clause)"
                return MemoryCandidate(
                    category = MemoryCategory.USER_PROFILE,
                    content = fact,
                    summary = "User prefers to be called $candidateName.",
                    topicKey = "user_profile:name",
                    baseImportance = 0.96f,
                    confidence = 0.95f,
                    isUserConfirmed = true,
                    isExplicitUpdate = confirmed
                )
            }
        }

        val roleRegex = Regex("""(?i)\b(i\s+am\s+(?:a|an)\s+(?:android\s+developer|software\s+engineer|student|designer|founder|doctor|teacher)|ami\s+ekjon\s+.+|আমি\s+একজন\s+.+)""")
        if (roleRegex.containsMatchIn(clause)) {
            return MemoryCandidate(
                category = MemoryCategory.USER_PROFILE,
                content = clause,
                summary = summarizeSingleFact(clause),
                topicKey = "user_profile:role",
                baseImportance = 0.88f,
                confidence = 0.88f,
                isUserConfirmed = confirmed,
                isExplicitUpdate = confirmed
            )
        }
        return null
    }

    private fun extractPreferenceCandidate(clause: String, confirmed: Boolean): MemoryCandidate? {
        val prefRegex = Regex(
            """(?i)(\bi\s+(?:like|love|prefer|dislike|hate|want|usually)\b|\b(?:always|please)\s+respond\s+in\b|আমার\s+পছন্দ|আমি\s+পছন্দ\s+করি|আমি\s+অপছন্দ\s+করি|আমার\s+ভালো\s+লাগে|সংক্ষেপে\s+উত্তর|bangla[- ]?english\s+mix|banglish)"""
        )
        if (!prefRegex.containsMatchIn(clause)) return null

        val topic = when {
            clause.contains("bangla", true) || clause.contains("english", true) ||
                clause.contains("hindi", true) || clause.contains("বাংলা") || clause.contains("ভাষা") ->
                "personal_preference:language"
            clause.contains("short", true) || clause.contains("concise", true) ||
                clause.contains("detail", true) || clause.contains("সংক্ষেপ") ->
                "personal_preference:response_style"
            else -> deriveTopicKey(MemoryCategory.PERSONAL_PREFERENCE, clause)
        }
        return MemoryCandidate(
            category = MemoryCategory.PERSONAL_PREFERENCE,
            content = clause,
            summary = summarizeSingleFact(clause),
            topicKey = topic,
            baseImportance = evaluateImportance(MemoryCategory.PERSONAL_PREFERENCE, clause, confirmed),
            confidence = 0.86f,
            isUserConfirmed = confirmed,
            isExplicitUpdate = confirmed
        )
    }

    private fun extractInstructionCandidate(clause: String, confirmed: Boolean): MemoryCandidate? {
        val instRegex = Regex(
            """(?i)(\balways\s+(?:use|write|keep|answer|reply|follow|format)\b|\bnever\s+(?:use|do|mention|add)\b|\bfrom\s+now\s+on\b|সবসময়|সবসময়|এখন\s+থেকে|মনে\s+রাখবে\s+যে|আমার\s+নিয়ম|rule\s*:|instruction\s*:)"""
        )
        if (!instRegex.containsMatchIn(clause)) return null

        return MemoryCandidate(
            category = MemoryCategory.INSTRUCTION,
            content = clause,
            summary = summarizeSingleFact(clause),
            topicKey = deriveTopicKey(MemoryCategory.INSTRUCTION, clause),
            baseImportance = evaluateImportance(MemoryCategory.INSTRUCTION, clause, isUserConfirmed = true),
            confidence = 0.90f,
            isUserConfirmed = true,
            isExplicitUpdate = confirmed
        )
    }

    private fun extractProjectOrTechCandidate(clause: String, confirmed: Boolean): MemoryCandidate? {
        val lower = clause.lowercase()
        val isAiProviderChoice = lower.contains("openrouter") || lower.contains("deepseek") ||
            lower.contains("chatgpt") || lower.contains("openai") || lower.contains("grok") ||
            lower.contains("gemini") || lower.contains("claude") || lower.contains("ai model") ||
            lower.contains("ওপেনরাউটার") || lower.contains("জেমিনি") || lower.contains("এআই মডেল")

        val isProjectBuilding = Regex(
            """(?i)(building|creating|developing|working\s+on|making)\s+(?:a\s+|an\s+|new\s+)?(?:android\s+|web\s+|ai\s+)?(?:app|project|system|feature)|android\s+project|নতুন\s+.*প্রজেক্ট|তৈরি\s+করছি|বানাচ্ছি|প্রজেক্টের\s+কাজ"""
        ).containsMatchIn(clause)

        val isTechStack = lower.contains("kotlin") || lower.contains("jetpack compose") ||
            lower.contains("room") || lower.contains("firebase") || lower.contains("firestore") ||
            lower.contains("mvvm") || lower.contains("hilt") || lower.contains("retrofit") ||
            lower.contains("okhttp")

        return when {
            isAiProviderChoice && !isPureQuestion(clause) -> {
                MemoryCandidate(
                    category = MemoryCategory.TECHNICAL,
                    content = clause,
                    summary = summarizeSingleFact(clause),
                    topicKey = "technical:ai_model_provider",
                    baseImportance = evaluateImportance(MemoryCategory.TECHNICAL, clause, confirmed),
                    confidence = 0.90f,
                    isUserConfirmed = confirmed,
                    isExplicitUpdate = true // Provider choice cleanly supersedes older provider choices
                )
            }
            isProjectBuilding -> {
                MemoryCandidate(
                    category = MemoryCategory.PROJECT,
                    content = clause,
                    summary = summarizeSingleFact(clause),
                    topicKey = deriveProjectTopicKey(clause),
                    baseImportance = evaluateImportance(MemoryCategory.PROJECT, clause, confirmed),
                    confidence = 0.89f,
                    isUserConfirmed = confirmed,
                    isExplicitUpdate = confirmed
                )
            }
            isTechStack && !isPureQuestion(clause) -> {
                MemoryCandidate(
                    category = MemoryCategory.TECHNICAL,
                    content = clause,
                    summary = summarizeSingleFact(clause),
                    topicKey = deriveTopicKey(MemoryCategory.TECHNICAL, clause),
                    baseImportance = evaluateImportance(MemoryCategory.TECHNICAL, clause, confirmed),
                    confidence = 0.84f,
                    isUserConfirmed = confirmed,
                    isExplicitUpdate = confirmed
                )
            }
            else -> null
        }
    }

    private fun extractDecisionOrWorkflowOrEventCandidate(clause: String, confirmed: Boolean): MemoryCandidate? {
        val decisionRegex = Regex("""(?i)(\bwe\s+decided\b|\bi\s+decided\b|\bswitched\s+to\b|\bchosen\b|\binstead\s+of\b|সিদ্ধান্ত\s+নিয়েছি|সিদ্ধান্ত\s+নিয়েছি|ফাইনাল\s+করেছি|বেছে\s+নিয়েছি|এখন\s+.*\s+ব্যবহার\s+করব)""")
        val taskRegex = Regex("""(?i)(\bneed\s+to\s+finish\b|\btodo\b|\bnext\s+step\b|\bremaining\s+work\b|\bpending\b|\bin\s+progress\b|বাকি\s+আছে|শেষ\s+করতে\s+হবে|পরের\s+ধাপ|কাজ\s+বাকি)""")
        val eventRegex = Regex("""(?i)(\bexam\b|\binterview\b|\bmeeting\b|\bdeadline\b|\blaunch\b|\bbirthday\b|\btomorrow\b|\bnext\s+week\b|পরীক্ষা|ইন্টারভিউ|মিটিং|ডেডলাইন|জন্মদিন|আগামীকাল)""")

        return when {
            decisionRegex.containsMatchIn(clause) -> {
                val topic = if (clause.contains("gemini", true) || clause.contains("openrouter", true) || clause.contains("model", true)) {
                    "technical:ai_model_provider"
                } else {
                    deriveTopicKey(MemoryCategory.DECISION, clause)
                }
                MemoryCandidate(
                    category = MemoryCategory.DECISION,
                    content = clause,
                    summary = summarizeSingleFact(clause),
                    topicKey = topic,
                    baseImportance = evaluateImportance(MemoryCategory.DECISION, clause, confirmed),
                    confidence = 0.87f,
                    isUserConfirmed = confirmed,
                    isExplicitUpdate = true
                )
            }
            taskRegex.containsMatchIn(clause) -> MemoryCandidate(
                category = MemoryCategory.TASK_WORKFLOW,
                content = clause,
                summary = summarizeSingleFact(clause),
                topicKey = deriveTopicKey(MemoryCategory.TASK_WORKFLOW, clause),
                baseImportance = evaluateImportance(MemoryCategory.TASK_WORKFLOW, clause, confirmed),
                confidence = 0.82f,
                isUserConfirmed = confirmed,
                isExplicitUpdate = confirmed
            )
            eventRegex.containsMatchIn(clause) && !isPureQuestion(clause) -> MemoryCandidate(
                category = MemoryCategory.IMPORTANT_EVENT,
                content = clause,
                summary = summarizeSingleFact(clause),
                topicKey = deriveTopicKey(MemoryCategory.IMPORTANT_EVENT, clause),
                baseImportance = evaluateImportance(MemoryCategory.IMPORTANT_EVENT, clause, confirmed),
                confidence = 0.80f,
                isUserConfirmed = confirmed,
                isExplicitUpdate = confirmed
            )
            else -> null
        }
    }

    private fun extractAssistantNextStep(cleanAssistant: String): MemoryCandidate? {
        val lines = cleanAssistant.lines()
            .map { it.trim().trimStart('-', '*', '•', '1', '2', '3', '.') .trim() }
            .filter { it.length in 20..180 }
        val stepLine = lines.firstOrNull { line ->
            line.contains("next step", true) || line.contains("unfinished", true) ||
                line.contains("remaining", true) || line.contains("পরের ধাপ")
        } ?: return null

        return MemoryCandidate(
            category = MemoryCategory.TASK_WORKFLOW,
            content = stepLine,
            summary = summarizeSingleFact(stepLine),
            topicKey = deriveTopicKey(MemoryCategory.TASK_WORKFLOW, stepLine),
            baseImportance = 0.72f,
            confidence = 0.72f,
            isUserConfirmed = false
        )
    }

    private fun classifyCategory(text: String): MemoryCategory {
        val lower = text.lowercase()
        return when {
            lower.contains("name") || lower.contains("নাম") || lower.contains("পরিচয়") -> MemoryCategory.USER_PROFILE
            lower.contains("always") || lower.contains("never") || lower.contains("সবসময়") || lower.contains("নিয়ম") -> MemoryCategory.INSTRUCTION
            lower.contains("prefer") || lower.contains("like") || lower.contains("পছন্দ") || lower.contains("ভাষা") -> MemoryCategory.PERSONAL_PREFERENCE
            lower.contains("openrouter") || lower.contains("gemini") || lower.contains("api") || lower.contains("kotlin") || lower.contains("room") || lower.contains("database") -> MemoryCategory.TECHNICAL
            lower.contains("project") || lower.contains("app") || lower.contains("প্রজেক্ট") || lower.contains("অ্যাপ") -> MemoryCategory.PROJECT
            lower.contains("decided") || lower.contains("switched") || lower.contains("সিদ্ধান্ত") -> MemoryCategory.DECISION
            lower.contains("task") || lower.contains("todo") || lower.contains("remaining") || lower.contains("বাকি") -> MemoryCategory.TASK_WORKFLOW
            lower.contains("meeting") || lower.contains("deadline") || lower.contains("exam") || lower.contains("মিটিং") -> MemoryCategory.IMPORTANT_EVENT
            else -> MemoryCategory.CONVERSATION
        }
    }

    private fun deriveProjectTopicKey(clause: String): String {
        val lower = clause.lowercase()
        return when {
            lower.contains("myra") -> "project:myra_app"
            lower.contains("android") || lower.contains("অ্যান্ড্রয়েড") -> "project:android_app"
            lower.contains("web") || lower.contains("website") -> "project:web_app"
            else -> deriveTopicKey(MemoryCategory.PROJECT, clause)
        }
    }

    private fun deriveTopicKey(category: MemoryCategory, text: String): String {
        val lower = text.lowercase()
        if (lower.contains("openrouter") || lower.contains("gemini") || lower.contains("deepseek") ||
            lower.contains("chatgpt") || lower.contains("grok") || lower.contains("ai model") ||
            lower.contains("ai provider")
        ) {
            return "technical:ai_model_provider"
        }
        val significantTokens = SemanticMemoryEngine.tokenizeNormalized(text)
            .sorted()
            .take(3)
        val suffix = if (significantTokens.isEmpty()) "general" else significantTokens.joinToString("_")
        return "${category.name.lowercase()}:$suffix"
    }

    private fun extractForgetTarget(rawUser: String): String {
        return rawUser
            .replace(forgetIntentRegex, " ")
            .replace(Regex("""(?i)\b(please|pls|plz|the|that|this|info|information|about|my|টা|আর|একটু)\b"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    private fun stripMemoryCommandPrefix(clause: String): String =
        clause
            .replace(rememberIntentRegex, " ")
            .replace(updateIntentRegex, " ")
            .replace(Regex("""^[,:\s-]+"""), "")
            .replace(Regex("""\s+"""), " ")
            .trim()

    private fun summarizeSingleFact(text: String, maxLen: Int = 140): String {
        val singleLine = text.replace(Regex("""\s+"""), " ").trim()
        return if (singleLine.length <= maxLen) singleLine else singleLine.take(maxLen - 3).trimEnd() + "..."
    }

    private fun isPureQuestion(text: String): Boolean {
        val t = text.trim()
        if (t.endsWith("?") || t.endsWith("কী?") || t.endsWith("কি?")) return true
        return Regex("""(?i)^(what|why|how|when|where|who|which|can\s+you|could\s+you|do\s+you|tell\s+me|কীভাবে|কেন|কোথায়|কখন|কেমন)\b""").containsMatchIn(t)
    }

    private fun looksUnfinished(text: String): Boolean {
        val lower = text.lowercase()
        return lower.contains("todo") || lower.contains("pending") || lower.contains("unfinished") ||
            lower.contains("remaining") || lower.contains("need to") || lower.contains("next") ||
            lower.contains("বাকি") || lower.contains("শেষ হয়নি") || lower.contains("পরে করব")
    }

    private const val IMPORTANCE_THRESHOLD = 0.50f
}
