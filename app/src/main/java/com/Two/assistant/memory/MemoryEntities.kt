package com.Two.assistant.memory

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.util.UUID

@Entity(tableName = "messages")
data class MessageEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val sessionId: String,
    val role: String, // "user", "assistant", "tool"
    val text: String,
    val channel: String = "chat", // "chat" or "voice"
    val timestamp: Long = System.currentTimeMillis()
)

@Entity(tableName = "sessions")
data class SessionEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val summary: String? = null,
    val startedAt: Long = System.currentTimeMillis(),
    val endedAt: Long? = null
)

@Entity(tableName = "facts")
data class FactEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val type: String = "general", // "preference", "identity", "relationship", "routine"
    val text: String,
    val importance: Int = 3, // 1 to 5
    val isPinned: Boolean = false,
    val sensitivity: String = "normal", // "normal", "sensitive"
    val supersededBy: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "people")
data class PersonEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val name: String,
    val relation: String? = null,
    val notes: String? = null,
    val contactLink: String? = null
)

@Entity(tableName = "aliases")
data class AliasEntity(
    @PrimaryKey val alias: String, // e.g., "bhai", "mom", "sanu"
    val targetNumber: String,
    val contactName: String
)

@Entity(tableName = "task_history")
data class TaskHistoryEntity(
    @PrimaryKey val taskId: String,
    val action: String,
    val target: String?,
    val status: String,
    val detail: String,
    val timestamp: Long = System.currentTimeMillis()
)
