package com.example.reminders

import kotlinx.serialization.Serializable

@Serializable
enum class ReminderRecurrence(val label: String) {
    ONCE("Once"),
    DAILY("Daily"),
    WEEKLY("Weekly"),
    MONTHLY("Monthly")
}

@Serializable
data class ReminderItem(
    val id: String,
    val title: String,
    val triggerAtMillis: Long,
    val recurrence: ReminderRecurrence = ReminderRecurrence.ONCE,
    val active: Boolean = true,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val lastTriggeredMillis: Long? = null
)
