package com.Two.assistant.autoreply

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

object AutoReplyDirection {
    const val INCOMING = "INCOMING"
    const val OUTGOING_AI = "OUTGOING_AI"
    const val OUTGOING_MANUAL = "OUTGOING_MANUAL"
    const val SYSTEM = "SYSTEM"
}

object AutoReplyStatus {
    const val CAPTURED = "CAPTURED"
    const val SENT = "SENT"
    const val SKIPPED = "SKIPPED"
    const val FAILED = "FAILED"
}

@Entity(
    tableName = "auto_reply_rules",
    indices = [
        Index(value = ["platform"]),
        Index(value = ["enabled"])
    ]
)
data class AutoReplyRuleEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val platform: String = SocialPlatform.ALL.id,
    val contactFilter: String = "*",
    val instruction: String = "",
    val tone: String = AutoReplyTone.NATURAL_HINGLISH.id,
    val enabled: Boolean = true,
    val allowGroups: Boolean = false,
    val maxTurnsPerChat: Int = 10,
    val cooldownSec: Int = 3,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "auto_reply_messages",
    indices = [
        Index(value = ["platform"]),
        Index(value = ["senderKey"]),
        Index(value = ["timestamp"]),
        Index(value = ["isRead"])
    ]
)
data class AutoReplyMessageEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val platform: String,
    val senderKey: String,
    val senderName: String,
    val direction: String = AutoReplyDirection.INCOMING,
    val text: String,
    val ruleId: String? = null,
    val status: String = AutoReplyStatus.CAPTURED,
    val timestamp: Long = System.currentTimeMillis(),
    val isRead: Boolean = false
)
