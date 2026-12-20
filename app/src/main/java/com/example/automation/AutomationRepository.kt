package com.example.automation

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
import javax.inject.Inject
import javax.inject.Singleton

private val Context.automationDataStore: DataStore<Preferences> by preferencesDataStore(name = "myra_automations")

@Singleton
class AutomationRepository @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val keyRules = stringPreferencesKey("automation_rules_json")

    val rulesFlow: Flow<List<AutomationRule>> = context.automationDataStore.data.map { prefs ->
        decode(prefs[keyRules])
    }

    suspend fun getAll(): List<AutomationRule> =
        decode(context.automationDataStore.data.first()[keyRules])

    suspend fun getEnabled(): List<AutomationRule> =
        getAll().filter { it.enabled }

    suspend fun upsert(rule: AutomationRule) {
        context.automationDataStore.edit { prefs ->
            val current = decode(prefs[keyRules]).toMutableList()
            val idx = current.indexOfFirst { it.id == rule.id }
            if (idx >= 0) current[idx] = rule else current.add(rule)
            prefs[keyRules] = encode(current)
        }
    }

    suspend fun deleteByIdOrQuery(idOrQuery: String): AutomationRule? {
        val clean = idOrQuery.trim().lowercase()
        var removed: AutomationRule? = null
        context.automationDataStore.edit { prefs ->
            val current = decode(prefs[keyRules]).toMutableList()
            val match = current.firstOrNull {
                it.id.lowercase() == clean || it.name.lowercase().contains(clean)
            }
            if (match != null) {
                current.remove(match)
                removed = match
            }
            prefs[keyRules] = encode(current)
        }
        return removed
    }

    private fun decode(raw: String?): List<AutomationRule> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            json.decodeFromString(ListSerializer(AutomationRule.serializer()), raw)
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun encode(rules: List<AutomationRule>): String =
        json.encodeToString(ListSerializer(AutomationRule.serializer()), rules)
}
