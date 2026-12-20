package com.example.reminders

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.R
import com.example.automation.AutomationEngine
import com.example.navigation.MyraIntentRouter
import com.example.navigation.MyraLaunchTab
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

@EntryPoint
@InstallIn(SingletonComponent::class)
interface ReminderReceiverEntryPoint {
    fun reminderRepository(): ReminderRepository
    fun reminderScheduler(): ReminderScheduler
    fun automationEngine(): AutomationEngine
}

class ReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != ACTION_FIRE_REMINDER && action != ACTION_SNOOZE_REMINDER) return

        val reminderId = intent.getStringExtra(EXTRA_REMINDER_ID).orEmpty()
        val fallbackTitle = intent.getStringExtra(EXTRA_REMINDER_TITLE).orEmpty().ifBlank { "MYRA Reminder" }

        val pendingResult = goAsync()
        val handler = CoroutineExceptionHandler { _, t ->
            Log.e("ReminderReceiver", "Uncaught reminder receiver error", t)
        }
        CoroutineScope(SupervisorJob() + Dispatchers.IO + handler).launch {
            try {
                val ep = EntryPointAccessors.fromApplication(
                    context.applicationContext,
                    ReminderReceiverEntryPoint::class.java
                )
                val repo = ep.reminderRepository()
                val scheduler = ep.reminderScheduler()

                if (action == ACTION_SNOOZE_REMINDER) {
                    val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                    manager.cancel(reminderId.hashCode())
                    val existing = repo.getAll().firstOrNull { it.id == reminderId }
                    val snoozedAt = System.currentTimeMillis() + SNOOZE_DURATION_MS
                    if (existing != null) {
                        val updated = existing.copy(triggerAtMillis = snoozedAt, active = true)
                        repo.upsert(updated)
                        scheduler.scheduleAlarm(updated)
                    } else if (fallbackTitle.isNotBlank()) {
                        scheduler.createAndSchedule(
                            title = fallbackTitle,
                            triggerAtMillis = snoozedAt,
                            recurrence = ReminderRecurrence.ONCE
                        )
                    }
                    return@launch
                }

                val item = repo.getAll().firstOrNull { it.id == reminderId }
                val title = item?.title ?: fallbackTitle

                showReminderNotification(context, reminderId, title)

                if (item != null) {
                    val now = System.currentTimeMillis()
                    if (item.recurrence == ReminderRecurrence.ONCE) {
                        repo.upsert(item.copy(active = false, lastTriggeredMillis = now))
                    } else {
                        val nextTime = scheduler.computeNextOccurrence(item.triggerAtMillis, item.recurrence, now)
                        val updated = item.copy(triggerAtMillis = nextTime, lastTriggeredMillis = now)
                        repo.upsert(updated)
                        scheduler.scheduleAlarm(updated)
                    }
                }
                ep.automationEngine().onReminderFired(title)
            } catch (e: Exception) {
                Log.e("ReminderReceiver", "Reminder execution failed", e)
            } finally {
                runCatching { pendingResult.finish() }
            }
        }
    }

    private fun showReminderNotification(context: Context, reminderId: String, title: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val notifId = reminderId.hashCode()
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "MYRA Reminders",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Scheduled MYRA voice reminders"
        }
        manager.createNotificationChannel(channel)

        val openVoiceIntent = MyraIntentRouter.buildLaunchIntent(context, MyraLaunchTab.VOICE)
        val openPending = PendingIntent.getActivity(
            context,
            notifId,
            openVoiceIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val snoozeIntent = Intent(context, ReminderReceiver::class.java).apply {
            action = ACTION_SNOOZE_REMINDER
            putExtra(EXTRA_REMINDER_ID, reminderId)
            putExtra(EXTRA_REMINDER_TITLE, title)
        }
        val snoozePending = PendingIntent.getBroadcast(
            context,
            notifId xor 0x3F3F,
            snoozeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_myra_tile)
            .setContentTitle("MYRA Reminder")
            .setContentText(title)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openPending)
            .addAction(0, "Snooze 10m", snoozePending)
            .addAction(0, "Open Voice", openPending)
            .build()
        runCatching { manager.notify(notifId, notification) }
    }

    companion object {
        const val ACTION_FIRE_REMINDER = "com.example.reminders.ACTION_FIRE_REMINDER"
        const val ACTION_SNOOZE_REMINDER = "com.example.reminders.ACTION_SNOOZE_REMINDER"
        const val EXTRA_REMINDER_ID = "extra_reminder_id"
        const val EXTRA_REMINDER_TITLE = "extra_reminder_title"
        const val SNOOZE_DURATION_MS = 10 * 60_000L
        private const val CHANNEL_ID = "myra_reminders_channel"
    }
}
