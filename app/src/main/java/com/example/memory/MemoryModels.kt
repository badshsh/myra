package com.example.memory

import kotlinx.serialization.Serializable

/**
 * Internal logical categories for MYRA's automatic background memory.
 * Never exposed as a user-facing settings screen or manual UI list.
 */
enum class MemoryCategory(val weight: Float) {
    USER_PROFILE(1.00f),
    PERSONAL_PREFERENCE(0.90f),
    CONVERSATION(0.65f),
    PROJECT(0.95f),
    TECHNICAL(0.92f),
    INSTRUCTION(0.98f),
    DECISION(0.88f),
    TASK_WORKFLOW(0.86f),
    IMPORTANT_EVENT(0.84f)
}

enum class MemorySource {
    TEXT_CHAT,
    VOICE_CHAT,
    CONVERSATION_SUMMARY,
    EXPLICIT_COMMAND
}

enum class NaturalLanguageMemoryIntent {
    NONE,
    REMEMBER,
    FORGET,
    RECALL,
    UPDATE,
    CONTINUE_PROJECT
}

data class MemoryRecord(
    val id: String,
    val userId: String,
    val category: MemoryCategory,
    val content: String,
    val summary: String,
    val topicKey: String,
    val importanceScore: Float,
    val confidenceScore: Float,
    val isUserConfirmed: Boolean,
    val isActive: Boolean,
    val supersededById: String? = null,
    val source: MemorySource,
    val conversationId: String,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
    val lastAccessedMillis: Long
)

data class ConversationSummaryRecord(
    val id: String,
    val userId: String,
    val conversationId: String,
    val discussionSummary: String,
    val learnedFacts: List<String>,
    val decisionsMade: List<String>,
    val unfinishedWork: List<String>,
    val nextInstructions: List<String>,
    val messageCount: Int,
    val updatedAtMillis: Long
)

data class MemoryCandidate(
    val category: MemoryCategory,
    val content: String,
    val summary: String,
    val topicKey: String,
    val baseImportance: Float,
    val confidence: Float,
    val isUserConfirmed: Boolean,
    val isExplicitUpdate: Boolean = false
)

data class MemoryAnalysisResult(
    val intent: NaturalLanguageMemoryIntent,
    val forgetQuery: String? = null,
    val recallQuery: String? = null,
    val candidates: List<MemoryCandidate> = emptyList(),
    val shouldSkipBlindSave: Boolean = false
)

data class MemoryRetrievalItem(
    val record: MemoryRecord,
    val relevanceScore: Float
)

data class MemoryRetrievalResult(
    val items: List<MemoryRetrievalItem>,
    val summaries: List<ConversationSummaryRecord>,
    val formattedPromptBlock: String
)

data class MemoryProcessingReport(
    val intentHandled: NaturalLanguageMemoryIntent,
    val savedCount: Int,
    val updatedCount: Int,
    val forgottenCount: Int,
    val deduplicatedCount: Int,
    val blockedSecretCount: Int
)

@Serializable
data class MemoryBackupEntry(
    val id: String,
    val category: String,
    val content: String,
    val summary: String,
    val topicKey: String,
    val importanceScore: Float,
    val confidenceScore: Float,
    val isUserConfirmed: Boolean,
    val isActive: Boolean,
    val supersededById: String? = null,
    val source: String,
    val conversationId: String,
    val createdAtMillis: Long,
    val updatedAtMillis: Long
)

@Serializable
data class MemoryBackupPayload(
    val schemaVersion: Int = 1,
    val userId: String,
    val exportedAtMillis: Long,
    val entries: List<MemoryBackupEntry>
)
