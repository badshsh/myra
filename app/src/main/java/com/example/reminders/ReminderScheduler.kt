package com.example.reminders

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.example.device.permissions.PermissionInspector
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.Calendar
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

data class ReminderScheduleOutcome(
    val item: ReminderItem,
    val exactScheduled: Boolean
)

@Singleton
class ReminderScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: ReminderRepository
) {
    private val alarmManager: AlarmManager?
        get() = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager

    suspend fun createAndSchedule(
        title: String,
        triggerAtMillis: Long,
        recurrence: ReminderRecurrence = ReminderRecurrence.ONCE
    ): ReminderScheduleOutcome {
        val safeTrigger = triggerAtMillis.coerceAtLeast(System.currentTimeMillis() + 5_000L)
        val item = ReminderItem(
            id = UUID.randomUUID().toString().take(12),
            title = title.trim().ifEmpty { "MYRA Reminder" }.take(140),
            triggerAtMillis = safeTrigger,
            recurrence = recurrence,
            active = true
        )
        repository.upsert(item)
        val exact = scheduleAlarm(item)
        return ReminderScheduleOutcome(item = item, exactScheduled = exact)
    }

    fun scheduleAlarm(item: ReminderItem): Boolean {
        val am = alarmManager ?: return false
        val pending = buildPendingIntent(item)
        val canExact = PermissionInspector.canScheduleExactAlarms(context)
        return try {
            if (canExact) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, item.triggerAtMillis, pending)
                true
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, item.triggerAtMillis, pending)
                false
            }
        } catch (_: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, item.triggerAtMillis, pending)
            false
        }
    }

    suspend fun cancelReminder(idOrTitle: String): ReminderItem? {
        val all = repository.getAll()
        val match = all.firstOrNull { it.id.equals(idOrTitle.trim(), ignoreCase = true) }
            ?: all.firstOrNull { it.title.contains(idOrTitle.trim(), ignoreCase = true) }
            ?: return null
        alarmManager?.cancel(buildPendingIntent(match))
        repository.deleteById(match.id)
        return match
    }

    suspend fun cancelLatest(): ReminderItem? {
        val latest = repository.getActive().maxByOrNull { it.createdAtMillis } ?: return null
        alarmManager?.cancel(buildPendingIntent(latest))
        repository.deleteById(latest.id)
        return latest
    }

    suspend fun listActiveReminders(): List<ReminderItem> =
        repository.getActive()

    suspend fun rescheduleAllActive() {
        val now = System.currentTimeMillis()
        repository.getActive().forEach { item ->
            val adjusted = if (item.triggerAtMillis <= now && item.recurrence != ReminderRecurrence.ONCE) {
                val next = item.copy(triggerAtMillis = computeNextOccurrence(item.triggerAtMillis, item.recurrence, now))
                repository.upsert(next)
                next
            } else {
                item
            }
            if (adjusted.triggerAtMillis > now) {
                scheduleAlarm(adjusted)
            }
        }
    }

    fun computeNextOccurrence(
        previousMillis: Long,
        recurrence: ReminderRecurrence,
        nowMillis: Long = System.currentTimeMillis()
    ): Long {
        val cal = Calendar.getInstance().apply { timeInMillis = previousMillis }
        val field = when (recurrence) {
            ReminderRecurrence.ONCE -> return previousMillis
            ReminderRecurrence.DAILY -> Calendar.DAY_OF_YEAR
            ReminderRecurrence.WEEKLY -> Calendar.WEEK_OF_YEAR
            ReminderRecurrence.MONTHLY -> Calendar.MONTH
        }
        do {
            cal.add(field, 1)
        } while (cal.timeInMillis <= nowMillis)
        return cal.timeInMillis
    }

    private fun buildPendingIntent(item: ReminderItem): PendingIntent {
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            action = ReminderReceiver.ACTION_FIRE_REMINDER
            putExtra(ReminderReceiver.EXTRA_REMINDER_ID, item.id)
            putExtra(ReminderReceiver.EXTRA_REMINDER_TITLE, item.title)
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0
        return PendingIntent.getBroadcast(context, item.id.hashCode(), intent, flags)
    }
}
