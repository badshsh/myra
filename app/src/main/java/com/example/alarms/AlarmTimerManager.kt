package com.example.alarms

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.AlarmClock
import com.example.device.permissions.PermissionInspector
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.Calendar
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

data class AlarmScheduleResult(
    val item: AlarmTimerItem,
    val exactScheduled: Boolean,
    val scheduledInClockApp: Boolean = false
)

@Singleton
class AlarmTimerManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: AlarmTimerRepository
) {
    private val alarmManager: AlarmManager?
        get() = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager

    suspend fun setAlarm(
        hour: Int,
        minute: Int,
        label: String = "MYRA Alarm",
        repeatingDaily: Boolean = false,
        scheduleSystemClockApp: Boolean = false
    ): AlarmScheduleResult {
        val clampedHour = hour.coerceIn(0, 23)
        val clampedMin = minute.coerceIn(0, 59)
        val cleanLabel = label.trim().ifEmpty { "MYRA Alarm" }.take(100)
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, clampedHour)
            set(Calendar.MINUTE, clampedMin)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= System.currentTimeMillis()) {
                add(Calendar.DAY_OF_YEAR, 1)
            }
        }
        val item = AlarmTimerItem(
            id = "alm_${UUID.randomUUID().toString().take(8)}",
            kind = AlarmTimerKind.ALARM,
            label = cleanLabel,
            triggerAtMillis = cal.timeInMillis,
            hour = clampedHour,
            minute = clampedMin,
            repeatingDaily = repeatingDaily,
            active = true
        )
        repository.upsert(item)
        val clockScheduled = if (scheduleSystemClockApp) {
            scheduleInClockApp(
                hour = clampedHour,
                minute = clampedMin,
                label = cleanLabel,
                repeatingDaily = repeatingDaily
            )
        } else {
            false
        }
        val localScheduled = scheduleItem(item)
        return AlarmScheduleResult(
            item = item,
            exactScheduled = localScheduled || clockScheduled,
            scheduledInClockApp = clockScheduled
        )
    }

    suspend fun startTimer(
        durationSeconds: Long,
        label: String = "MYRA Timer",
        scheduleSystemClockApp: Boolean = false
    ): AlarmScheduleResult {
        val safeSeconds = durationSeconds.coerceAtLeast(1L)
        val safeDurationMs = safeSeconds * 1000L
        val cleanLabel = label.trim().ifEmpty { "MYRA Timer" }.take(100)
        val item = AlarmTimerItem(
            id = "tmr_${UUID.randomUUID().toString().take(8)}",
            kind = AlarmTimerKind.TIMER,
            label = cleanLabel,
            triggerAtMillis = System.currentTimeMillis() + safeDurationMs,
            durationMillis = safeDurationMs,
            active = true
        )
        repository.upsert(item)
        val clockScheduled = if (scheduleSystemClockApp) {
            startTimerInClockApp(safeSeconds, cleanLabel)
        } else {
            false
        }
        val localScheduled = scheduleItem(item)
        return AlarmScheduleResult(
            item = item,
            exactScheduled = localScheduled || clockScheduled,
            scheduledInClockApp = clockScheduled
        )
    }

    fun buildClockAlarmIntent(
        hour: Int,
        minute: Int,
        label: String,
        repeatingDaily: Boolean,
        skipUi: Boolean = true
    ): Intent {
        return Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, hour.coerceIn(0, 23))
            putExtra(AlarmClock.EXTRA_MINUTES, minute.coerceIn(0, 59))
            putExtra(AlarmClock.EXTRA_MESSAGE, label.trim().ifEmpty { "MYRA Alarm" }.take(100))
            putExtra(AlarmClock.EXTRA_SKIP_UI, skipUi)
            if (repeatingDaily) {
                putIntegerArrayListExtra(
                    AlarmClock.EXTRA_DAYS,
                    arrayListOf(
                        Calendar.SUNDAY,
                        Calendar.MONDAY,
                        Calendar.TUESDAY,
                        Calendar.WEDNESDAY,
                        Calendar.THURSDAY,
                        Calendar.FRIDAY,
                        Calendar.SATURDAY
                    )
                )
            }
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun scheduleInClockApp(
        hour: Int,
        minute: Int,
        label: String = "MYRA Alarm",
        repeatingDaily: Boolean = false
    ): Boolean {
        val pm = context.packageManager
        val skipIntent = buildClockAlarmIntent(hour, minute, label, repeatingDaily, skipUi = true)
        if (skipIntent.resolveActivity(pm) != null) {
            if (runCatching { context.startActivity(skipIntent) }.isSuccess) {
                return true
            }
        }
        val uiIntent = buildClockAlarmIntent(hour, minute, label, repeatingDaily, skipUi = false)
        if (uiIntent.resolveActivity(pm) != null) {
            return runCatching { context.startActivity(uiIntent) }.isSuccess
        }
        return false
    }

    fun buildClockTimerIntent(
        durationSeconds: Long,
        label: String,
        skipUi: Boolean = true
    ): Intent {
        val boundedSeconds = durationSeconds.coerceIn(1L, 86_400L).toInt()
        return Intent(AlarmClock.ACTION_SET_TIMER).apply {
            putExtra(AlarmClock.EXTRA_LENGTH, boundedSeconds)
            putExtra(AlarmClock.EXTRA_MESSAGE, label.trim().ifEmpty { "MYRA Timer" }.take(100))
            putExtra(AlarmClock.EXTRA_SKIP_UI, skipUi)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun startTimerInClockApp(
        durationSeconds: Long,
        label: String = "MYRA Timer"
    ): Boolean {
        val pm = context.packageManager
        val skipIntent = buildClockTimerIntent(durationSeconds, label, skipUi = true)
        if (skipIntent.resolveActivity(pm) != null) {
            if (runCatching { context.startActivity(skipIntent) }.isSuccess) {
                return true
            }
        }
        val uiIntent = buildClockTimerIntent(durationSeconds, label, skipUi = false)
        if (uiIntent.resolveActivity(pm) != null) {
            return runCatching { context.startActivity(uiIntent) }.isSuccess
        }
        return false
    }

    fun scheduleItem(item: AlarmTimerItem): Boolean {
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

    suspend fun cancelLast(kind: AlarmTimerKind? = null): AlarmTimerItem? {
        val candidates = repository.getActive().let { list ->
            if (kind != null) list.filter { it.kind == kind } else list
        }
        val target = candidates.maxByOrNull { it.createdAtMillis } ?: return null
        alarmManager?.cancel(buildPendingIntent(target))
        repository.deleteById(target.id)
        return target
    }

    suspend fun cancelByIdOrLabel(query: String, kind: AlarmTimerKind? = null): AlarmTimerItem? {
        val clean = query.trim().lowercase()
        val candidates = repository.getActive().let { list ->
            if (kind != null) list.filter { it.kind == kind } else list
        }
        val target = candidates.firstOrNull {
            it.id.lowercase() == clean || it.label.lowercase().contains(clean)
        } ?: return null
        alarmManager?.cancel(buildPendingIntent(target))
        repository.deleteById(target.id)
        return target
    }

    suspend fun listActive(kind: AlarmTimerKind? = null): List<AlarmTimerItem> {
        val now = System.currentTimeMillis()
        val active = repository.getActive().filter { it.triggerAtMillis > now - 30_000L }
        return if (kind != null) active.filter { it.kind == kind } else active
    }

    suspend fun rescheduleAllActive() {
        val now = System.currentTimeMillis()
        repository.getActive().forEach { item ->
            if (item.triggerAtMillis > now) {
                scheduleItem(item)
            } else if (item.repeatingDaily) {
                val cal = Calendar.getInstance().apply { timeInMillis = item.triggerAtMillis }
                while (cal.timeInMillis <= now) {
                    cal.add(Calendar.DAY_OF_YEAR, 1)
                }
                val next = item.copy(triggerAtMillis = cal.timeInMillis)
                repository.upsert(next)
                scheduleItem(next)
            }
        }
    }

    private fun buildPendingIntent(item: AlarmTimerItem): PendingIntent {
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = AlarmReceiver.ACTION_FIRE_ALARM_TIMER
            putExtra(AlarmReceiver.EXTRA_ITEM_ID, item.id)
            putExtra(AlarmReceiver.EXTRA_ITEM_KIND, item.kind.name)
            putExtra(AlarmReceiver.EXTRA_ITEM_LABEL, item.label)
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0
        return PendingIntent.getBroadcast(context, item.id.hashCode(), intent, flags)
    }

    companion object {
        fun parseFlexibleTime(expression: String?): Pair<Int, Int>? {
            if (expression.isNullOrBlank()) return null
            val normalized = com.example.tools.SmartUtilityEngine.normalizeDigits(expression)
                .trim()
                .lowercase(java.util.Locale.US)
            val isPm = normalized.contains("pm") || normalized.contains("p.m") ||
                normalized.contains("বিকাল") || normalized.contains("রাত") || normalized.contains("সন্ধ্যা")
            val isAm = normalized.contains("am") || normalized.contains("a.m") ||
                normalized.contains("সকাল") || normalized.contains("ভোর")

            val colonMatch = Regex("""(\d{1,2})\s*[:.]\s*(\d{1,2})""").find(normalized)
            var hour: Int
            var minute: Int
            if (colonMatch != null) {
                hour = colonMatch.groupValues[1].toIntOrNull() ?: return null
                minute = colonMatch.groupValues[2].toIntOrNull() ?: return null
            } else {
                val hourOnly = Regex("""\b(\d{1,2})\b""").find(normalized) ?: return null
                hour = hourOnly.groupValues[1].toIntOrNull() ?: return null
                minute = 0
            }

            if (isPm && hour in 1..11) hour += 12
            if (isAm && hour == 12) hour = 0
            if (hour !in 0..23 || minute !in 0..59) return null
            return hour to minute
        }
    }
}
