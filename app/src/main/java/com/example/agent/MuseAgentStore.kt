/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.agent

import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * On-device persistent store for autonomous agent missions, timelines, browser URLs, and logs.
 * Keeps durable execution history intact across screen changes and app restarts without altering
 * Firestore security rules.
 */
@Singleton
class MuseAgentStore @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val mutex = Mutex()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        isLenient = true
    }

    private val storageFile: File
        get() = File(context.filesDir, "myra_agent_missions.json")

    suspend fun loadMissions(): List<AgentMission> = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching {
                if (!storageFile.exists()) return@withLock emptyList()
                val raw = storageFile.readText()
                if (raw.isBlank()) return@withLock emptyList()
                json.decodeFromString<List<AgentMission>>(raw)
                    .sortedByDescending { it.updatedAtMillis }
            }.getOrElse { err ->
                Log.w(TAG, "Failed to load saved agent missions", err)
                emptyList()
            }
        }
    }

    suspend fun saveMissions(missions: List<AgentMission>) = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching {
                val trimmed = missions
                    .sortedByDescending { it.updatedAtMillis }
                    .take(MAX_SAVED_MISSIONS)
                val tempFile = File(context.filesDir, "myra_agent_missions.json.tmp")
                tempFile.writeText(json.encodeToString(trimmed))
                if (!tempFile.renameTo(storageFile)) {
                    storageFile.writeText(json.encodeToString(trimmed))
                    tempFile.delete()
                }
            }.onFailure { err ->
                Log.w(TAG, "Failed to persist agent missions", err)
            }
        }
    }

    companion object {
        private const val TAG = "MuseAgentStore"
        private const val MAX_SAVED_MISSIONS = 30
    }
}
