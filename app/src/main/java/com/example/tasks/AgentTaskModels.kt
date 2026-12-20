package com.example.tasks

import kotlinx.serialization.Serializable

enum class AgentItemType {
    TASK,
    NOTE
}

@Serializable
data class AgentPersonalItem(
    val id: String,
    val type: AgentItemType,
    val title: String,
    val details: String = "",
    val completed: Boolean = false,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis()
)
