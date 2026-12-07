package com.Two.assistant.call

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Fts4
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

object CallDirection {
    const val IN = "IN"
    const val OUT = "OUT"
}

object CallHandledBy {
    const val BOSS = "BOSS"
    const val TWO_AI = "TWO_AI"
    const val BLOCKED = "BLOCKED"
    const val MISSED = "MISSED"
}

object CallUrgency {
    const val LOW = "LOW"
    const val NORMAL = "NORMAL"
    const val URGENT = "URGENT"
}

object CallSpeaker {
    const val CALLER = "CALLER"
    const val TWO = "TWO"
    const val SYSTEM = "SYSTEM"
}

object CallNoteType {
    const val MESSAGE = "MESSAGE"
    const val TASK = "TASK"
    const val REMINDER = "REMINDER"
}

@Entity(
    tableName = "call_sessions",
    indices = [
        Index(value = ["startedAt"]),
        Index(value = ["number"]),
        Index(value = ["handledBy"]),
        Index(value = ["urgency"])
    ]
)
data class CallSessionEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val direction: String = CallDirection.IN,
    val number: String,
    val contactName: String? = null,
    val startedAt: Long = System.currentTimeMillis(),
    val endedAt: Long? = null,
    val handledBy: String = CallHandledBy.TWO_AI,
    val urgency: String = CallUrgency.NORMAL,
    val summary: String = "",
    val spamScore: Int = 0,
    val spamReason: String? = null
)

@Fts4(contentEntity = CallSessionEntity::class)
@Entity(tableName = "call_sessions_fts")
data class CallSessionFts(
    val number: String,
    val contactName: String?,
    val summary: String
)

@Entity(
    tableName = "call_turns",
    foreignKeys = [
        ForeignKey(
            entity = CallSessionEntity::class,
            parentColumns = ["id"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["sessionId"]), Index(value = ["ts"])]
)
data class CallTurnEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    @ColumnInfo(name = "sessionId") val sessionId: String,
    val ts: Long = System.currentTimeMillis(),
    val speaker: String = CallSpeaker.CALLER,
    val text: String,
    val mood: String = "neutral"
)

@Entity(
    tableName = "call_notes",
    foreignKeys = [
        ForeignKey(
            entity = CallSessionEntity::class,
            parentColumns = ["id"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["sessionId"]), Index(value = ["isRead"])]
)
data class CallNoteEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    @ColumnInfo(name = "sessionId") val sessionId: String,
    val text: String,
    val type: String = CallNoteType.MESSAGE,
    val isRead: Boolean = false
)
