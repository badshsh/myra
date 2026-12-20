package com.example.alarms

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

private val Context.alarmTimerDataStore: DataStore<Preferences> by preferencesDataStore(name = "myra_alarms_timers")

@Singleton
class AlarmTimerRepository @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val keyItems = stringPreferencesKey("alarms_timers_json")

    val itemsFlow: Flow<List<AlarmTimerItem>> = context.alarmTimerDataStore.data.map { prefs ->
        decode(prefs[keyItems])
    }

    suspend fun getAll(): List<AlarmTimerItem> =
        decode(context.alarmTimerDataStore.data.first()[keyItems])

    suspend fun getActive(): List<AlarmTimerItem> =
        getAll().filter { it.active }.sortedBy { it.triggerAtMillis }

    suspend fun upsert(item: AlarmTimerItem) {
        context.alarmTimerDataStore.edit { prefs ->
            val list = decode(prefs[keyItems]).toMutableList()
            val idx = list.indexOfFirst { it.id == item.id }
            if (idx >= 0) list[idx] = item else list.add(item)
            prefs[keyItems] = encode(list)
        }
        MyraAgentWidgetProvider.requestRefresh(context)
    }

    suspend fun deleteById(id: String): AlarmTimerItem? {
        var removed: AlarmTimerItem? = null
        context.alarmTimerDataStore.edit { prefs ->
            val list = decode(prefs[keyItems]).toMutableList()
            val idx = list.indexOfFirst { it.id == id }
            if (idx >= 0) removed = list.removeAt(idx)
            prefs[keyItems] = encode(list)
        }
        if (removed != null) {
            MyraAgentWidgetProvider.requestRefresh(context)
        }
        return removed
    }

    private fun decode(raw: String?): List<AlarmTimerItem> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            json.decodeFromString(ListSerializer(AlarmTimerItem.serializer()), raw)
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun encode(items: List<AlarmTimerItem>): String =
        json.encodeToString(ListSerializer(AlarmTimerItem.serializer()), items)
}
