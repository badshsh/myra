package com.example.reminders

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
import com.example.widget.MyraAgentWidgetProvider
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

private val Context.remindersDataStore: DataStore<Preferences> by preferencesDataStore(name = "myra_reminders")

@Singleton
class ReminderRepository @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val keyReminders = stringPreferencesKey("reminders_json")

    val remindersFlow: Flow<List<ReminderItem>> = context.remindersDataStore.data.map { prefs ->
        decode(prefs[keyReminders])
    }

    suspend fun getAll(): List<ReminderItem> =
        decode(context.remindersDataStore.data.first()[keyReminders])

    suspend fun getActive(): List<ReminderItem> =
        getAll().filter { it.active }.sortedBy { it.triggerAtMillis }

    suspend fun upsert(item: ReminderItem) {
        context.remindersDataStore.edit { prefs ->
            val current = decode(prefs[keyReminders]).toMutableList()
            val idx = current.indexOfFirst { it.id == item.id }
            if (idx >= 0) current[idx] = item else current.add(item)
            prefs[keyReminders] = encode(current)
        }
        MyraAgentWidgetProvider.requestRefresh(context)
    }

    suspend fun deleteById(id: String): ReminderItem? {
        var removed: ReminderItem? = null
        context.remindersDataStore.edit { prefs ->
            val current = decode(prefs[keyReminders]).toMutableList()
            val idx = current.indexOfFirst { it.id == id }
            if (idx >= 0) {
                removed = current.removeAt(idx)
            }
            prefs[keyReminders] = encode(current)
        }
        if (removed != null) {
            MyraAgentWidgetProvider.requestRefresh(context)
        }
        return removed
    }

    suspend fun deleteByTitleQuery(query: String): ReminderItem? {
        val clean = query.trim().lowercase()
        var removed: ReminderItem? = null
        context.remindersDataStore.edit { prefs ->
            val current = decode(prefs[keyReminders]).toMutableList()
            val match = current.firstOrNull { it.active && it.title.lowercase().contains(clean) }
                ?: current.firstOrNull { it.title.lowercase().contains(clean) }
            if (match != null) {
                current.remove(match)
                removed = match
            }
            prefs[keyReminders] = encode(current)
        }
        if (removed != null) {
            MyraAgentWidgetProvider.requestRefresh(context)
        }
        return removed
    }

    private fun decode(raw: String?): List<ReminderItem> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            json.decodeFromString(ListSerializer(ReminderItem.serializer()), raw)
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun encode(items: List<ReminderItem>): String =
        json.encodeToString(ListSerializer(ReminderItem.serializer()), items)
}
