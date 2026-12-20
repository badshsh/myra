package com.example.automation

import kotlinx.serialization.Serializable

@Serializable
enum class AutomationTriggerType(val label: String) {
    CHARGING_CONNECTED("Charger Connected"),
    CHARGING_DISCONNECTED("Charger Disconnected"),
    BATTERY_LOW("Battery Low"),
    BATTERY_HIGH("Battery High"),
    BLUETOOTH_CONNECTED("Bluetooth Connected"),
    BLUETOOTH_DISCONNECTED("Bluetooth Disconnected"),
    WIFI_CONNECTED("Wi-Fi Connected"),
    NETWORK_OFFLINE("Network Offline"),
    SCHEDULED_TIME("Daily Scheduled Time"),
    REMINDER_EVENT("Reminder Triggered")
}

@Serializable
enum class AutomationActionType(val label: String) {
    ANNOUNCE_OR_NOTIFY("Announce or Notify"),
    TOGGLE_FLASHLIGHT("Control Flashlight"),
    OPEN_APP("Open App"),
    SET_VOLUME("Set Volume"),
    SAY_DATE_TIME_SUMMARY("Announce Today's Date & Time")
}

@Serializable
data class AutomationRule(
    val id: String,
    val name: String,
    val triggerType: AutomationTriggerType,
    val thresholdPercent: Int? = null,
    val triggerHour: Int? = null,
    val triggerMinute: Int? = null,
    val actionType: AutomationActionType,
    val actionPayload: String = "",
    val enabled: Boolean = true,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val lastFiredMillis: Long = 0L
)
