/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.background

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.TimeUnit

@EntryPoint
@InstallIn(SingletonComponent::class)
interface BackgroundMonitoringWorkerEntryPoint {
    fun backgroundPreferencesRepository(): BackgroundPreferencesRepository
    fun backgroundEventMonitor(): BackgroundEventMonitor
}

/**
 * Battery-efficient WorkManager watchdog (15-minute minimum interval) that performs deferred
 * battery evaluation and recovers eligible monitoring without polling loops.
 */
class BackgroundMonitoringWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        return try {
            val ep = EntryPointAccessors.fromApplication(
                applicationContext,
                BackgroundMonitoringWorkerEntryPoint::class.java
            )
            val settings = ep.backgroundPreferencesRepository().getSettingsSnapshot()
            if (!settings.monitoringEnabled || settings.isManuallyPaused) {
                return Result.success()
            }

            ep.backgroundEventMonitor().checkPeriodicBatteryFallback()

            val currentStatus = ep.backgroundEventMonitor().serviceStatus.value
            if (currentStatus == MonitoringServiceStatus.STOPPED ||
                currentStatus == MonitoringServiceStatus.RESTRICTED_BY_OS
            ) {
                val recovered = BackgroundMonitorService.startOrSync(applicationContext)
                if (!recovered) {
                    ep.backgroundEventMonitor().updateServiceStatus(
                        MonitoringServiceStatus.RESTRICTED_BY_OS,
                        errorMessage = "Android background limits deferred foreground monitoring; periodic WorkManager check remains active."
                    )
                }
            }
            Result.success()
        } catch (e: Exception) {
            Log.w(TAG, "BackgroundMonitoringWorker retry: ${e.message}")
            Result.retry()
        }
    }

    companion object {
        private const val TAG = "BgMonitoringWorker"
        const val WORK_NAME = "myra_always_active_bg_watchdog"

        fun schedulePeriodic(context: Context) {
            runCatching {
                val request = PeriodicWorkRequestBuilder<BackgroundMonitoringWorker>(
                    15,
                    TimeUnit.MINUTES
                ).build()
                WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                    WORK_NAME,
                    ExistingPeriodicWorkPolicy.KEEP,
                    request
                )
            }
        }

        fun cancelPeriodic(context: Context) {
            runCatching {
                WorkManager.getInstance(context.applicationContext).cancelUniqueWork(WORK_NAME)
            }
        }
    }
}
