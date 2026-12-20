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
import com.example.alarms.AlarmTimerRepository
import com.example.data.repository.SettingsRepository
import com.example.navigation.MyraIntentRouter
import com.example.navigation.MyraLaunchTab
import com.example.reminders.ReminderRepository
import com.example.tasks.AgentTaskRepository
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.first
import java.util.Calendar
import java.util.concurrent.TimeUnit

@EntryPoint
@InstallIn(SingletonComponent::class)
interface DailyBriefingEntryPoint {
    fun settingsRepository(): SettingsRepository
    fun agentTaskRepository(): AgentTaskRepository
    fun reminderRepository(): ReminderRepository
    fun alarmTimerRepository(): AlarmTimerRepository
}

/**
 * Proactive Personal Agent worker that delivers a concise 8:30 AM digest
 * when the user has pending tasks, active reminders, or active alarms/timers.
 */
class DailyBriefingWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        return try {
            val ep = EntryPointAccessors.fromApplication(
                applicationContext,
                DailyBriefingEntryPoint::class.java
            )
            val settings = ep.settingsRepository().settingsFlow.first()
            if (!settings.dailyBriefingNotificationsEnabled) {
                return Result.success()
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(
                    applicationContext,
                    Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                return Result.success()
            }

            val tasksCount = ep.agentTaskRepository().getPendingTasks().size
            val remindersCount = ep.reminderRepository().getActive().size
            val alarmsCount = ep.alarmTimerRepository().getActive().size

            val summary = buildBriefingSummary(tasksCount, remindersCount, alarmsCount)
                ?: return Result.success()

            postBriefingNotification(applicationContext, summary)
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }

    private fun postBriefingNotification(context: Context, summary: String) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "MYRA Daily Briefing",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Proactive morning summary of your tasks, reminders, and schedule"
        }
        manager.createNotificationChannel(channel)

        val openBriefingIntent = MyraIntentRouter.buildLaunchIntent(
            context = context,
            tab = MyraLaunchTab.VOICE,
            briefingHint = true
        )
        val pendingIntent = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID,
            openBriefingIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_myra_tile)
            .setContentTitle("MYRA Morning Briefing")
            .setContentText(summary)
            .setStyle(NotificationCompat.BigTextStyle().bigText(summary))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .addAction(0, "Open Briefing", pendingIntent)
            .build()

        manager.notify(NOTIFICATION_ID, notification)
    }

    companion object {
        private const val WORK_NAME = "myra_daily_briefing_worker"
        private const val CHANNEL_ID = "myra_daily_briefing_channel"
        private const val NOTIFICATION_ID = 70830

        fun buildBriefingSummary(
            tasksCount: Int,
            remindersCount: Int,
            alarmsCount: Int
        ): String? {
            if (tasksCount <= 0 && remindersCount <= 0 && alarmsCount <= 0) {
                return null
            }
            val parts = buildList {
                if (tasksCount > 0) {
                    add("$tasksCount pending ${if (tasksCount == 1) "task" else "tasks"}")
                }
                if (remindersCount > 0) {
                    add("$remindersCount active ${if (remindersCount == 1) "reminder" else "reminders"}")
                }
                if (alarmsCount > 0) {
                    add("$alarmsCount scheduled ${if (alarmsCount == 1) "alarm" else "alarms"}")
                }
            }
            return "Today's focus: ${parts.joinToString(", ")}. Tap to hear your full MYRA briefing."
        }

        fun computeInitialDelayToMorningMillis(
            nowMillis: Long,
            targetHour: Int = 8,
            targetMinute: Int = 30
        ): Long {
            val target = Calendar.getInstance().apply {
                timeInMillis = nowMillis
                set(Calendar.HOUR_OF_DAY, targetHour)
                set(Calendar.MINUTE, targetMinute)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            if (target.timeInMillis <= nowMillis) {
                target.add(Calendar.DAY_OF_YEAR, 1)
            }
            return (target.timeInMillis - nowMillis).coerceAtLeast(TimeUnit.MINUTES.toMillis(1))
        }

        fun schedulePeriodic(context: Context) {
            runCatching {
                val delayMs = computeInitialDelayToMorningMillis(System.currentTimeMillis())
                val request = PeriodicWorkRequestBuilder<DailyBriefingWorker>(24, TimeUnit.HOURS)
                    .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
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
