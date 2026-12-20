package com.example.automation

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.Manifest
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.example.MainActivity
import com.example.R
import com.example.device.DeviceCommandEngine
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AutomationEngine @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: AutomationRepository,
    private val deviceCommandEngine: DeviceCommandEngine
) {
    private val exceptionHandler = CoroutineExceptionHandler { _, throwable ->
        Log.e(TAG, "Automation coroutine error", throwable)
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + exceptionHandler)

    private val _voiceAnnouncements = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val voiceAnnouncements: SharedFlow<String> = _voiceAnnouncements.asSharedFlow()

    @Volatile
    private var monitorsRegistered = false

    @Volatile
    private var lastChargingState: Boolean? = null

    @Volatile
    private var lastBatteryPct: Int? = null

    fun startMonitoring() {
        if (monitorsRegistered) return
        monitorsRegistered = true

        registerBatteryAndPowerReceiver()
        registerBluetoothReceiver()
        registerNetworkMonitor()

        scope.launch {
            rescheduleScheduledRules()
        }
    }

    suspend fun createRule(
        name: String,
        triggerType: AutomationTriggerType,
        thresholdPercent: Int? = null,
        triggerHour: Int? = null,
        triggerMinute: Int? = null,
        actionType: AutomationActionType,
        actionPayload: String = ""
    ): AutomationRule {
        val rule = AutomationRule(
            id = "auto_${UUID.randomUUID().toString().take(8)}",
            name = name.trim().ifEmpty { "${triggerType.label} -> ${actionType.label}" }.take(120),
            triggerType = triggerType,
            thresholdPercent = thresholdPercent?.coerceIn(5, 100),
            triggerHour = triggerHour?.coerceIn(0, 23),
            triggerMinute = triggerMinute?.coerceIn(0, 59),
            actionType = actionType,
            actionPayload = actionPayload.trim().take(200),
            enabled = true
        )
        repository.upsert(rule)
        if (rule.triggerType == AutomationTriggerType.SCHEDULED_TIME) {
            scheduleDailyWork(rule)
        }
        return rule
    }

    suspend fun listRules(): List<AutomationRule> = repository.getAll()

    suspend fun deleteRule(idOrQuery: String): AutomationRule? {
        val removed = repository.deleteByIdOrQuery(idOrQuery)
        if (removed != null && removed.triggerType == AutomationTriggerType.SCHEDULED_TIME) {
            WorkManager.getInstance(context).cancelUniqueWork(workName(removed.id))
        }
        return removed
    }

    suspend fun setRuleEnabled(idOrQuery: String, enabled: Boolean): AutomationRule? {
        val clean = idOrQuery.trim().lowercase()
        val match = repository.getAll().firstOrNull {
            it.id.lowercase() == clean || it.name.lowercase().contains(clean)
        } ?: return null
        val updated = match.copy(enabled = enabled)
        repository.upsert(updated)
        if (updated.triggerType == AutomationTriggerType.SCHEDULED_TIME) {
            if (enabled) scheduleDailyWork(updated)
            else WorkManager.getInstance(context).cancelUniqueWork(workName(updated.id))
        }
        return updated
    }

    suspend fun rescheduleScheduledRules() {
        repository.getEnabled()
            .filter { it.triggerType == AutomationTriggerType.SCHEDULED_TIME }
            .forEach { scheduleDailyWork(it) }
    }

    suspend fun onScheduledRuleFired(ruleId: String) {
        val rule = repository.getEnabled().firstOrNull { it.id == ruleId } ?: return
        executeRuleWithCooldown(rule)
    }

    suspend fun onReminderFired(reminderTitle: String) {
        repository.getEnabled()
            .filter { it.triggerType == AutomationTriggerType.REMINDER_EVENT }
            .forEach { rule ->
                executeRuleWithCooldown(rule, extraContext = reminderTitle)
            }
    }

    fun emitExternalVoiceAlert(message: String) {
        if (message.isNotBlank()) {
            _voiceAnnouncements.tryEmit(message)
        }
    }

    fun syncBatteryMonitorSchedule(enabled: Boolean) {
        if (enabled) {
            com.example.notifications.BatteryMonitorWorker.schedulePeriodic(context)
        } else {
            com.example.notifications.BatteryMonitorWorker.cancelPeriodic(context)
        }
    }

    private fun scheduleDailyWork(rule: AutomationRule) {
        val hour = rule.triggerHour ?: 7
        val minute = rule.triggerMinute ?: 0
        val now = Calendar.getInstance()
        val target = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (!after(now)) {
                add(Calendar.DAY_OF_YEAR, 1)
            }
        }
        val initialDelayMs = (target.timeInMillis - now.timeInMillis).coerceAtLeast(1_000L)
        val request = PeriodicWorkRequestBuilder<DailyAutomationWorker>(24, TimeUnit.HOURS)
            .setInitialDelay(initialDelayMs, TimeUnit.MILLISECONDS)
            .setInputData(workDataOf(DailyAutomationWorker.KEY_RULE_ID to rule.id))
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            workName(rule.id),
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }

    private fun registerBatteryAndPowerReceiver() {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(Intent.ACTION_BATTERY_CHANGED)
        }
        try {
            ContextCompat.registerReceiver(
                context,
                object : BroadcastReceiver() {
                    override fun onReceive(ctx: Context, intent: Intent) {
                        when (intent.action) {
                            Intent.ACTION_POWER_CONNECTED -> {
                                if (lastChargingState != true) {
                                    lastChargingState = true
                                    scope.launch { triggerByType(AutomationTriggerType.CHARGING_CONNECTED) }
                                }
                            }
                            Intent.ACTION_POWER_DISCONNECTED -> {
                                if (lastChargingState != false) {
                                    lastChargingState = false
                                    scope.launch { triggerByType(AutomationTriggerType.CHARGING_DISCONNECTED) }
                                }
                            }
                            Intent.ACTION_BATTERY_CHANGED -> {
                                val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                                val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
                                if (level >= 0 && scale > 0) {
                                    val pct = (level * 100) / scale
                                    if (pct != lastBatteryPct) {
                                        lastBatteryPct = pct
                                        scope.launch { evaluateBatteryThresholds(pct) }
                                    }
                                }
                            }
                        }
                    }
                },
                filter,
                ContextCompat.RECEIVER_EXPORTED
            )
        } catch (e: Exception) {
            Log.w(TAG, "Unable to register battery receiver: ${e.message}")
        }
    }

    private fun registerBluetoothReceiver() {
        val filter = IntentFilter(BluetoothAdapter.ACTION_CONNECTION_STATE_CHANGED)
        try {
            ContextCompat.registerReceiver(
                context,
                object : BroadcastReceiver() {
                    override fun onReceive(ctx: Context, intent: Intent) {
                        val state = intent.getIntExtra(BluetoothAdapter.EXTRA_CONNECTION_STATE, -1)
                        if (state == BluetoothAdapter.STATE_CONNECTED) {
                            scope.launch { triggerByType(AutomationTriggerType.BLUETOOTH_CONNECTED) }
                        } else if (state == BluetoothAdapter.STATE_DISCONNECTED) {
                            scope.launch { triggerByType(AutomationTriggerType.BLUETOOTH_DISCONNECTED) }
                        }
                    }
                },
                filter,
                ContextCompat.RECEIVER_EXPORTED
            )
        } catch (e: Exception) {
            Log.w(TAG, "Unable to register Bluetooth receiver: ${e.message}")
        }
    }

    private fun registerNetworkMonitor() {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        try {
            val req = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            cm.registerNetworkCallback(req, object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    val caps = cm.getNetworkCapabilities(network)
                    if (caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true) {
                        scope.launch { triggerByType(AutomationTriggerType.WIFI_CONNECTED) }
                    }
                }

                override fun onLost(network: Network) {
                    scope.launch { triggerByType(AutomationTriggerType.NETWORK_OFFLINE) }
                }
            })
        } catch (e: Exception) {
            Log.w(TAG, "Unable to register automation NetworkCallback: ${e.message}")
        }
    }

    private suspend fun triggerByType(type: AutomationTriggerType) {
        repository.getEnabled()
            .filter { it.triggerType == type }
            .forEach { executeRuleWithCooldown(it) }
    }

    private suspend fun evaluateBatteryThresholds(pct: Int) {
        repository.getEnabled().forEach { rule ->
            when (rule.triggerType) {
                AutomationTriggerType.BATTERY_LOW -> {
                    val threshold = rule.thresholdPercent ?: 20
                    if (pct <= threshold) executeRuleWithCooldown(rule, extraContext = "$pct%")
                }
                AutomationTriggerType.BATTERY_HIGH -> {
                    val threshold = rule.thresholdPercent ?: 90
                    if (pct >= threshold) executeRuleWithCooldown(rule, extraContext = "$pct%")
                }
                else -> Unit
            }
        }
    }

    private suspend fun executeRuleWithCooldown(rule: AutomationRule, extraContext: String? = null) {
        val now = System.currentTimeMillis()
        if (now - rule.lastFiredMillis < COOLDOWN_MS) return
        repository.upsert(rule.copy(lastFiredMillis = now))

        val message = when (rule.actionType) {
            AutomationActionType.SAY_DATE_TIME_SUMMARY -> {
                val formatted = SimpleDateFormat("EEEE, MMMM d, yyyy 'at' h:mm a", Locale.getDefault())
                    .format(Date(now))
                "Today is $formatted."
            }
            AutomationActionType.TOGGLE_FLASHLIGHT -> {
                val enable = rule.actionPayload.lowercase().let {
                    it.contains("on") || it.contains("enable") || it == "true"
                }
                val res = deviceCommandEngine.setFlashlight(enable)
                res.message
            }
            AutomationActionType.OPEN_APP -> {
                val res = deviceCommandEngine.openApp(rule.actionPayload)
                res.message
            }
            AutomationActionType.SET_VOLUME -> {
                val pct = rule.actionPayload.filter { it.isDigit() }.toIntOrNull() ?: 50
                val res = deviceCommandEngine.setVolume("media", pct)
                res.message
            }
            AutomationActionType.ANNOUNCE_OR_NOTIFY -> {
                val base = rule.actionPayload.ifBlank { rule.name }
                if (extraContext.isNullOrBlank()) base else "$base ($extraContext)"
            }
        }

        _voiceAnnouncements.tryEmit(message)
        showAutomationNotification(rule, message)
    }

    private fun showAutomationNotification(rule: AutomationRule, message: String) {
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
            "MYRA Automations",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Notifications from MYRA voice-configured event automations"
        }
        manager.createNotificationChannel(channel)

        val openIntent = PendingIntent.getActivity(
            context,
            rule.id.hashCode(),
            Intent(context, MainActivity::class.java).addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            ),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notif = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_myra_tile)
            .setContentTitle("MYRA · ${rule.name}")
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setAutoCancel(true)
            .setContentIntent(openIntent)
            .build()
        runCatching { manager.notify(rule.id.hashCode(), notif) }
    }

    private fun workName(ruleId: String): String = "myra_daily_auto_$ruleId"

    companion object {
        private const val TAG = "AutomationEngine"
        private const val CHANNEL_ID = "myra_automations_channel"
        private const val COOLDOWN_MS = 60_000L
    }
}
