/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.background

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.hardware.usb.UsbManager
import android.util.Log
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

@EntryPoint
@InstallIn(SingletonComponent::class)
interface PowerAndUsbReceiverEntryPoint {
    fun backgroundPreferencesRepository(): BackgroundPreferencesRepository
    fun backgroundEventMonitor(): BackgroundEventMonitor
}

/**
 * Manifest-registered receiver for exempt system power, low-battery, and USB events so
 * MYRA can respond and announce even when the UI is exited or after process wakeup.
 */
class PowerAndUsbBroadcastReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action !in SUPPORTED_ACTIONS) return

        val pendingResult = goAsync()
        val handler = CoroutineExceptionHandler { _, throwable ->
            Log.w(TAG, "Uncaught error in PowerAndUsbBroadcastReceiver: ${throwable.message}")
        }
        CoroutineScope(SupervisorJob() + Dispatchers.IO + handler).launch {
            try {
                withTimeoutOrNull(8_500L) {
                    val ep = EntryPointAccessors.fromApplication(
                        context.applicationContext,
                        PowerAndUsbReceiverEntryPoint::class.java
                    )
                    val settings = runCatching {
                        ep.backgroundPreferencesRepository().getSettingsSnapshot()
                    }.getOrNull()

                    if (settings?.monitoringEnabled == true && !settings.isManuallyPaused) {
                        val monitor = ep.backgroundEventMonitor()
                        monitor.onBroadcastIntent(intent, awaitSpeech = true)

                        // Gently ensure persistent monitor stays alive when Android allows background FGS
                        if (monitor.serviceStatus.value != MonitoringServiceStatus.ACTIVE) {
                            val started = BackgroundMonitorService.startOrSync(context.applicationContext)
                            if (!started && monitor.serviceStatus.value == MonitoringServiceStatus.STOPPED) {
                                monitor.updateServiceStatus(
                                    MonitoringServiceStatus.RESTRICTED_BY_OS,
                                    errorMessage = "Android background restriction prevented service auto-start on broadcast."
                                )
                            }
                            // Catch delayed USB-PD / OEM fast-charge negotiation right after plug-in
                            if (action == Intent.ACTION_POWER_CONNECTED &&
                                settings.chargingMonitoringEnabled &&
                                !monitor.powerSnapshot.value.isFastCharging
                            ) {
                                delay(700L)
                                monitor.checkPeriodicBatteryFallback(awaitSpeech = true)
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Error handling broadcast $action: ${e.message}")
            } finally {
                runCatching { pendingResult.finish() }
            }
        }
    }

    companion object {
        private const val TAG = "PowerUsbReceiver"
        val SUPPORTED_ACTIONS = setOf(
            Intent.ACTION_POWER_CONNECTED,
            Intent.ACTION_POWER_DISCONNECTED,
            Intent.ACTION_BATTERY_LOW,
            Intent.ACTION_BATTERY_OKAY,
            UsbManager.ACTION_USB_DEVICE_ATTACHED,
            UsbManager.ACTION_USB_DEVICE_DETACHED
        )
    }
}
