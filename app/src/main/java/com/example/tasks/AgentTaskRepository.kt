package com.example.tasks

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import com.example.widget.MyraAgentWidgetProvider
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

private val Context.agentTasksDataStore: DataStore<Preferences> by preferencesDataStore(name = "myra_agent_tasks")

@Singleton
class AgentTaskRepository @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val keyItems = stringPreferencesKey("agent_items_json")

    val itemsFlow: Flow<List<AgentPersonalItem>> = context.agentTasksDataStore.data.map { prefs ->
        decode(prefs[keyItems]).sortedByDescending { it.updatedAtMillis }
    }

    suspend fun getAll(): List<AgentPersonalItem> =
        decode(context.agentTasksDataStore.data.first()[keyItems]).sortedByDescending { it.updatedAtMillis }

    suspend fun getPendingTasks(): List<AgentPersonalItem> =
        getAll().filter { it.type == AgentItemType.TASK && !it.completed }

    suspend fun getNotes(): List<AgentPersonalItem> =
        getAll().filter { it.type == AgentItemType.NOTE }

    suspend fun addItem(
        type: AgentItemType,
        title: String,
        details: String = ""
    ): AgentPersonalItem {
        val cleanTitle = title.trim().ifBlank {
            if (type == AgentItemType.TASK) "Untitled Task" else "Quick Note"
        }
        val now = System.currentTimeMillis()
        val item = AgentPersonalItem(
            id = UUID.randomUUID().toString(),
            type = type,
            title = cleanTitle.take(160),
            details = details.trim().take(1000),
            completed = false,
            createdAtMillis = now,
            updatedAtMillis = now
        )
        context.agentTasksDataStore.edit { prefs ->
            val current = decode(prefs[keyItems]).toMutableList()
            current.add(0, item)
            prefs[keyItems] = encode(current)
        }
        MyraAgentWidgetProvider.requestRefresh(context)
        return item
    }

    suspend fun completeTask(queryOrLatest: String): AgentPersonalItem? {
        val q = queryOrLatest.trim().lowercase()
        var updatedItem: AgentPersonalItem? = null
        context.agentTasksDataStore.edit { prefs ->
            val current = decode(prefs[keyItems]).toMutableList()
            val idx = if (q.isBlank() || q == "latest" || q == "last") {
                current.indexOfFirst { it.type == AgentItemType.TASK && !it.completed }
            } else {
                current.indexOfFirst {
                    it.type == AgentItemType.TASK &&
                        !it.completed &&
                        (it.id.equals(q, true) || it.title.lowercase().contains(q))
                }
            }
            if (idx >= 0) {
                val marked = current[idx].copy(
                    completed = true,
                    updatedAtMillis = System.currentTimeMillis()
                )
                current[idx] = marked
                updatedItem = marked
            }
            prefs[keyItems] = encode(current)
        }
        if (updatedItem != null) {
            MyraAgentWidgetProvider.requestRefresh(context)
        }
        return updatedItem
    }

    suspend fun deleteItem(queryOrLatest: String, typeFilter: AgentItemType? = null): AgentPersonalItem? {
        val q = queryOrLatest.trim().lowercase()
        var removed: AgentPersonalItem? = null
        context.agentTasksDataStore.edit { prefs ->
            val current = decode(prefs[keyItems]).toMutableList()
            val idx = if (q.isBlank() || q == "latest" || q == "last") {
                current.indexOfFirst { typeFilter == null || it.type == typeFilter }
            } else {
                current.indexOfFirst {
                    (typeFilter == null || it.type == typeFilter) &&
                        (it.id.equals(q, true) || it.title.lowercase().contains(q) || it.details.lowercase().contains(q))
                }
            }
            if (idx >= 0) {
                removed = current.removeAt(idx)
            }
            prefs[keyItems] = encode(current)
        }
        if (removed != null) {
            MyraAgentWidgetProvider.requestRefresh(context)
        }
        return removed
    }

    private fun decode(raw: String?): List<AgentPersonalItem> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            json.decodeFromString(ListSerializer(AgentPersonalItem.serializer()), raw)
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun encode(items: List<AgentPersonalItem>): String =
        json.encodeToString(ListSerializer(AgentPersonalItem.serializer()), items)
}
