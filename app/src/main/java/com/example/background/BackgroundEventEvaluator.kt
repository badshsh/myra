/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.background

import android.content.Intent
import android.hardware.usb.UsbManager
import android.os.BatteryManager

enum class SystemEventTriggerKind {
    BASELINE_SYNC,
    BATTERY_CHANGED,
    POWER_CONNECTED,
    POWER_DISCONNECTED,
    BATTERY_LOW,
    BATTERY_OKAY,
    USB_STATE,
    USB_DEVICE_ATTACHED,
    USB_DEVICE_DETACHED
}

data class EventEvaluationResult(
    val detectedEvents: List<BackgroundEventType>,
    val updatedSnapshot: SystemPowerSnapshot,
    val updatedMilestones: Set<Int>
)

object BackgroundEventEvaluator {

    private val MILESTONES = listOf(5, 10, 20, 30, 40, 50, 60, 70, 80, 90, 100)
    private const val MILESTONE_HYSTERESIS_PERCENT = 3
    private const val LOW_BATTERY_PERCENT = 15

    fun extractBatterySnapshot(
        intent: Intent,
        previous: SystemPowerSnapshot
    ): SystemPowerSnapshot {
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        val pct = if (level >= 0) ((level * 100) / scale).coerceIn(0, 100) else previous.batteryPercent

        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val pluggedRaw = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1)

        val plugType = when {
            pluggedRaw < 0 -> previous.plugType
            pluggedRaw == 0 -> PlugType.NONE
            (pluggedRaw and BatteryManager.BATTERY_PLUGGED_WIRELESS) != 0 -> PlugType.WIRELESS
            (pluggedRaw and BatteryManager.BATTERY_PLUGGED_AC) != 0 -> PlugType.AC
            (pluggedRaw and BatteryManager.BATTERY_PLUGGED_USB) != 0 -> PlugType.USB
            (pluggedRaw and BatteryManager.BATTERY_PLUGGED_DOCK) != 0 -> PlugType.DOCK
            else -> previous.plugType
        }

