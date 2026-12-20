package com.example.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.model.ChatMessage
import com.example.domain.model.Conversation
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

private val Context.guestChatDataStore: DataStore<Preferences> by preferencesDataStore(name = "myra_guest_chats")

@Serializable
private data class GuestConversationDto(
    val id: String,
    val title: String,
    val modelName: String,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
    val messages: List<GuestMessageDto> = emptyList()
)

@Serializable
private data class GuestMessageDto(
    val id: String,
    val conversationId: String,
    val role: String,
    val content: String,
    val modelName: String,
    val hasImage: Boolean = false,
    val imageUri: String = "",
    val sourceMode: String = "text",
    val timestampMillis: Long
)

@Singleton
class GuestLocalChatRepository @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val keyChats = stringPreferencesKey("guest_conversations_json")

    fun observeConversations(): Flow<List<Conversation>> =
        context.guestChatDataStore.data.map { prefs ->
            decode(prefs[keyChats])
                .sortedByDescending { it.updatedAtMillis }
                .map { dto ->
                    Conversation(
                        id = dto.id,
                        userId = com.example.domain.model.AppSettings.GUEST_UID,
                        title = dto.title,
                        modelName = dto.modelName,
                        createdAt = Timestamp(Date(dto.createdAtMillis)),
                        updatedAt = Timestamp(Date(dto.updatedAtMillis))
                    )
                }
        }

    fun observeMessages(conversationId: String): Flow<List<ChatMessage>> =
        context.guestChatDataStore.data.map { prefs ->
            val conv = decode(prefs[keyChats]).firstOrNull { it.id == conversationId }
            conv?.messages.orEmpty()
                .sortedBy { it.timestampMillis }
                .map { m ->
                    ChatMessage(
                        id = m.id,
                        userId = com.example.domain.model.AppSettings.GUEST_UID,
                        conversationId = m.conversationId,
                        role = m.role,
                        content = m.content,
                        modelName = m.modelName,
                        hasImage = m.hasImage || m.imageUri.isNotBlank(),
                        imageUri = m.imageUri,
                        sourceMode = m.sourceMode,
                        timestamp = Timestamp(Date(m.timestampMillis))
                    )
                }
        }

    suspend fun createConversation(title: String, modelName: String): String {
        val now = System.currentTimeMillis()
        val id = "guest_conv_${UUID.randomUUID().toString().take(10)}"
        val cleanTitle = title.trim().ifEmpty { "New Chat" }.take(80)
        context.guestChatDataStore.edit { prefs ->
            val list = decode(prefs[keyChats]).toMutableList()
            list.add(
                0,
                GuestConversationDto(
                    id = id,
                    title = cleanTitle,
                    modelName = modelName,
                    createdAtMillis = now,
                    updatedAtMillis = now
                )
            )
            prefs[keyChats] = encode(list.take(50))
        }
        return id
    }

    suspend fun addMessage(
        conversationId: String,
        role: MessageRole,
        content: String,
        modelName: String,
        hasImage: Boolean = false,
        imageUri: String = "",
        sourceMode: String = "text"
    ): String {
        val now = System.currentTimeMillis()
        val msgId = "guest_msg_${UUID.randomUUID().toString().take(10)}"
        context.guestChatDataStore.edit { prefs ->
            val list = decode(prefs[keyChats]).toMutableList()
            val idx = list.indexOfFirst { it.id == conversationId }
            if (idx >= 0) {
                val conv = list[idx]
                val nextMessages = conv.messages + GuestMessageDto(
                    id = msgId,
                    conversationId = conversationId,
                    role = role.wireValue,
                    content = content,
                    modelName = modelName,
                    hasImage = hasImage || imageUri.isNotBlank(),
                    imageUri = imageUri.take(1024),
                    sourceMode = sourceMode.take(24),
                    timestampMillis = now
                )
                list[idx] = conv.copy(updatedAtMillis = now, messages = nextMessages)
                prefs[keyChats] = encode(list)
            }
        }
        return msgId
    }

    suspend fun renameConversation(conversationId: String, newTitle: String) {
        val clean = newTitle.trim().ifEmpty { "Untitled Chat" }.take(80)
        context.guestChatDataStore.edit { prefs ->
            val list = decode(prefs[keyChats]).toMutableList()
            val idx = list.indexOfFirst { it.id == conversationId }
            if (idx >= 0) {
                list[idx] = list[idx].copy(title = clean, updatedAtMillis = System.currentTimeMillis())
                prefs[keyChats] = encode(list)
            }
        }
    }

    suspend fun deleteConversation(conversationId: String) {
        context.guestChatDataStore.edit { prefs ->
            val list = decode(prefs[keyChats]).filterNot { it.id == conversationId }
            prefs[keyChats] = encode(list)
        }
    }

    suspend fun deleteMessage(conversationId: String, messageId: String) {
        context.guestChatDataStore.edit { prefs ->
            val list = decode(prefs[keyChats]).toMutableList()
            val idx = list.indexOfFirst { it.id == conversationId }
            if (idx >= 0) {
                val conv = list[idx]
                list[idx] = conv.copy(messages = conv.messages.filterNot { it.id == messageId })
                prefs[keyChats] = encode(list)
            }
        }
    }

    suspend fun clearAll() {
        context.guestChatDataStore.edit { it.remove(keyChats) }
    }

    private fun decode(raw: String?): List<GuestConversationDto> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            json.decodeFromString(raw)
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun encode(list: List<GuestConversationDto>): String = json.encodeToString(list)
}
