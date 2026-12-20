package com.example.alarms

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.Calendar

@EntryPoint
@InstallIn(SingletonComponent::class)
interface AlarmReceiverEntryPoint {
    fun alarmTimerRepository(): AlarmTimerRepository
    fun alarmTimerManager(): AlarmTimerManager
}

class AlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_FIRE_ALARM_TIMER) return
        val itemId = intent.getStringExtra(EXTRA_ITEM_ID).orEmpty()
        val kindName = intent.getStringExtra(EXTRA_ITEM_KIND) ?: AlarmTimerKind.ALARM.name
        val fallbackLabel = intent.getStringExtra(EXTRA_ITEM_LABEL).orEmpty().ifBlank { "MYRA Alert" }

        val pendingResult = goAsync()
        val handler = CoroutineExceptionHandler { _, t ->
            Log.e("AlarmReceiver", "Uncaught alarm receiver error", t)
        }
        CoroutineScope(SupervisorJob() + Dispatchers.IO + handler).launch {
            try {
                val ep = EntryPointAccessors.fromApplication(
                    context.applicationContext,
                    AlarmReceiverEntryPoint::class.java
                )
                val repo = ep.alarmTimerRepository()
                val manager = ep.alarmTimerManager()
                val item = repo.getAll().firstOrNull { it.id == itemId }
                val kind = item?.kind ?: enumValues<AlarmTimerKind>()
                    .firstOrNull { it.name == kindName } ?: AlarmTimerKind.ALARM
                val label = item?.label ?: fallbackLabel

                showAlarmNotification(context, itemId.hashCode(), kind, label)

                if (item != null) {
                    if (item.repeatingDaily) {
                        val nextCal = Calendar.getInstance().apply {
                            timeInMillis = item.triggerAtMillis
                            add(Calendar.DAY_OF_YEAR, 1)
                        }
                        val next = item.copy(triggerAtMillis = nextCal.timeInMillis)
                        repo.upsert(next)
                        manager.scheduleItem(next)
                    } else {
                        repo.upsert(item.copy(active = false))
                    }
                }
            } catch (e: Exception) {
                Log.e("AlarmReceiver", "Alarm execution failed", e)
            } finally {
                runCatching { pendingResult.finish() }
            }
        }
    }

    private fun showAlarmNotification(
        context: Context,
        notifId: Int,
        kind: AlarmTimerKind,
        label: String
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
        val soundUri = RingtoneManager.getDefaultUri(
            if (kind == AlarmTimerKind.ALARM) RingtoneManager.TYPE_ALARM else RingtoneManager.TYPE_NOTIFICATION
        )
        val channel = NotificationChannel(
            CHANNEL_ID,
            "MYRA Alarms & Timers",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Notifications for MYRA alarms and countdown timers"
            setSound(
                soundUri,
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            enableVibration(true)
        }
        manager.createNotificationChannel(channel)

        val openIntent = PendingIntent.getActivity(
            context,
            notifId,
            Intent(context, MainActivity::class.java).addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            ),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = if (kind == AlarmTimerKind.ALARM) "MYRA Alarm" else "MYRA Timer Finished"
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_myra_tile)
            .setContentTitle(title)
            .setContentText(label)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setAutoCancel(true)
            .setContentIntent(openIntent)
            .build()
        runCatching { manager.notify(notifId, notification) }
    }

    companion object {
        const val ACTION_FIRE_ALARM_TIMER = "com.example.alarms.ACTION_FIRE_ALARM_TIMER"
        const val EXTRA_ITEM_ID = "extra_item_id"
        const val EXTRA_ITEM_KIND = "extra_item_kind"
        const val EXTRA_ITEM_LABEL = "extra_item_label"
        private const val CHANNEL_ID = "myra_alarms_timers_channel"
    }
}
