/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.voice.audio

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.data.repository.SettingsRepository
import com.example.voice.wakeword.MultiPersonWakeRepository
import com.example.voice.wakeword.WakeListenerState
import com.example.voice.wakeword.WakeWordProfileStore
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

@EntryPoint
@InstallIn(SingletonComponent::class)
interface WakeWordWatchdogEntryPoint {
    fun settingsRepository(): SettingsRepository
    fun wakeWordProfileStore(): WakeWordProfileStore
    fun multiPersonWakeRepository(): MultiPersonWakeRepository
}

/**
 * Lightweight WorkManager watchdog that ensures MYRA's always-on wake word service stays
 * active across OS memory kills, task-swipe removals, and reboot deferrals.
 */
class WakeWordWatchdogWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        return try {
            if (VoiceForegroundBridge.isBackgroundManuallyPaused.value) {
                return Result.success()
            }
            val ep = EntryPointAccessors.fromApplication(
                applicationContext,
                WakeWordWatchdogEntryPoint::class.java
            )
            val settings = ep.settingsRepository().settingsFlow.first()
            val hasProfile = ep.multiPersonWakeRepository().hasAnyEnrolledPerson() ||
                ep.wakeWordProfileStore().currentProfile()?.isComplete == true
            val hasMic = ContextCompat.checkSelfPermission(
                applicationContext,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            val wantsWake = settings.wakeWordAlwaysOnEnabled && hasProfile && hasMic
            val wantsOrb = settings.backgroundOrbEnabled && Settings.canDrawOverlays(applicationContext)

            if (!wantsWake && !wantsOrb) {
                return Result.success()
            }

            val currentState = VoiceForegroundBridge.wakeListenerState.value
            val healthyWakeStates = setOf(
                WakeListenerState.ARMED,
                WakeListenerState.VERIFIED,
                WakeListenerState.PAUSED_FOR_LIVE,
                WakeListenerState.PAUSED_FOR_ENROLLMENT
            )
            val needsSync = !VoiceForegroundBridge.isForegroundActive.value ||
                (wantsWake && currentState !in healthyWakeStates)

            if (needsSync) {
                BackgroundVoiceService.syncBackgroundState(applicationContext)
            }
            Result.success()
        } catch (e: Exception) {
            Log.w(TAG, "WakeWordWatchdogWorker retry: ${e.message}")
            Result.retry()
        }
    }

    companion object {
        private const val TAG = "WakeWordWatchdog"
        const val PERIODIC_WORK_NAME = "myra_wake_word_watchdog"
        const val IMMEDIATE_WORK_NAME = "myra_wake_word_recover_once"

        fun schedulePeriodic(context: Context) {
            runCatching {
                val request = PeriodicWorkRequestBuilder<WakeWordWatchdogWorker>(
                    15,
                    TimeUnit.MINUTES
                ).build()
                WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                    PERIODIC_WORK_NAME,
                    ExistingPeriodicWorkPolicy.KEEP,
                    request
                )
            }
        }

        fun triggerImmediateRecovery(context: Context, delaySeconds: Long = 2L) {
            runCatching {
                val request = OneTimeWorkRequestBuilder<WakeWordWatchdogWorker>()
                    .setInitialDelay(delaySeconds.coerceAtLeast(0L), TimeUnit.SECONDS)
                    .build()
                WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                    IMMEDIATE_WORK_NAME,
                    ExistingWorkPolicy.REPLACE,
                    request
                )
            }
        }

        fun cancelPeriodic(context: Context) {
            runCatching {
                val wm = WorkManager.getInstance(context.applicationContext)
                wm.cancelUniqueWork(PERIODIC_WORK_NAME)
                wm.cancelUniqueWork(IMMEDIATE_WORK_NAME)
            }
        }
    }
}