        val isCharging = when (status) {
            BatteryManager.BATTERY_STATUS_CHARGING -> true
            BatteryManager.BATTERY_STATUS_DISCHARGING,
            BatteryManager.BATTERY_STATUS_NOT_CHARGING,
            BatteryManager.BATTERY_STATUS_FULL -> false
            else -> previous.isCharging
        }
        val isFull = status == BatteryManager.BATTERY_STATUS_FULL
        val isLowFlag = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
            intent.getBooleanExtra(BatteryManager.EXTRA_BATTERY_LOW, false)
        } else {
            false
        }
        val derivedLow = isLowFlag || (pct in 0..LOW_BATTERY_PERCENT && !isCharging && plugType == PlugType.NONE)

        val isFast = if (
            (plugType == PlugType.AC || plugType == PlugType.WIRELESS || plugType == PlugType.USB) &&
            (isCharging || status == BatteryManager.BATTERY_STATUS_CHARGING)
        ) {
            detectFastCharging(intent)
        } else {
            false
        }

        val usbConnectedFromBattery = when {
            plugType == PlugType.USB -> true
            pluggedRaw == 0 || plugType == PlugType.AC || plugType == PlugType.WIRELESS -> false
            else -> previous.isUsbDataConnected
        }

        return previous.copy(
            batteryPercent = pct,
            isCharging = isCharging,
            isBatteryFull = isFull,
            isBatteryLow = derivedLow,
            plugType = plugType,
            isFastCharging = isFast,
            isUsbDataConnected = usbConnectedFromBattery
        )
    }

    fun detectFastCharging(intent: Intent): Boolean {
        val rawCurrent = intent.getIntExtra("max_charging_current", -1)
        val rawVoltage = intent.getIntExtra("max_charging_voltage", -1)
        if (rawCurrent > 0 && rawVoltage > 0) {
            // Android BatteryManager documents microamperes & microvolts, though some OEMs pass mA / mV
            val amps = if (rawCurrent > 20_000) rawCurrent / 1_000_000.0 else rawCurrent / 1_000.0
            val volts = if (rawVoltage > 20_000) rawVoltage / 1_000_000.0 else rawVoltage / 1_000.0
            val watts = amps * volts
            if (watts >= 15.0) return true
        }
        val chargeType = intent.getIntExtra("charge_type", -1)
        if (chargeType >= 2) return true
        val fastChargeStatus = intent.getIntExtra("fast_charge_status", 0)
        if (fastChargeStatus > 0) return true
        return intent.getBooleanExtra("hv_charger", false) ||
            intent.getBooleanExtra("dash_charger", false) ||
            intent.getBooleanExtra("warp_charger", false) ||
            intent.getBooleanExtra("supervooc", false)
    }

    fun extractUsbStateSnapshot(
        intent: Intent,
        previous: SystemPowerSnapshot
    ): SystemPowerSnapshot {
        val connected = intent.getBooleanExtra("connected", previous.isUsbDataConnected)
        val hostConnected = intent.getBooleanExtra("host_connected", previous.isUsbHostOtgConnected)
        return previous.copy(
            isUsbDataConnected = connected,
            isUsbHostOtgConnected = hostConnected
        )
    }

    fun evaluate(
        previous: SystemPowerSnapshot?,
        current: SystemPowerSnapshot,
        triggerKind: SystemEventTriggerKind,
        settings: BackgroundMonitoringSettings,
        announcedMilestones: Set<Int>
    ): EventEvaluationResult {
        if (previous == null || triggerKind == SystemEventTriggerKind.BASELINE_SYNC) {
            val initialMilestones = if (current.batteryPercent in MILESTONES) {
                announcedMilestones + current.batteryPercent
            } else {
                announcedMilestones
            }
            return EventEvaluationResult(
                detectedEvents = emptyList(),
                updatedSnapshot = current,
                updatedMilestones = initialMilestones
            )
        }

        val events = mutableListOf<BackgroundEventType>()
        val nextMilestones = announcedMilestones.toMutableSet()

        // Clear battery milestone locks once charge moves outside +/- hysteresis band
        if (current.batteryPercent >= 0) {
            nextMilestones.removeAll { milestone ->
                kotlin.math.abs(current.batteryPercent - milestone) >= MILESTONE_HYSTERESIS_PERCENT
            }
        }

        if (!settings.monitoringEnabled || settings.isManuallyPaused) {
            return EventEvaluationResult(
                detectedEvents = emptyList(),
                updatedSnapshot = current,
                updatedMilestones = nextMilestones
            )
        }

        // 1. Charging events (strict transition deduplication)
        if (settings.chargingMonitoringEnabled) {
            val plugTransitionConnected =
                (!previous.isPluggedIn && current.isPluggedIn) ||
                    (triggerKind == SystemEventTriggerKind.POWER_CONNECTED && !previous.isPluggedIn)
            val plugTransitionDisconnected =
                (previous.isPluggedIn && !current.isPluggedIn) ||
                    (triggerKind == SystemEventTriggerKind.POWER_DISCONNECTED &&
                        (previous.isPluggedIn || previous.isCharging))

            if (plugTransitionConnected) {
                if (current.plugType == PlugType.WIRELESS) {
                    events += BackgroundEventType.WIRELESS_CHARGING
                } else {
                    events += BackgroundEventType.CHARGER_CONNECTED
                }
            } else if (plugTransitionDisconnected) {
                events += BackgroundEventType.CHARGER_DISCONNECTED
            } else {
                if (previous.plugType != PlugType.WIRELESS && current.plugType == PlugType.WIRELESS) {
                    events += BackgroundEventType.WIRELESS_CHARGING
                }
            }

            if (!previous.isFastCharging && current.isFastCharging && current.isCharging) {
                events += BackgroundEventType.FAST_CHARGING
            }

            // Emit CHARGING_STARTED when charging begins on an already-plugged adapter (resumed charging)
            if (previous.isPluggedIn && !previous.isCharging && current.isCharging && !plugTransitionConnected) {
                events += BackgroundEventType.CHARGING_STARTED
            }
            // Emit CHARGING_STOPPED when charging pauses/stops while still plugged in and not full
            if (previous.isCharging && !current.isCharging && current.isPluggedIn && !current.isBatteryFull && !plugTransitionDisconnected) {
                events += BackgroundEventType.CHARGING_STOPPED
            }
        }

        // 2. USB & OTG events
        if (settings.usbMonitoringEnabled) {
            if (!previous.isUsbDataConnected && current.isUsbDataConnected) {
                events += BackgroundEventType.USB_CONNECTED
            } else if (previous.isUsbDataConnected && !current.isUsbDataConnected) {
                events += BackgroundEventType.USB_DISCONNECTED
            }

            if (!previous.isUsbHostOtgConnected && current.isUsbHostOtgConnected) {
                events += BackgroundEventType.USB_OTG_CONNECTED
            } else if (previous.isUsbHostOtgConnected && !current.isUsbHostOtgConnected) {
                events += BackgroundEventType.USB_OTG_DISCONNECTED
            }

            if (triggerKind == SystemEventTriggerKind.USB_DEVICE_ATTACHED ||
                current.attachedUsbDeviceCount > previous.attachedUsbDeviceCount
            ) {
                events += BackgroundEventType.USB_DEVICE_ATTACHED
            } else if (triggerKind == SystemEventTriggerKind.USB_DEVICE_DETACHED ||
                current.attachedUsbDeviceCount < previous.attachedUsbDeviceCount
            ) {
                events += BackgroundEventType.USB_DEVICE_DETACHED
            }
        }

        // 3. Battery events
        if (settings.batteryMonitoringEnabled && current.batteryPercent >= 0) {
            val prevPct = previous.batteryPercent
            val currPct = current.batteryPercent

            // Full charge priority over 100% milestone to avoid back-to-back duplicate alerts
            val transitionedFull = !previous.isBatteryFull && current.isBatteryFull
            if (transitionedFull) {
                events += BackgroundEventType.BATTERY_FULL
                nextMilestones += 100
            }

            if ((!previous.isBatteryLow && current.isBatteryLow) ||
                (triggerKind == SystemEventTriggerKind.BATTERY_LOW && !previous.isBatteryLow)
            ) {
                events += BackgroundEventType.BATTERY_LOW
            }

            if (prevPct >= 0 && prevPct != currPct) {
                val delta = kotlin.math.abs(currPct - prevPct)
                val crossedMilestones = if (delta <= 5) {
                    val range = if (currPct > prevPct) (prevPct + 1)..currPct else currPct until prevPct
                    MILESTONES.filter { it in range && it !in nextMilestones }
                } else {
                    if (currPct in MILESTONES && currPct !in nextMilestones) listOf(currPct) else emptyList()
                }
                for (milestone in crossedMilestones) {
                    if (milestone == 100 && (transitionedFull || current.isBatteryFull)) {
                        nextMilestones += 100
                        continue
                    }
                    BackgroundEventType.batteryMilestoneMap[milestone]?.let { milestoneEvent ->
                        events += milestoneEvent
                        nextMilestones += milestone
                    }
                }
            }
        }

        return EventEvaluationResult(
            detectedEvents = events.distinct(),
            updatedSnapshot = current,
            updatedMilestones = nextMilestones
        )
    }

    fun shouldSpeakAnnouncement(
        settings: BackgroundMonitoringSettings,
        isScreenInteractive: Boolean,
        isDeviceLocked: Boolean,
        isVoiceLiveActive: Boolean
    ): Pair<Boolean, String> {
        if (!settings.monitoringEnabled || settings.isManuallyPaused) {
            return false to "Monitoring paused or disabled"
        }
        if (!settings.backgroundVoiceEnabled) {
            return false to "Background voice muted in settings"
        }
        if (isVoiceLiveActive) {
            return false to "Deferred while Live Voice session is active"
        }
        if (!isScreenInteractive && !settings.speakWhenScreenOff) {
            return false to "Skipped (Speak when screen is off is disabled)"
        }
        if (isDeviceLocked && !settings.speakWhenPhoneLocked) {
            return false to "Skipped (Speak when phone is locked is disabled)"
        }
        return true to "Announced"
    }

    fun isUsbAction(action: String?): Boolean = when (action) {
        UsbManager.ACTION_USB_DEVICE_ATTACHED,
        UsbManager.ACTION_USB_DEVICE_DETACHED,
        "android.hardware.usb.action.USB_STATE" -> true
        else -> false
    }
}
