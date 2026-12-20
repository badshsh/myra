package com.example.memory

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

@Serializable
private data class SummaryPayloadWire(
    val discussionSummary: String,
    val learnedFacts: List<String>,
    val decisionsMade: List<String>,
    val unfinishedWork: List<String>,
    val nextInstructions: List<String>
)

/**
 * Central, model-agnostic automatic memory orchestrator for MYRA.
 *
 * Works identically behind Gemini (Firebase AI Logic / BYOK), OpenRouter/OpenAI-compatible models,
 * and Gemini Live Voice without introducing any user-facing Memory UI.
 */
class MemoryManager(
    private val dao: MemoryDao,
    private val cipher: MemoryCipher
) {
    private val writeMutex = Mutex()
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun processConversationTurn(
        userId: String,
        conversationId: String,
        userText: String,
        assistantText: String = "",
        source: MemorySource = MemorySource.TEXT_CHAT,
        historySnippets: List<String> = emptyList()
    ): MemoryProcessingReport = withContext(Dispatchers.IO) {
        if (userId.isBlank() || userText.isBlank()) {
            return@withContext MemoryProcessingReport(
                intentHandled = NaturalLanguageMemoryIntent.NONE,
                savedCount = 0,
                updatedCount = 0,
                forgottenCount = 0,
                deduplicatedCount = 0,
                blockedSecretCount = 0
            )
        }

        writeMutex.withLock {
            var blockedSecrets = 0
            if (MemorySecuritySanitizer.containsSensitiveCredential(userText) &&
                MemorySecuritySanitizer.sanitizeOrReject(userText) == null
            ) {
                blockedSecrets++
            }

            val analysis = MemoryContextAnalyzer.analyzeTurn(
                userText = userText,
                assistantText = assistantText,
                historySnippets = historySnippets
            )

            if (analysis.intent == NaturalLanguageMemoryIntent.FORGET) {
                val forgotten = forgetMemoriesLocked(
                    userId = userId,
                    query = analysis.forgetQuery.orEmpty(),
                    fallbackConversationId = conversationId
                )
                return@withLock MemoryProcessingReport(
                    intentHandled = NaturalLanguageMemoryIntent.FORGET,
                    savedCount = 0,
                    updatedCount = 0,
                    forgottenCount = forgotten,
                    deduplicatedCount = 0,
                    blockedSecretCount = blockedSecrets
                )
            }

            var saved = 0
            var updated = 0
            var deduplicated = 0
            val now = System.currentTimeMillis()

            for (candidate in analysis.candidates) {
                val safeContent = MemorySecuritySanitizer.sanitizeOrReject(candidate.content)
                val safeSummary = MemorySecuritySanitizer.sanitizeOrReject(candidate.summary)
                if (safeContent == null || safeSummary == null) {
                    blockedSecrets++
                    continue
                }

                val normalizedContent = SemanticMemoryEngine.normalizeText(safeContent)
                val contentHash = cipher.sha256Hex("${userId}|$normalizedContent")

                // 1) Exact duplicate prevention
                val existingSameHash = dao.findActiveByHash(userId, contentHash)
                if (existingSameHash != null) {
                    val boosted = existingSameHash.copy(
                        importanceScore = maxOf(existingSameHash.importanceScore, candidate.baseImportance),
                        confidenceScore = maxOf(existingSameHash.confidenceScore, candidate.confidence),
                        isUserConfirmed = existingSameHash.isUserConfirmed || candidate.isUserConfirmed,
                        updatedAtMillis = now,
                        lastAccessedMillis = now
                    ).withChecksum(cipher)
                    dao.upsertMemory(boosted)
                    deduplicated++
                    continue
                }

                // 2) Smart versioning & conflict/update detection
                val sameTopicActive = dao.getActiveByTopicKey(userId, candidate.topicKey)
                val sameCategoryActive = dao.getActiveByCategories(userId, listOf(candidate.category.name), limit = 30)
                val candidateVec = SemanticMemoryEngine.computeVector(safeContent)

                val conflictingIds = linkedSetOf<String>()
                for (row in sameTopicActive) {
                    // Topic slots like user_profile:name or technical:ai_model_provider cleanly supersede
                    if (isSingleValueTopicSlot(candidate.topicKey) || candidate.isExplicitUpdate) {
                        conflictingIds += row.id
                    }
                }
                for (row in sameCategoryActive) {
                    if (row.id in conflictingIds) continue
                    val rowVec = SemanticMemoryEngine.decodeVector(row.semanticVectorEncoded)
                    val sim = SemanticMemoryEngine.cosineSimilarity(candidateVec, rowVec)
                    if (sim >= NEAR_DUPLICATE_THRESHOLD) {
                        if (candidate.isExplicitUpdate || safeContent.length >= decodeRecord(row)?.content.orEmpty().length) {
                            conflictingIds += row.id
                        }
                    }
                }

                val newId = UUID.randomUUID().toString()
                val concepts = SemanticMemoryEngine.extractConceptTags("$safeContent $safeSummary")
                val effectiveSource = if (analysis.intent == NaturalLanguageMemoryIntent.REMEMBER ||
                    analysis.intent == NaturalLanguageMemoryIntent.UPDATE
                ) {
                    MemorySource.EXPLICIT_COMMAND
                } else {
                    source
                }

                val newEntity = MemoryEntity(
                    id = newId,
                    userId = userId,
                    category = candidate.category.name,
                    contentCipher = cipher.encrypt(safeContent),
                    summaryCipher = cipher.encrypt(safeSummary),
                    topicKey = candidate.topicKey,
                    contentHash = contentHash,
                    semanticVectorEncoded = SemanticMemoryEngine.encodeVector(candidateVec),
                    conceptTags = concepts.joinToString(","),
                    importanceScore = candidate.baseImportance.coerceIn(0f, 1f),
                    confidenceScore = candidate.confidence.coerceIn(0f, 1f),
                    isUserConfirmed = candidate.isUserConfirmed,
                    isActive = true,
                    supersededById = null,
                    source = effectiveSource.name,
                    conversationId = conversationId,
                    retryCount = 0,
                    pendingSync = false,
                    integrityChecksum = "",
                    createdAtMillis = now,
                    updatedAtMillis = now,
                    lastAccessedMillis = now
                ).withChecksum(cipher)

                if (conflictingIds.isNotEmpty()) {
                    dao.supersedeAndInsert(
                        userId = userId,
                        oldIds = conflictingIds.toList(),
                        newEntity = newEntity
                    )
                    updated++
                } else {
                    dao.upsertMemory(newEntity)
                    saved++
                }
            }

            MemoryProcessingReport(
                intentHandled = analysis.intent,
                savedCount = saved,
                updatedCount = updated,
                forgottenCount = 0,
                deduplicatedCount = deduplicated,
                blockedSecretCount = blockedSecrets
            )
        }
    }

    suspend fun retrieveRelevantContext(
        userId: String,
        query: String,
        activeConversationId: String? = null,
        limit: Int = DEFAULT_MEMORY_LIMIT
    ): MemoryRetrievalResult = withContext(Dispatchers.IO) {
        if (userId.isBlank()) {
            return@withContext MemoryRetrievalResult(emptyList(), emptyList(), "")
        }

        val intent = MemoryContextAnalyzer.detectIntent(query)
        val rawEntities = dao.getActiveMemoriesForUser(userId, limit = 250)
        val now = System.currentTimeMillis()
        val decodedPairs = mutableListOf<Pair<MemoryEntity, MemoryRecord>>()
        val corruptedIds = mutableListOf<String>()

        for (entity in rawEntities) {
            if (!verifyChecksum(entity)) {
                corruptedIds += entity.id
                continue
            }
            val decoded = decodeRecord(entity)
            if (decoded == null) {
                corruptedIds += entity.id
                continue
            }
            decodedPairs += entity to decoded
        }

        if (corruptedIds.isNotEmpty()) {
            Log.w(TAG, "Quarantining ${corruptedIds.size} corrupted memory rows for user=$userId")
            dao.deleteMemoriesByIds(userId, corruptedIds)
        }

        val queryVec = SemanticMemoryEngine.computeVector(query)
        val queryConcepts = SemanticMemoryEngine.extractConceptTags(query)
        val queryTokens = SemanticMemoryEngine.tokenizeNormalized(query)

        val scored = decodedPairs.map { (entity, record) ->
            val recordVec = SemanticMemoryEngine.decodeVector(entity.semanticVectorEncoded)
            val recordConcepts = entity.conceptTags
                .split(',')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .toSet()

            var score = SemanticMemoryEngine.scoreRecord(
                queryText = query,
                queryVector = queryVec,
                queryConcepts = queryConcepts,
                queryTokens = queryTokens,
                record = record,
                recordVector = recordVec,
                recordConcepts = recordConcepts,
                nowMillis = now
            )

            // Boost project/unfinished task context when user asks to recall or resume previous work
            if (intent == NaturalLanguageMemoryIntent.CONTINUE_PROJECT || intent == NaturalLanguageMemoryIntent.RECALL) {
                if (record.category in setOf(
                        MemoryCategory.PROJECT,
                        MemoryCategory.TASK_WORKFLOW,
                        MemoryCategory.TECHNICAL,
                        MemoryCategory.DECISION
                    )
                ) {
                    score = (score + 0.18f).coerceAtMost(1.0f)
                }
            }
            MemoryRetrievalItem(record = record, relevanceScore = score)
        }.sortedByDescending { it.relevanceScore }

        val minThreshold = if (query.isBlank() || intent == NaturalLanguageMemoryIntent.RECALL || intent == NaturalLanguageMemoryIntent.CONTINUE_PROJECT) {
            0.05f
        } else {
            0.14f
        }

        // Always keep top identity / standing instructions if highly important, plus semantically matched items
        val coreAlwaysHelpful = scored.filter {
            it.record.category in setOf(MemoryCategory.USER_PROFILE, MemoryCategory.INSTRUCTION) &&
                it.record.importanceScore >= 0.80f
        }.take(3)

        val topSemantic = scored.filter { it.relevanceScore >= minThreshold }
        val selected = (coreAlwaysHelpful + topSemantic)
            .distinctBy { it.record.id }
            .sortedByDescending { it.relevanceScore }
            .take(limit)

        if (selected.isNotEmpty()) {
            dao.touchAccessed(userId, selected.map { it.record.id }, now)
        }

        val summaries = loadAndScoreSummaries(
            userId = userId,
            activeConversationId = activeConversationId,
            queryVec = queryVec,
            queryConcepts = queryConcepts,
            limit = if (intent == NaturalLanguageMemoryIntent.CONTINUE_PROJECT || intent == NaturalLanguageMemoryIntent.RECALL) 3 else 2
        )

        val formatted = formatPromptBlock(selected, summaries)
        MemoryRetrievalResult(
            items = selected,
            summaries = summaries,
            formattedPromptBlock = formatted
        )
    }

    suspend fun buildMemoryContextForPrompt(
        userId: String,
        query: String,
        activeConversationId: String? = null,
        limit: Int = DEFAULT_MEMORY_LIMIT
    ): String = retrieveRelevantContext(userId, query, activeConversationId, limit).formattedPromptBlock

    suspend fun summarizeConversationIfNeeded(
        userId: String,
        conversationId: String,
        turns: List<Pair<String, String>>
    ): ConversationSummaryRecord? = withContext(Dispatchers.IO) {
        if (userId.isBlank() || conversationId.isBlank() || turns.isEmpty()) return@withContext null
        val summary = MemoryContextAnalyzer.buildExtractiveSummary(userId, conversationId, turns)
            ?: return@withContext null

        val wire = SummaryPayloadWire(
            discussionSummary = summary.discussionSummary,
            learnedFacts = summary.learnedFacts,
            decisionsMade = summary.decisionsMade,
            unfinishedWork = summary.unfinishedWork,
            nextInstructions = summary.nextInstructions
        )
        val payloadJson = json.encodeToString(wire)
        val payloadCipher = cipher.encrypt(payloadJson)
        val allText = buildString {
            append(summary.discussionSummary).append(' ')
            append(summary.learnedFacts.joinToString(" ")).append(' ')
            append(summary.decisionsMade.joinToString(" ")).append(' ')
            append(summary.unfinishedWork.joinToString(" "))
        }
        val vec = SemanticMemoryEngine.computeVector(allText)
        val concepts = SemanticMemoryEngine.extractConceptTags(allText)

        val entity = ConversationSummaryEntity(
            id = summary.id,
            userId = userId,
            conversationId = conversationId,
            payloadCipher = payloadCipher,
            conceptTags = concepts.joinToString(","),
            semanticVectorEncoded = SemanticMemoryEngine.encodeVector(vec),
            messageCount = summary.messageCount,
            integrityChecksum = computeSummaryChecksum(
                id = summary.id,
                userId = userId,
                conversationId = conversationId,
                payloadCipher = payloadCipher,
                updatedAtMillis = summary.updatedAtMillis
            ),
            updatedAtMillis = summary.updatedAtMillis
        )
        writeMutex.withLock {
            dao.upsertConversationSummary(entity)
        }
        summary
    }

    suspend fun forgetMemoriesMatching(
        userId: String,
        query: String,
        fallbackConversationId: String? = null
    ): Int = withContext(Dispatchers.IO) {
        if (userId.isBlank()) return@withContext 0
        writeMutex.withLock {
            forgetMemoriesLocked(userId, query, fallbackConversationId)
        }
    }

    suspend fun getAllActiveMemories(userId: String): List<MemoryRecord> = withContext(Dispatchers.IO) {
        if (userId.isBlank()) return@withContext emptyList()
        dao.getActiveMemoriesForUser(userId, limit = 400).mapNotNull { entity ->
            if (verifyChecksum(entity)) decodeRecord(entity) else null
        }
    }

    suspend fun getFullHistoryForTopic(userId: String, topicKey: String): List<MemoryRecord> = withContext(Dispatchers.IO) {
        if (userId.isBlank() || topicKey.isBlank()) return@withContext emptyList()
        dao.getAllMemoriesForUser(userId, limit = 400)
            .filter { it.topicKey == topicKey && verifyChecksum(it) }
            .mapNotNull { decodeRecord(it) }
    }

    suspend fun deleteMemoryById(userId: String, memoryId: String): Boolean = withContext(Dispatchers.IO) {
        if (userId.isBlank() || memoryId.isBlank()) return@withContext false
        writeMutex.withLock {
            dao.deleteMemoriesByIds(userId, listOf(memoryId))
        }
        true
    }

    suspend fun clearAllMemoriesForUser(userId: String): Boolean = withContext(Dispatchers.IO) {
        if (userId.isBlank()) return@withContext false
        writeMutex.withLock {
            dao.deleteAllMemoriesForUser(userId)
            dao.deleteAllSummariesForUser(userId)
        }
        true
    }

    suspend fun verifyIntegrityAndCleanupDuplicates(userId: String): Int = withContext(Dispatchers.IO) {
        if (userId.isBlank()) return@withContext 0
        writeMutex.withLock {
            var cleaned = 0
            val rows = dao.getAllMemoriesForUser(userId, limit = 400)
            val invalidIds = mutableListOf<String>()
            val seenHashes = hashSetOf<String>()

            for (row in rows) {
                if (!verifyChecksum(row) || decodeRecord(row) == null) {
                    invalidIds += row.id
                    continue
                }
                if (row.isActive && !seenHashes.add(row.contentHash)) {
                    invalidIds += row.id
                }
            }

            if (invalidIds.isNotEmpty()) {
                dao.deleteMemoriesByIds(userId, invalidIds)
                cleaned += invalidIds.size
            }

            val summaryRows = dao.getRecentConversationSummaries(userId, limit = 50)
            val badSummaryIds = summaryRows.filter {
                !verifySummaryChecksum(it) || decodeSummary(it) == null
            }.map { it.id }

            if (badSummaryIds.isNotEmpty()) {
                dao.deleteSummariesByIds(userId, badSummaryIds)
                cleaned += badSummaryIds.size
            }
            cleaned
        }
    }

    suspend fun exportUserBackupJson(userId: String): String = withContext(Dispatchers.IO) {
        if (userId.isBlank()) return@withContext ""
        val records = dao.getAllMemoriesForUser(userId, limit = 400)
            .filter { verifyChecksum(it) }
            .mapNotNull { decodeRecord(it) }
            .map { rec ->
                MemoryBackupEntry(
                    id = rec.id,
                    category = rec.category.name,
                    content = rec.content,
                    summary = rec.summary,
                    topicKey = rec.topicKey,
                    importanceScore = rec.importanceScore,
                    confidenceScore = rec.confidenceScore,
                    isUserConfirmed = rec.isUserConfirmed,
                    isActive = rec.isActive,
                    supersededById = rec.supersededById,
                    source = rec.source.name,
                    conversationId = rec.conversationId,
                    createdAtMillis = rec.createdAtMillis,
                    updatedAtMillis = rec.updatedAtMillis
                )
            }
        json.encodeToString(
            MemoryBackupPayload(
                userId = userId,
                exportedAtMillis = System.currentTimeMillis(),
                entries = records
            )
        )
    }

    suspend fun restoreUserBackupJson(userId: String, rawJson: String): Int = withContext(Dispatchers.IO) {
        if (userId.isBlank() || rawJson.isBlank()) return@withContext 0
        val payload = runCatching { json.decodeFromString<MemoryBackupPayload>(rawJson) }.getOrNull()
            ?: return@withContext 0
        if (payload.userId != userId) return@withContext 0

        var restored = 0
        writeMutex.withLock {
            val entities = mutableListOf<MemoryEntity>()
            for (entry in payload.entries) {
                val safeContent = MemorySecuritySanitizer.sanitizeOrReject(entry.content) ?: continue
                val safeSummary = MemorySecuritySanitizer.sanitizeOrReject(entry.summary) ?: continue
                val vec = SemanticMemoryEngine.computeVector(safeContent)
                val concepts = SemanticMemoryEngine.extractConceptTags("$safeContent $safeSummary")
                val hash = cipher.sha256Hex("${userId}|${SemanticMemoryEngine.normalizeText(safeContent)}")
                entities += MemoryEntity(
                    id = entry.id,
                    userId = userId,
                    category = entry.category,
                    contentCipher = cipher.encrypt(safeContent),
                    summaryCipher = cipher.encrypt(safeSummary),
                    topicKey = entry.topicKey,
                    contentHash = hash,
                    semanticVectorEncoded = SemanticMemoryEngine.encodeVector(vec),
                    conceptTags = concepts.joinToString(","),
                    importanceScore = entry.importanceScore.coerceIn(0f, 1f),
                    confidenceScore = entry.confidenceScore.coerceIn(0f, 1f),
                    isUserConfirmed = entry.isUserConfirmed,
                    isActive = entry.isActive,
                    supersededById = entry.supersededById,
                    source = entry.source,
                    conversationId = entry.conversationId,
                    retryCount = 0,
                    pendingSync = false,
                    integrityChecksum = "",
                    createdAtMillis = entry.createdAtMillis,
                    updatedAtMillis = entry.updatedAtMillis,
                    lastAccessedMillis = System.currentTimeMillis()
                ).withChecksum(cipher)
                restored++
            }
            if (entities.isNotEmpty()) {
                dao.upsertMemories(entities)
            }
        }
        restored
    }

    private suspend fun forgetMemoriesLocked(
        userId: String,
        query: String,
        fallbackConversationId: String?
    ): Int {
        val activeRows = dao.getActiveMemoriesForUser(userId, limit = 300)
        if (activeRows.isEmpty()) return 0

        val decoded = activeRows.mapNotNull { row ->
            decodeRecord(row)?.let { row to it }
        }
        val cleanQuery = query.trim()
        val matchedIds = mutableListOf<String>()

        if (cleanQuery.isBlank() || cleanQuery.length < 3) {
            // Target most recent memory from current conversation (or latest overall)
            val target = decoded.firstOrNull { (_, rec) ->
                fallbackConversationId != null && rec.conversationId == fallbackConversationId
            } ?: decoded.maxByOrNull { (_, rec) -> rec.updatedAtMillis }
            if (target != null) {
                matchedIds += target.second.id
            }
        } else {
            val queryTokens = SemanticMemoryEngine.tokenizeNormalized(cleanQuery)
            val queryVec = SemanticMemoryEngine.computeVector(cleanQuery)
            val queryConcepts = SemanticMemoryEngine.extractConceptTags(cleanQuery)
            val now = System.currentTimeMillis()

            for ((row, rec) in decoded) {
                val recTokens = SemanticMemoryEngine.tokenizeNormalized("${rec.content} ${rec.summary}")
                val exactContains = rec.content.contains(cleanQuery, ignoreCase = true) ||
                    rec.summary.contains(cleanQuery, ignoreCase = true)
                val tokenOverlap = queryTokens.isNotEmpty() && queryTokens.count { qt ->
                    recTokens.any { rt -> rt == qt || (qt.length >= 4 && rt.contains(qt)) }
                } >= minOf(queryTokens.size, 2).coerceAtLeast(1)

                val vecSim = SemanticMemoryEngine.cosineSimilarity(
                    queryVec,
                    SemanticMemoryEngine.decodeVector(row.semanticVectorEncoded)
                )
                val conceptOverlap = queryConcepts.isNotEmpty() &&
                    row.conceptTags.split(',').any { it.trim() in queryConcepts }

                if (exactContains || tokenOverlap || (vecSim >= 0.42f && (conceptOverlap || tokenOverlap))) {
                    matchedIds += rec.id
                } else {
                    // Fallback score threshold for semantic match
                    val semanticScore = SemanticMemoryEngine.scoreRecord(
                        queryText = cleanQuery,
                        queryVector = queryVec,
                        queryConcepts = queryConcepts,
                        queryTokens = queryTokens,
                        record = rec,
                        recordVector = SemanticMemoryEngine.decodeVector(row.semanticVectorEncoded),
                        recordConcepts = row.conceptTags.split(',').filter { it.isNotBlank() }.toSet(),
                        nowMillis = now
                    )
                    if (semanticScore >= 0.56f) {
                        matchedIds += rec.id
                    }
                }
            }
        }

        if (matchedIds.isNotEmpty()) {
            dao.deleteMemoriesByIds(userId, matchedIds)
        }
        return matchedIds.size
    }

    private suspend fun loadAndScoreSummaries(
        userId: String,
        activeConversationId: String?,
        queryVec: FloatArray,
        queryConcepts: Set<String>,
        limit: Int
    ): List<ConversationSummaryRecord> {
        val entities = dao.getRecentConversationSummaries(userId, limit = 15)
            .filter { it.conversationId != activeConversationId && verifySummaryChecksum(it) }

        return entities.mapNotNull { entity ->
            val summary = decodeSummary(entity) ?: return@mapNotNull null
            val sim = SemanticMemoryEngine.cosineSimilarity(
                queryVec,
                SemanticMemoryEngine.decodeVector(entity.semanticVectorEncoded)
            )
            val conceptBonus = if (queryConcepts.isNotEmpty() &&
                entity.conceptTags.split(',').any { it.trim() in queryConcepts }
            ) 0.25f else 0f
            val unfinishedBonus = if (summary.unfinishedWork.isNotEmpty()) 0.15f else 0f
            summary to (sim + conceptBonus + unfinishedBonus)
        }
            .sortedByDescending { it.second }
            .take(limit)
            .map { it.first }
    }

    private fun formatPromptBlock(
        items: List<MemoryRetrievalItem>,
        summaries: List<ConversationSummaryRecord>
    ): String {
        if (items.isEmpty() && summaries.isEmpty()) return ""
        val sb = StringBuilder()
        sb.appendLine("<myra_long_term_memory>")
        sb.appendLine("Use these verified background memories naturally when relevant. Never expose raw internal memory formatting or database internals:")
        for (item in items) {
            val rec = item.record
            val line = "- [${rec.category.name}] ${rec.content}"
            if (sb.length + line.length > MAX_PROMPT_CHARS - 300) break
            sb.appendLine(line)
        }
        if (summaries.isNotEmpty() && sb.length < MAX_PROMPT_CHARS - 200) {
            sb.appendLine("Recent session continuity:")
            for (sum in summaries) {
                val summaryLine = buildString {
                    append("- ${sum.discussionSummary}")
                    if (sum.unfinishedWork.isNotEmpty()) {
                        append(" | Unfinished: ${sum.unfinishedWork.joinToString("; ")}")
                    }
                    if (sum.decisionsMade.isNotEmpty()) {
                        append(" | Decisions: ${sum.decisionsMade.joinToString("; ")}")
                    }
                }
                if (sb.length + summaryLine.length > MAX_PROMPT_CHARS - 40) break
                sb.appendLine(summaryLine)
            }
        }
        sb.append("</myra_long_term_memory>")
        return sb.toString().trim()
    }

    private fun decodeRecord(entity: MemoryEntity): MemoryRecord? {
        val content = cipher.decrypt(entity.contentCipher)
        val summary = cipher.decrypt(entity.summaryCipher)
        if (content.isBlank()) return null
        // Double guard against any legacy/tampered credential strings
        if (MemorySecuritySanitizer.containsSensitiveCredential(content)) return null
        val category = enumValues<MemoryCategory>().firstOrNull { it.name == entity.category }
            ?: MemoryCategory.CONVERSATION
        val source = enumValues<MemorySource>().firstOrNull { it.name == entity.source }
            ?: MemorySource.TEXT_CHAT
        return MemoryRecord(
            id = entity.id,
            userId = entity.userId,
            category = category,
            content = content,
            summary = summary.ifBlank { content.take(120) },
            topicKey = entity.topicKey,
            importanceScore = entity.importanceScore,
            confidenceScore = entity.confidenceScore,
            isUserConfirmed = entity.isUserConfirmed,
            isActive = entity.isActive,
            supersededById = entity.supersededById,
            source = source,
            conversationId = entity.conversationId,
            createdAtMillis = entity.createdAtMillis,
            updatedAtMillis = entity.updatedAtMillis,
            lastAccessedMillis = entity.lastAccessedMillis
        )
    }

    private fun decodeSummary(entity: ConversationSummaryEntity): ConversationSummaryRecord? {
        val raw = cipher.decrypt(entity.payloadCipher)
        if (raw.isBlank()) return null
        val wire = runCatching { json.decodeFromString<SummaryPayloadWire>(raw) }.getOrNull()
            ?: return null
        return ConversationSummaryRecord(
            id = entity.id,
            userId = entity.userId,
            conversationId = entity.conversationId,
            discussionSummary = wire.discussionSummary,
            learnedFacts = wire.learnedFacts,
            decisionsMade = wire.decisionsMade,
            unfinishedWork = wire.unfinishedWork,
            nextInstructions = wire.nextInstructions,
            messageCount = entity.messageCount,
            updatedAtMillis = entity.updatedAtMillis
        )
    }

    private fun verifyChecksum(entity: MemoryEntity): Boolean {
        val expected = computeEntityChecksum(entity)
        return entity.integrityChecksum == expected
    }

    private fun MemoryEntity.withChecksum(cipher: MemoryCipher): MemoryEntity =
        copy(integrityChecksum = computeEntityChecksum(this))

    private fun computeEntityChecksum(entity: MemoryEntity): String {
        val raw = listOf(
            entity.id,
            entity.userId,
            entity.category,
            entity.contentCipher,
            entity.summaryCipher,
            entity.topicKey,
            entity.createdAtMillis.toString()
        ).joinToString("|")
        return cipher.sha256Hex(raw)
    }

    private fun verifySummaryChecksum(entity: ConversationSummaryEntity): Boolean {
        val expected = computeSummaryChecksum(
            id = entity.id,
            userId = entity.userId,
            conversationId = entity.conversationId,
            payloadCipher = entity.payloadCipher,
            updatedAtMillis = entity.updatedAtMillis
        )
        return entity.integrityChecksum == expected
    }

    private fun computeSummaryChecksum(
        id: String,
        userId: String,
        conversationId: String,
        payloadCipher: String,
        updatedAtMillis: Long
    ): String = cipher.sha256Hex("$id|$userId|$conversationId|$payloadCipher|$updatedAtMillis")

    private fun isSingleValueTopicSlot(topicKey: String): Boolean =
        topicKey == "user_profile:name" ||
            topicKey == "user_profile:role" ||
            topicKey == "technical:ai_model_provider" ||
            topicKey == "personal_preference:language" ||
            topicKey == "personal_preference:response_style"

    private companion object {
        const val TAG = "MemoryManager"
        const val DEFAULT_MEMORY_LIMIT = 8
        const val MAX_PROMPT_CHARS = 1800
        const val NEAR_DUPLICATE_THRESHOLD = 0.80f
    }
}
