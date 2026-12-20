package com.example.alarms

import kotlinx.serialization.Serializable

@Serializable
enum class AlarmTimerKind {
    ALARM,
    TIMER
}

@Serializable
data class AlarmTimerItem(
    val id: String,
    val kind: AlarmTimerKind,
    val label: String,
    val triggerAtMillis: Long,
    val durationMillis: Long = 0L,
    val hour: Int? = null,
    val minute: Int? = null,
    val repeatingDaily: Boolean = false,
    val active: Boolean = true,
    val createdAtMillis: Long = System.currentTimeMillis()
)
