/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example

import android.app.Application
import com.example.automation.AutomationEngine
import com.example.background.BackgroundEventMonitor
import com.example.background.BackgroundMonitoringWorker
import com.example.background.BackgroundPreferencesRepository
import com.example.data.repository.SettingsRepository
import com.example.memory.MemoryMaintenanceWorker
import com.example.notifications.BatteryMonitorWorker
import com.example.notifications.DailyBriefingWorker
import com.example.voice.audio.BackgroundVoiceService
import com.example.voice.audio.VoiceForegroundBridge
import com.example.voice.audio.WakeWordWatchdogWorker
import com.example.voice.wakeword.MultiPersonWakeRepository
import com.example.voice.wakeword.WakeWordProfileStore
import dagger.hilt.android.HiltAndroidApp
import android.util.Log
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class MyraApplication : Application() {

    @Inject
    lateinit var automationEngine: AutomationEngine

    @Inject
    lateinit var settingsRepository: SettingsRepository

    @Inject
    lateinit var wakeWordProfileStore: WakeWordProfileStore

    @Inject
    lateinit var multiPersonWakeRepository: MultiPersonWakeRepository

    @Inject
    lateinit var backgroundPreferencesRepository: BackgroundPreferencesRepository

    @Inject
    lateinit var backgroundEventMonitor: BackgroundEventMonitor

    private val exceptionHandler = CoroutineExceptionHandler { _, throwable ->
        Log.e("MyraApplication", "Uncaught application coroutine failure", throwable)
    }

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO + exceptionHandler)

    override fun onCreate() {
        super.onCreate()
        automationEngine.startMonitoring()
        MemoryMaintenanceWorker.schedulePeriodic(this)
        appScope.launch {
            val settings = runCatching {
                settingsRepository.settingsFlow.first()
            }.getOrNull()
            val briefingEnabled = settings?.dailyBriefingNotificationsEnabled ?: true
            val batteryAlertsEnabled = settings?.lowBatteryAlertsEnabled ?: true

            if (briefingEnabled) {
                DailyBriefingWorker.schedulePeriodic(this@MyraApplication)
            } else {
                DailyBriefingWorker.cancelPeriodic(this@MyraApplication)
            }

            if (batteryAlertsEnabled) {
                BatteryMonitorWorker.schedulePeriodic(this@MyraApplication)
            } else {
                BatteryMonitorWorker.cancelPeriodic(this@MyraApplication)
            }

            val bgSettings = runCatching {
                backgroundPreferencesRepository.getSettingsSnapshot()
            }.getOrNull()
            if (bgSettings?.monitoringEnabled == true && !bgSettings.isManuallyPaused) {
                backgroundEventMonitor.refreshBaseline(forceResetMilestones = false)
                BackgroundMonitoringWorker.schedulePeriodic(this@MyraApplication)
            } else {
                BackgroundMonitoringWorker.cancelPeriodic(this@MyraApplication)
            }

            val hasOverlayExemption = android.provider.Settings.canDrawOverlays(this@MyraApplication)
            val profileReady = multiPersonWakeRepository.hasAnyEnrolledPerson() ||
                wakeWordProfileStore.currentProfile()?.isComplete == true
            val wantsOrb = settings?.backgroundOrbEnabled == true && hasOverlayExemption
            val wantsWake = settings?.wakeWordAlwaysOnEnabled == true && profileReady
            if ((wantsOrb || wantsWake) && !VoiceForegroundBridge.isBackgroundManuallyPaused.value) {
                WakeWordWatchdogWorker.schedulePeriodic(this@MyraApplication)
                BackgroundVoiceService.syncBackgroundState(this@MyraApplication)
            } else if (!wantsOrb && !wantsWake) {
                WakeWordWatchdogWorker.cancelPeriodic(this@MyraApplication)
            }
        }
    }
}
