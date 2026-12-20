/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.background

import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.R
import com.example.navigation.MyraIntentRouter
import com.example.navigation.MyraLaunchTab
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

@AndroidEntryPoint
class BackgroundMonitorService : Service() {

    @Inject
    lateinit var preferencesRepository: BackgroundPreferencesRepository

    @Inject
    lateinit var eventMonitor: BackgroundEventMonitor

    @Inject
    lateinit var announcementEngine: AnnouncementEngine

    private val exceptionHandler = CoroutineExceptionHandler { _, throwable ->
        Log.e(TAG, "Uncaught coroutine error in BackgroundMonitorService", throwable)
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO + exceptionHandler)

    @Volatile
    private var receiverRegistered = false

    private val systemEventReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            val pendingResult = goAsync()
            serviceScope.launch {
                try {
                    withTimeoutOrNull(9_000L) {
                        eventMonitor.onBroadcastIntent(intent, awaitSpeech = true)
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Monitor event handling error: ${e.message}")
                } finally {
                    runCatching { pendingResult.finish() }
                }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureNotificationChannel()
        val action = intent?.action
        val fromBoot = action == ACTION_BOOT_RESTORE
        val isPausedAction = action == ACTION_PAUSE_MONITORING || action == ACTION_STOP_MONITORING
        val enteredForeground = startForegroundSafely(
            notification = buildNotification(isPaused = isPausedAction),
            fromBoot = fromBoot
        )

        when (action) {
            ACTION_PAUSE_MONITORING -> {
                if (!enteredForeground) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                serviceScope.launch {
                    preferencesRepository.setPaused(true)
                    unregisterEventReceiver()
                    announcementEngine.releaseResources()
                    eventMonitor.updateServiceStatus(MonitoringServiceStatus.PAUSED)
                    notifyUpdated(buildNotification(isPaused = true))
                }
                return START_NOT_STICKY
            }

            ACTION_RESUME_MONITORING -> {
                if (!enteredForeground) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                serviceScope.launch {
                    preferencesRepository.setMonitoringEnabled(true)
                    preferencesRepository.setPaused(false)
                    syncMonitoringState(fromBoot = false)
                }
                return START_STICKY
            }

            ACTION_STOP_MONITORING -> {
                unregisterEventReceiver()
                announcementEngine.releaseResources()
                eventMonitor.updateServiceStatus(MonitoringServiceStatus.STOPPED)
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_BOOT_RESTORE -> {
                if (!enteredForeground) {
                    eventMonitor.updateServiceStatus(
                        MonitoringServiceStatus.RESTRICTED_BY_OS,
                        errorMessage = "Android restricted foreground service startup on boot."
                    )
                    stopSelf()
                    return START_NOT_STICKY
                }
                serviceScope.launch {
                    syncMonitoringState(fromBoot = true)
                }
                return START_STICKY
            }

            else -> {
                if (!enteredForeground) {
                    eventMonitor.updateServiceStatus(
                        MonitoringServiceStatus.RESTRICTED_BY_OS,
                        errorMessage = "Android restricted foreground service startup in the background. Use MYRA settings or disable battery optimization if desired."
                    )
                    stopSelf()
                    return START_NOT_STICKY
                }
                serviceScope.launch {
                    syncMonitoringState(fromBoot = false)
                }
                return START_STICKY
            }
        }
    }

    override fun onDestroy() {
        unregisterEventReceiver()
        announcementEngine.releaseResources()
        if (eventMonitor.serviceStatus.value != MonitoringServiceStatus.PAUSED) {
            eventMonitor.updateServiceStatus(MonitoringServiceStatus.STOPPED)
        }
        serviceScope.cancel()
        super.onDestroy()
    }

    private suspend fun syncMonitoringState(fromBoot: Boolean) {
        val settings = runCatching { preferencesRepository.getSettingsSnapshot() }
            .getOrDefault(BackgroundMonitoringSettings())

        if (!settings.monitoringEnabled) {
            unregisterEventReceiver()
            announcementEngine.releaseResources()
            eventMonitor.updateServiceStatus(MonitoringServiceStatus.STOPPED)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }

        if (settings.isManuallyPaused) {
            unregisterEventReceiver()
            announcementEngine.releaseResources()
            eventMonitor.updateServiceStatus(MonitoringServiceStatus.PAUSED)
            val pausedNotif = buildNotification(isPaused = true)
            if (startForegroundSafely(pausedNotif, fromBoot = fromBoot)) {
                notifyUpdated(pausedNotif)
            } else {
                stopSelf()
            }
            return
        }

        val activeNotif = buildNotification(isPaused = false)
        val started = startForegroundSafely(activeNotif, fromBoot = fromBoot)
        if (!started) {
            eventMonitor.updateServiceStatus(
                MonitoringServiceStatus.RESTRICTED_BY_OS,
                errorMessage = "Android restricted foreground service startup in the background. Use MYRA settings or disable battery optimization if desired."
            )
            stopSelf()
            return
        }

        eventMonitor.refreshBaseline(forceResetMilestones = false)
        registerEventReceiver()
        eventMonitor.updateServiceStatus(MonitoringServiceStatus.ACTIVE)
        notifyUpdated(activeNotif)
    }

    private fun startForegroundSafely(notification: Notification, fromBoot: Boolean): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val fgsType = if (fromBoot) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                } else {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE or
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                }
                startForeground(NOTIFICATION_ID, notification, fgsType)
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            true
        } catch (e: ForegroundServiceStartNotAllowedException) {
            Log.w(TAG, "Foreground service start disallowed by OS: ${e.message}")
            trySpecialUseOnlyFallback(notification)
        } catch (se: SecurityException) {
            Log.w(TAG, "Foreground service SecurityException: ${se.message}")
            trySpecialUseOnlyFallback(notification)
        } catch (e: Exception) {
            Log.w(TAG, "Unable to enter foreground safely: ${e.message}")
            false
        }
    }

    private fun trySpecialUseOnlyFallback(notification: Notification): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return false
        return try {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
            true
        } catch (e: Exception) {
            Log.w(TAG, "specialUse FGS fallback failed: ${e.message}")
            false
        }
    }

    private fun registerEventReceiver() {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_BATTERY_LOW)
            addAction(Intent.ACTION_BATTERY_OKAY)
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
            addAction(ACTION_USB_STATE)
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(systemEventReceiver, filter, Context.RECEIVER_EXPORTED)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                registerReceiver(systemEventReceiver, filter)
            }
            receiverRegistered = true
        } catch (e: Exception) {
            Log.w(TAG, "Failed to register system event receiver: ${e.message}")
        }
    }

    private fun unregisterEventReceiver() {
        if (!receiverRegistered) return
        runCatching { unregisterReceiver(systemEventReceiver) }
        receiverRegistered = false
    }

    private fun ensureNotificationChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            NOTIFICATION_TITLE,
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = NOTIFICATION_DESCRIPTION
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun notifyUpdated(notification: Notification) {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        runCatching { manager.notify(NOTIFICATION_ID, notification) }
    }

    internal fun buildNotification(isPaused: Boolean): Notification =
        buildPersistentNotification(this, isPaused)

    companion object {
        private const val TAG = "BackgroundMonitorSvc"
        const val CHANNEL_ID = "myra_background_monitor_channel"
        const val NOTIFICATION_ID = 4201
        const val NOTIFICATION_TITLE = "MYRA Background Assistant"
        const val NOTIFICATION_DESCRIPTION = "Battery, USB & Charging Monitoring Active"
        const val NOTIFICATION_PAUSED_DESCRIPTION = "Monitoring Paused · Tap Resume Monitoring to reactivate"

        const val ACTION_START_OR_SYNC = "com.example.background.ACTION_START_OR_SYNC"
        const val ACTION_BOOT_RESTORE = "com.example.background.ACTION_BOOT_RESTORE"
        const val ACTION_PAUSE_MONITORING = "com.example.background.ACTION_PAUSE_MONITORING"
        const val ACTION_RESUME_MONITORING = "com.example.background.ACTION_RESUME_MONITORING"
        const val ACTION_STOP_MONITORING = "com.example.background.ACTION_STOP_MONITORING"
        const val ACTION_USB_STATE = "android.hardware.usb.action.USB_STATE"

        fun buildPersistentNotification(context: Context, isPaused: Boolean): Notification {
            val openPending = PendingIntent.getActivity(
                context,
                100,
                MyraIntentRouter.buildBackgroundMonitorLaunchIntent(context),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val pausePending = PendingIntent.getService(
                context,
                101,
                Intent(context, BackgroundMonitorService::class.java).setAction(ACTION_PAUSE_MONITORING),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val resumePending = PendingIntent.getService(
                context,
                102,
                Intent(context, BackgroundMonitorService::class.java).setAction(ACTION_RESUME_MONITORING),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            return NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_myra_tile)
                .setContentTitle(NOTIFICATION_TITLE)
                .setContentText(if (isPaused) NOTIFICATION_PAUSED_DESCRIPTION else NOTIFICATION_DESCRIPTION)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setCategory(NotificationCompat.CATEGORY_SERVICE)
                .setContentIntent(openPending)
                .addAction(0, "Open MYRA", openPending)
                .addAction(0, "Pause Monitoring", pausePending)
                .addAction(0, "Resume Monitoring", resumePending)
                .build()
        }

        fun startOrSync(context: Context): Boolean {
            val intent = Intent(context, BackgroundMonitorService::class.java)
                .setAction(ACTION_START_OR_SYNC)
            return try {
                ContextCompat.startForegroundService(context, intent)
                true
            } catch (e: Exception) {
                Log.w(TAG, "Unable to start BackgroundMonitorService: ${e.message}")
                false
            }
        }

        fun startFromBoot(context: Context): Boolean {
            val intent = Intent(context, BackgroundMonitorService::class.java)
                .setAction(ACTION_BOOT_RESTORE)
            return try {
                ContextCompat.startForegroundService(context, intent)
                true
            } catch (e: Exception) {
                Log.w(TAG, "Boot start for BackgroundMonitorService failed: ${e.message}")
                false
            }
        }

        fun pause(context: Context) {
            val intent = Intent(context, BackgroundMonitorService::class.java)
                .setAction(ACTION_PAUSE_MONITORING)
            runCatching { ContextCompat.startForegroundService(context, intent) }
        }

        fun resume(context: Context) {
            val intent = Intent(context, BackgroundMonitorService::class.java)
                .setAction(ACTION_RESUME_MONITORING)
            runCatching { ContextCompat.startForegroundService(context, intent) }
        }

        fun stop(context: Context) {
            runCatching {
                context.stopService(Intent(context, BackgroundMonitorService::class.java))
            }
        }
    }
}
