/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.conversation

import com.example.data.repository.FirestoreRepository
import com.example.data.repository.GuestLocalChatRepository
import com.example.data.repository.LocalPhoneMediaStore
import com.example.domain.model.AppSettings
import com.example.domain.model.ChatMessage
import com.example.domain.model.MessageRole
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Unifies Text Chat, Live Voice Mode, AI Image Studio, and Coding Agent turns into one shared
 * active conversation thread so users can move seamlessly between voice and text without losing context.
 */
class UnifiedConversationCoordinator(
    private val firestoreRepository: FirestoreRepository,
    private val guestLocalChatRepository: GuestLocalChatRepository,
    private val localPhoneMediaStore: LocalPhoneMediaStore? = null
) {
    private val writeMutex = Mutex()
    private val _boundUserId = MutableStateFlow<String?>(null)
    private val _activeConversationId = MutableStateFlow<String?>(null)
    val activeConversationId: StateFlow<String?> = _activeConversationId.asStateFlow()

    private val _activeConversationTitle = MutableStateFlow("New Chat")
    val activeConversationTitle: StateFlow<String> = _activeConversationTitle.asStateFlow()

    @Volatile
    private var lastSyncedVoiceTurnSignature: String = ""

    fun bindUser(userId: String) {
        if (_boundUserId.value != userId) {
            _boundUserId.value = userId
            _activeConversationId.value = null
            _activeConversationTitle.value = "New Chat"
            lastSyncedVoiceTurnSignature = ""
        }
    }

    fun setActiveConversation(conversationId: String?, title: String = "New Chat") {
        _activeConversationId.value = conversationId
        _activeConversationTitle.value = title.trim().ifBlank { "New Chat" }
        lastSyncedVoiceTurnSignature = ""
    }

    fun clearActiveConversation() {
        _activeConversationId.value = null
        _activeConversationTitle.value = "New Chat"
        lastSyncedVoiceTurnSignature = ""
    }

    suspend fun ensureActiveConversation(
        uid: String,
        defaultTitle: String,
        modelName: String
    ): Result<String> = writeMutex.withLock {
        ensureActiveConversationLocked(uid, defaultTitle, modelName)
    }

    private suspend fun ensureActiveConversationLocked(
        uid: String,
        defaultTitle: String,
        modelName: String
    ): Result<String> {
        val existing = _activeConversationId.value
        if (!existing.isNullOrBlank()) {
            return Result.success(existing)
        }
        val cleanTitle = defaultTitle.trim().ifBlank { "New Conversation" }.take(48)
        val isGuest = uid == AppSettings.GUEST_UID
        return if (isGuest) {
            val createdId = guestLocalChatRepository.createConversation(
                title = cleanTitle,
                modelName = modelName
            )
            _activeConversationId.value = createdId
            _activeConversationTitle.value = cleanTitle
            Result.success(createdId)
        } else {
            firestoreRepository.createConversation(
                userId = uid,
                title = cleanTitle,
                modelName = modelName
            ).onSuccess { createdId ->
                _activeConversationId.value = createdId
                _activeConversationTitle.value = cleanTitle
            }
        }
    }

    suspend fun appendMessage(
        uid: String,
        role: MessageRole,
        content: String,
        modelName: String,
        hasImage: Boolean = false,
        imageUri: String = "",
        sourceMode: String = "text",
        defaultTitle: String? = null
    ): Result<String> = writeMutex.withLock {
        if (uid.isBlank()) {
            return@withLock Result.failure(IllegalStateException("No active user bound"))
        }
        val titleHint = defaultTitle?.takeIf { it.isNotBlank() }
            ?: content.trim().ifBlank { if (hasImage || imageUri.isNotBlank()) "Image Conversation" else "MYRA Chat" }
        val convResult = ensureActiveConversationLocked(uid, titleHint, modelName)
        val convId = convResult.getOrElse { return@withLock Result.failure(it) }

        val isGuest = uid == AppSettings.GUEST_UID
        val isPhoneOnlyMedia = hasImage ||
            imageUri.isNotBlank() ||
            sourceMode == "image_gen" ||
            sourceMode == "video_gen"

        if (isGuest) {
            val msgId = guestLocalChatRepository.addMessage(
                conversationId = convId,
                role = role,
                content = content,
                modelName = modelName,
                hasImage = hasImage || (imageUri.isNotBlank() && sourceMode != "video_gen"),
                imageUri = imageUri,
                sourceMode = sourceMode
            )
            if (msgId.isBlank()) {
                Result.failure(IllegalStateException("Failed to append local message"))
            } else {
                Result.success(convId)
            }
        } else if (isPhoneOnlyMedia) {
            val localId = localPhoneMediaStore?.addMessage(
                userId = uid,
                conversationId = convId,
                role = role,
                content = content,
                modelName = modelName,
                hasImage = hasImage && sourceMode != "video_gen",
                imageUri = imageUri,
                sourceMode = sourceMode
            )
            if (localId.isNullOrBlank()) {
                Result.success(convId)
            } else {
                Result.success(convId)
            }
        } else {
            firestoreRepository.addMessage(
                userId = uid,
                conversationId = convId,
                role = role,
                content = content,
                modelName = modelName,
                hasImage = false,
                imageUri = "",
                sourceMode = sourceMode
            ).map { convId }
        }
    }

    suspend fun appendVoiceTurn(
        uid: String,
        userText: String,
        assistantText: String,
        voiceModelName: String
    ): Result<String> = writeMutex.withLock {
        if (uid.isBlank()) {
            return@withLock Result.failure(IllegalStateException("No active user bound"))
        }
        val cleanUser = userText.trim()
        val cleanAssistant = assistantText.trim()
        if (cleanUser.isBlank() && cleanAssistant.isBlank()) {
            return@withLock Result.failure(IllegalArgumentException("Empty voice turn"))
        }

        val signature = "${_activeConversationId.value.orEmpty()}|$cleanUser|$cleanAssistant"
        if (signature == lastSyncedVoiceTurnSignature) {
            return@withLock Result.success(_activeConversationId.value.orEmpty())
        }

        val titleHint = cleanUser.ifBlank { cleanAssistant }.take(44)
        val convId = ensureActiveConversationLocked(
            uid = uid,
            defaultTitle = if (titleHint.isNotBlank()) titleHint else "Voice Session",
            modelName = voiceModelName
        ).getOrElse { return@withLock Result.failure(it) }

        val isGuest = uid == AppSettings.GUEST_UID
        if (cleanUser.isNotBlank()) {
            if (isGuest) {
                guestLocalChatRepository.addMessage(
                    conversationId = convId,
                    role = MessageRole.USER,
                    content = cleanUser,
                    modelName = voiceModelName,
                    sourceMode = "voice"
                )
            } else {
                firestoreRepository.addMessage(
                    userId = uid,
                    conversationId = convId,
                    role = MessageRole.USER,
                    content = cleanUser,
                    modelName = voiceModelName,
                    sourceMode = "voice"
                )
            }
        }
        if (cleanAssistant.isNotBlank()) {
            if (isGuest) {
                guestLocalChatRepository.addMessage(
                    conversationId = convId,
                    role = MessageRole.MODEL,
                    content = cleanAssistant,
                    modelName = voiceModelName,
                    sourceMode = "voice"
                )
            } else {
                firestoreRepository.addMessage(
                    userId = uid,
                    conversationId = convId,
                    role = MessageRole.MODEL,
                    content = cleanAssistant,
                    modelName = voiceModelName,
                    sourceMode = "voice"
                )
            }
        }
        lastSyncedVoiceTurnSignature = signature
        Result.success(convId)
    }

    suspend fun buildRecentVoiceSeedContext(uid: String, maxMessages: Int = 8): String {
        val convId = _activeConversationId.value ?: return ""
        if (uid.isBlank() || convId.isBlank()) return ""
        val messages: List<ChatMessage> = if (uid == AppSettings.GUEST_UID) {
            runCatching { guestLocalChatRepository.observeMessages(convId).first() }
                .getOrDefault(emptyList())
                .takeLast(maxMessages)
        } else {
            firestoreRepository.getRecentMessages(uid, convId, maxMessages.toLong())
        }
        if (messages.isEmpty()) return ""
        val lines = messages.mapNotNull { msg ->
            val clean = msg.content.trim().take(280)
            if (clean.isBlank()) null
            else {
                val speaker = if (msg.resolvedRole() == MessageRole.USER) "User" else "MYRA"
                val imgTag = if (msg.imageUri.isNotBlank() || msg.hasImage) " [with image]" else ""
                "$speaker$imgTag: $clean"
            }
        }
        if (lines.isEmpty()) return ""
        return buildString {
            appendLine("[Active Conversation Thread — '${_activeConversationTitle.value}']:")
            lines.forEach { appendLine(it) }
            append("Continue naturally from this shared conversation without repeating what you already said.")
        }
    }
}
