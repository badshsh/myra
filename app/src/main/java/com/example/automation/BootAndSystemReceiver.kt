package com.example.automation

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.util.Log
import com.example.alarms.AlarmTimerManager
import com.example.background.BackgroundEventMonitor
import com.example.background.BackgroundMonitorService
import com.example.background.BackgroundMonitoringWorker
import com.example.background.BackgroundPreferencesRepository
import com.example.background.MonitoringServiceStatus
import com.example.data.repository.SettingsRepository
import com.example.notifications.BatteryMonitorWorker
import com.example.notifications.DailyBriefingWorker
import com.example.reminders.ReminderScheduler
import com.example.voice.audio.BackgroundVoiceService
import com.example.voice.audio.WakeWordWatchdogWorker
import com.example.voice.wakeword.MultiPersonWakeRepository
import com.example.voice.wakeword.WakeWordProfileStore
import com.example.widget.MyraAgentWidgetProvider
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

@EntryPoint
@InstallIn(SingletonComponent::class)
interface BootReceiverEntryPoint {
    fun reminderScheduler(): ReminderScheduler
    fun alarmTimerManager(): AlarmTimerManager
    fun automationEngine(): AutomationEngine
    fun settingsRepository(): SettingsRepository
    fun wakeWordProfileStore(): WakeWordProfileStore
    fun multiPersonWakeRepository(): MultiPersonWakeRepository
    fun backgroundPreferencesRepository(): BackgroundPreferencesRepository
    fun backgroundEventMonitor(): BackgroundEventMonitor
}

class BootAndSystemReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action !in SUPPORTED_BOOT_ACTIONS) {
            return
        }

        val pendingResult = goAsync()
        val handler = CoroutineExceptionHandler { _, throwable ->
            Log.e("BootAndSystemReceiver", "Uncaught boot receiver error", throwable)
        }
        CoroutineScope(SupervisorJob() + Dispatchers.IO + handler).launch {
            try {
                withTimeoutOrNull(8_000L) {
                    val ep = EntryPointAccessors.fromApplication(
                        context.applicationContext,
                        BootReceiverEntryPoint::class.java
                    )
                    ep.reminderScheduler().rescheduleAllActive()
                    ep.alarmTimerManager().rescheduleAllActive()
                    ep.automationEngine().rescheduleScheduledRules()
                    ep.automationEngine().startMonitoring()

                    val settings = runCatching { ep.settingsRepository().settingsFlow.first() }.getOrNull()
                    if (settings?.dailyBriefingNotificationsEnabled != false) {
                        DailyBriefingWorker.schedulePeriodic(context)
                    }
                    if (settings?.lowBatteryAlertsEnabled != false) {
                        BatteryMonitorWorker.schedulePeriodic(context)
                    }

                    val profile = ep.wakeWordProfileStore().currentProfile()
                    val shouldRestoreWake = settings?.wakeWordAlwaysOnEnabled == true &&
                        (ep.multiPersonWakeRepository().hasAnyEnrolledPerson() || profile?.isComplete == true)
                    val shouldRestoreOrb = settings?.backgroundOrbEnabled == true && Settings.canDrawOverlays(context)
                    if (shouldRestoreWake || shouldRestoreOrb) {
                        WakeWordWatchdogWorker.schedulePeriodic(context)
                        BackgroundVoiceService.startFromBoot(context)
                    } else {
                        WakeWordWatchdogWorker.cancelPeriodic(context)
                    }

                    // Restore MYRA Always Active Background Announcement Engine if permitted
                    val bgSettings = runCatching {
                        ep.backgroundPreferencesRepository().getSettingsSnapshot()
                    }.getOrNull()
                    if (bgSettings != null &&
                        bgSettings.monitoringEnabled &&
                        bgSettings.startMonitoringAfterReboot &&
                        !bgSettings.isManuallyPaused
                    ) {
                        ep.backgroundEventMonitor().refreshBaseline(forceResetMilestones = true)
                        BackgroundMonitoringWorker.schedulePeriodic(context)
                        val started = BackgroundMonitorService.startFromBoot(context)
                        if (!started) {
                            ep.backgroundEventMonitor().updateServiceStatus(
                                MonitoringServiceStatus.RESTRICTED_BY_OS,
                                errorMessage = "Android deferred foreground service startup after reboot; periodic monitor scheduled."
                            )
                        }
                    } else {
                        BackgroundMonitoringWorker.cancelPeriodic(context)
                    }

                    MyraAgentWidgetProvider.requestRefresh(context)
                }
            } catch (e: Exception) {
                Log.e("BootAndSystemReceiver", "Boot restore task failed", e)
            } finally {
                runCatching { pendingResult.finish() }
            }
        }
    }

    companion object {
        val SUPPORTED_BOOT_ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            "android.intent.action.QUICKBOOT_POWERON",
            "com.htc.intent.action.QUICKBOOT_POWERON"
        )
    }
}
