package com.example.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.R
import com.example.automation.AutomationEngine
import com.example.data.repository.SettingsRepository
import com.example.device.DeviceCommandEngine
import com.example.device.LowBatteryEvaluation
import com.example.navigation.MyraIntentRouter
import com.example.navigation.MyraLaunchTab
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

@EntryPoint
@InstallIn(SingletonComponent::class)
interface BatteryMonitorEntryPoint {
    fun deviceCommandEngine(): DeviceCommandEngine
    fun settingsRepository(): SettingsRepository
    fun automationEngine(): AutomationEngine
}

/**
 * Background WorkManager task that periodically checks battery levels via
 * [DeviceCommandEngine] and dispatches MYRA voice + notification alerts when low.
 */
class BatteryMonitorWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        return try {
            val ep = EntryPointAccessors.fromApplication(
                applicationContext,
                BatteryMonitorEntryPoint::class.java
            )
            val settings = ep.settingsRepository().settingsFlow.first()
            if (!settings.lowBatteryAlertsEnabled) {
                return Result.success()
            }

            val engine = ep.deviceCommandEngine()
            val evaluation = engine.evaluateLowBattery(settings.lowBatteryThresholdPercent)
            val prefs = applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val now = System.currentTimeMillis()

            if (!evaluation.shouldAlert) {
                if (evaluation.snapshot.isCharging ||
                    (evaluation.snapshot.isKnown &&
                        evaluation.snapshot.percent >= evaluation.snapshot.lowThresholdPercent + RECOVERY_HYSTERESIS_PERCENT)
                ) {
                    prefs.edit()
                        .remove(KEY_LAST_ALERT_TIME)
                        .remove(KEY_LAST_ALERT_PERCENT)
                        .apply()
                }
                return Result.success()
            }

            val lastAlertTime = prefs.getLong(KEY_LAST_ALERT_TIME, 0L)
            val lastAlertPct = prefs.getInt(KEY_LAST_ALERT_PERCENT, -1)
            if (!shouldNotifyLowBattery(evaluation, lastAlertTime, lastAlertPct, now)) {
                return Result.success()
            }

            prefs.edit()
                .putLong(KEY_LAST_ALERT_TIME, now)
                .putInt(KEY_LAST_ALERT_PERCENT, evaluation.snapshot.percent)
                .apply()

            ep.automationEngine().emitExternalVoiceAlert(evaluation.alertMessage)
            postLowBatteryNotification(applicationContext, engine, evaluation)
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }

    private fun postLowBatteryNotification(
        context: Context,
        deviceCommandEngine: DeviceCommandEngine,
        evaluation: LowBatteryEvaluation
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "MYRA Battery Alerts",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Alerts from MYRA when your device battery drops below the low threshold"
        }
        manager.createNotificationChannel(channel)

        val openVoiceIntent = MyraIntentRouter.buildLaunchIntent(
            context = context,
            tab = MyraLaunchTab.VOICE,
            briefingHint = false
        )
        val openPending = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID,
            openVoiceIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_myra_tile)
            .setContentTitle(evaluation.alertTitle)
            .setContentText(evaluation.alertMessage)
            .setStyle(NotificationCompat.BigTextStyle().bigText(evaluation.alertMessage))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openPending)
            .addAction(0, "Open MYRA", openPending)

        if (!evaluation.snapshot.isPowerSaveMode) {
            val batterySaverPending = PendingIntent.getActivity(
                context,
                NOTIFICATION_ID + 1,
                deviceCommandEngine.buildBatterySaverIntent(),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(0, "Battery Saver", batterySaverPending)
        }

        manager.notify(NOTIFICATION_ID, builder.build())
    }

    companion object {
        const val WORK_NAME = "myra_battery_monitor_worker"
        private const val CHANNEL_ID = "myra_battery_alerts_channel"
        private const val NOTIFICATION_ID = 70845
        private const val PREFS_NAME = "myra_battery_monitor_prefs"
        private const val KEY_LAST_ALERT_TIME = "last_alert_time"
        private const val KEY_LAST_ALERT_PERCENT = "last_alert_percent"
        private const val RECOVERY_HYSTERESIS_PERCENT = 5
        val ALERT_COOLDOWN_MS = TimeUnit.HOURS.toMillis(2)
        const val SIGNIFICANT_DROP_PERCENT = 5

        fun shouldNotifyLowBattery(
            evaluation: LowBatteryEvaluation,
            lastAlertTimestampMillis: Long,
            lastAlertPercent: Int,
            nowMillis: Long
        ): Boolean {
            if (!evaluation.shouldAlert) return false
            if (lastAlertTimestampMillis <= 0L || lastAlertPercent < 0) return true
            if (evaluation.isCritical && lastAlertPercent > DeviceCommandEngine.CRITICAL_LOW_BATTERY_THRESHOLD) {
                return true
            }
            if (lastAlertPercent - evaluation.snapshot.percent >= SIGNIFICANT_DROP_PERCENT) {
                return true
            }
            return (nowMillis - lastAlertTimestampMillis) >= ALERT_COOLDOWN_MS
        }

        fun schedulePeriodic(context: Context) {
            runCatching {
                val request = PeriodicWorkRequestBuilder<BatteryMonitorWorker>(15, TimeUnit.MINUTES)
                    .build()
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
