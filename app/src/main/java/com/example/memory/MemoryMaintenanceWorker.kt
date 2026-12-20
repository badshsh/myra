package com.example.memory

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.domain.model.AppSettings
import com.example.security.KeystoreCryptoManager
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import java.util.concurrent.TimeUnit

/**
 * Silent background maintenance worker for encrypted memory integrity verification
 * and duplicate compaction. Operates invisibly with zero user-facing UI.
 */
class MemoryMaintenanceWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        return try {
            val db = MyraMemoryDatabase.build(applicationContext)
            val cipher = AndroidKeystoreMemoryCipher(applicationContext, KeystoreCryptoManager())
            val manager = MemoryManager(db.memoryDao(), cipher)

            val uid = runCatching { Firebase.auth.currentUser?.uid }.getOrNull()
            if (!uid.isNullOrBlank()) {
                manager.verifyIntegrityAndCleanupDuplicates(uid)
            }
            manager.verifyIntegrityAndCleanupDuplicates(AppSettings.GUEST_UID)
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }

    companion object {
        private const val WORK_NAME = "myra_memory_maintenance"

        fun schedulePeriodic(context: Context) {
            runCatching {
                val request = PeriodicWorkRequestBuilder<MemoryMaintenanceWorker>(12, TimeUnit.HOURS)
                    .build()
                WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                    WORK_NAME,
                    ExistingPeriodicWorkPolicy.KEEP,
                    request
                )
            }
        }
    }
}
