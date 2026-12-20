package com.example.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.example.R
import com.example.alarms.AlarmTimerKind
import com.example.alarms.AlarmTimerRepository
import com.example.navigation.MyraIntentRouter
import com.example.navigation.MyraLaunchTab
import com.example.reminders.ReminderRepository
import com.example.tasks.AgentTaskRepository
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@EntryPoint
@InstallIn(SingletonComponent::class)
interface MyraWidgetEntryPoint {
    fun agentTaskRepository(): AgentTaskRepository
    fun reminderRepository(): ReminderRepository
    fun alarmTimerRepository(): AlarmTimerRepository
}

class MyraAgentWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        if (appWidgetIds.isEmpty()) return
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val (digestLine, agendaPreview) = loadAgentDigest(context)
                appWidgetIds.forEach { widgetId ->
                    val views = buildRemoteViews(context, digestLine, agendaPreview)
                    appWidgetManager.updateAppWidget(widgetId, views)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    private suspend fun loadAgentDigest(context: Context): Pair<String, String> {
        return try {
            val ep = EntryPointAccessors.fromApplication(
                context.applicationContext,
                MyraWidgetEntryPoint::class.java
            )
            val tasks = ep.agentTaskRepository().getPendingTasks()
            val reminders = ep.reminderRepository().getActive()
            val alarms = ep.alarmTimerRepository().getActive()

            val digestLine = formatDigestLine(tasks.size, reminders.size, alarms.size)
            val fmt = SimpleDateFormat("h:mm a", Locale.getDefault())
            val nextReminder = reminders.firstOrNull()
            val nextAlarm = alarms.firstOrNull()
            val nextLabel = when {
                nextReminder != null && (nextAlarm == null || nextReminder.triggerAtMillis <= nextAlarm.triggerAtMillis) ->
                    "Next reminder: ${nextReminder.title} (${fmt.format(Date(nextReminder.triggerAtMillis))})"
                nextAlarm != null ->
                    "Next ${if (nextAlarm.kind == AlarmTimerKind.TIMER) "timer" else "alarm"}: ${nextAlarm.label.ifBlank { "Alert" }} (${fmt.format(Date(nextAlarm.triggerAtMillis))})"
                tasks.isNotEmpty() ->
                    "Top task: ${tasks.first().title}"
                else -> null
            }
            digestLine to formatAgendaPreview(nextLabel)
        } catch (_: Exception) {
            formatDigestLine(0, 0, 0) to formatAgendaPreview(null)
        }
    }

    private fun buildRemoteViews(
        context: Context,
        digestLine: String,
        agendaPreview: String
    ): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_myra_agent)
        views.setTextViewText(R.id.widget_digest, digestLine)
        views.setTextViewText(R.id.widget_agenda, agendaPreview)

        val speakPending = PendingIntent.getActivity(
            context,
            REQ_WIDGET_VOICE,
            MyraIntentRouter.buildLaunchIntent(context, MyraLaunchTab.VOICE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val chatPending = PendingIntent.getActivity(
            context,
            REQ_WIDGET_CHAT,
            MyraIntentRouter.buildLaunchIntent(context, MyraLaunchTab.CHAT),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        views.setOnClickPendingIntent(R.id.widget_root, speakPending)
        views.setOnClickPendingIntent(R.id.widget_btn_speak, speakPending)
        views.setOnClickPendingIntent(R.id.widget_btn_chat, chatPending)
        return views
    }

    companion object {
        private const val REQ_WIDGET_VOICE = 7101
        private const val REQ_WIDGET_CHAT = 7102

        fun formatDigestLine(tasksCount: Int, remindersCount: Int, alarmsCount: Int): String {
            val taskWord = if (tasksCount == 1) "Task" else "Tasks"
            val remWord = if (remindersCount == 1) "Reminder" else "Reminders"
            val alarmWord = if (alarmsCount == 1) "Alarm" else "Alarms"
            return "$tasksCount $taskWord · $remindersCount $remWord · $alarmsCount $alarmWord"
        }

        fun formatAgendaPreview(nextLabel: String?): String =
            nextLabel?.takeIf { it.isNotBlank() } ?: "Tap Speak for voice commands or daily briefing"

        fun requestRefresh(context: Context) {
            try {
                val manager = AppWidgetManager.getInstance(context) ?: return
                val component = ComponentName(context, MyraAgentWidgetProvider::class.java)
                val ids = manager.getAppWidgetIds(component)
                if (ids.isEmpty()) return
                val intent = Intent(context, MyraAgentWidgetProvider::class.java).apply {
                    action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
                    putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
                }
                context.sendBroadcast(intent)
            } catch (_: Exception) {
            }
        }
    }
}
