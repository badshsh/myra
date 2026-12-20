/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.model.ChatMessage
import com.example.domain.model.MessageRole
import com.google.firebase.Timestamp
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.Date
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

private val Context.phoneMediaDataStore: DataStore<Preferences> by preferencesDataStore(name = "myra_phone_media_messages")

@Serializable
private data class PhoneMediaMessageDto(
    val id: String,
    val userId: String,
    val conversationId: String,
    val role: String,
    val content: String,
    val modelName: String,
    val hasImage: Boolean = false,
    val imageUri: String = "",
    val sourceMode: String = "image_gen",
    val timestampMillis: Long
)

/**
 * Device-local DataStore repository for signed-in users' photos, edited photos, and AI videos.
 * Ensures user photos and generated/edited videos remain strictly on the phone and are NEVER synced to Firestore.
 */
@Singleton
class LocalPhoneMediaStore @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val keyMessages = stringPreferencesKey("phone_only_media_messages_json")

    fun observeMessages(userId: String, conversationId: String): Flow<List<ChatMessage>> =
        context.phoneMediaDataStore.data.map { prefs ->
            if (userId.isBlank() || conversationId.isBlank()) {
                emptyList()
            } else {
                decode(prefs[keyMessages])
                    .asSequence()
                    .filter { it.userId == userId && it.conversationId == conversationId }
                    .sortedBy { it.timestampMillis }
                    .map { m ->
                        ChatMessage(
                            id = m.id,
                            userId = m.userId,
                            conversationId = m.conversationId,
                            role = m.role,
                            content = m.content,
                            modelName = m.modelName,
                            hasImage = m.hasImage,
                            imageUri = m.imageUri,
                            sourceMode = m.sourceMode,
                            timestamp = Timestamp(Date(m.timestampMillis))
                        )
                    }
                    .toList()
            }
        }

    suspend fun addMessage(
        userId: String,
        conversationId: String,
        role: MessageRole,
        content: String,
        modelName: String,
        hasImage: Boolean,
        imageUri: String,
        sourceMode: String
    ): String {
        if (userId.isBlank() || conversationId.isBlank()) return ""
        val now = System.currentTimeMillis()
        val msgId = "$PHONE_MEDIA_ID_PREFIX${UUID.randomUUID().toString().take(12)}"
        val cleanSourceMode = sourceMode.trim().ifBlank { "text" }.take(24)
        val cleanUri = imageUri.trim().take(1024)
        context.phoneMediaDataStore.edit { prefs ->
            val list = decode(prefs[keyMessages]).toMutableList()
            list += PhoneMediaMessageDto(
                id = msgId,
                userId = userId,
                conversationId = conversationId,
                role = role.wireValue,
                content = content.take(32000),
                modelName = modelName.take(100),
                hasImage = hasImage,
                imageUri = cleanUri,
                sourceMode = cleanSourceMode,
                timestampMillis = now
            )
            val bounded = if (list.size > MAX_STORED_ITEMS) list.takeLast(MAX_STORED_ITEMS) else list
            prefs[keyMessages] = json.encodeToString(bounded)
        }
        return msgId
    }

    suspend fun deleteMessage(userId: String, conversationId: String, messageId: String) {
        if (userId.isBlank() || conversationId.isBlank() || messageId.isBlank()) return
        context.phoneMediaDataStore.edit { prefs ->
            val filtered = decode(prefs[keyMessages]).filterNot {
                it.userId == userId && it.conversationId == conversationId && it.id == messageId
            }
            prefs[keyMessages] = json.encodeToString(filtered)
        }
    }

    suspend fun deleteConversation(userId: String, conversationId: String) {
        if (userId.isBlank() || conversationId.isBlank()) return
        context.phoneMediaDataStore.edit { prefs ->
            val filtered = decode(prefs[keyMessages]).filterNot {
                it.userId == userId && it.conversationId == conversationId
            }
            prefs[keyMessages] = json.encodeToString(filtered)
        }
    }

    suspend fun clearAll() {
        context.phoneMediaDataStore.edit { it.remove(keyMessages) }
    }

    private fun decode(raw: String?): List<PhoneMediaMessageDto> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            json.decodeFromString<List<PhoneMediaMessageDto>>(raw)
        }.getOrDefault(emptyList())
    }

    companion object {
        const val PHONE_MEDIA_ID_PREFIX = "phone_media_"
        private const val MAX_STORED_ITEMS = 250
    }
}
