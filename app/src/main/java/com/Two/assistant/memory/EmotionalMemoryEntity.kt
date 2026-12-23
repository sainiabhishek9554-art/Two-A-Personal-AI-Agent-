package com.Two.assistant.memory

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow
import java.util.UUID

/**
 * Durable emotional & relational memory record.
 * Captures life events, moods, important people, milestones, and gentle follow-up reminders
 * strictly in the device's local Room database.
 */
@Entity(
    tableName = "emotional_memories",
    indices = [
        Index(value = ["mood"]),
        Index(value = ["category"]),
        Index(value = ["importance"]),
        Index(value = ["followUpDone"]),
        Index(value = ["followUpDueAt"]),
        Index(value = ["createdAt"])
    ]
)
data class EmotionalMemoryEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val category: String = "mood", // "event", "mood", "person", "milestone", "followup", "preference"
    val summary: String,
    val mood: String = "CALM", // EmotionalTone.name
    val intensity: Float = 0.5f, // 0.0 to 1.0
    val peopleTag: String = "", // Comma-separated names/relations e.g. "Mom, Sanu"
    val followUpPrompt: String = "", // Optional gentle check-in prompt
    val followUpDueAt: Long? = null, // Timestamp when Two may gently check in
    val followUpDone: Boolean = false,
    val importance: Int = 3, // 1 to 5
    val sourceChannel: String = "chat", // "chat" or "voice"
    val createdAt: Long = System.currentTimeMillis(),
    val lastReferencedAt: Long = System.currentTimeMillis()
)

@Dao
interface EmotionalMemoryDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entry: EmotionalMemoryEntity)

    @Query("SELECT * FROM emotional_memories ORDER BY createdAt DESC LIMIT 120")
    fun getAllFlow(): Flow<List<EmotionalMemoryEntity>>

    @Query("SELECT * FROM emotional_memories ORDER BY importance DESC, createdAt DESC LIMIT :limit")
    suspend fun getTopMemories(limit: Int = 18): List<EmotionalMemoryEntity>

    @Query(
        "SELECT * FROM emotional_memories " +
            "WHERE followUpDone = 0 AND followUpPrompt != '' AND (followUpDueAt IS NULL OR followUpDueAt <= :nowMs) " +
            "ORDER BY importance DESC, createdAt ASC LIMIT :limit"
    )
    suspend fun getDueFollowUps(nowMs: Long, limit: Int = 3): List<EmotionalMemoryEntity>

    @Query("SELECT * FROM emotional_memories WHERE peopleTag != '' ORDER BY importance DESC, createdAt DESC LIMIT :limit")
    suspend fun getPeopleMemories(limit: Int = 8): List<EmotionalMemoryEntity>

    @Query("SELECT * FROM emotional_memories WHERE createdAt >= :sinceMs ORDER BY createdAt DESC LIMIT 30")
    suspend fun getRecentSince(sinceMs: Long): List<EmotionalMemoryEntity>

    @Query("UPDATE emotional_memories SET followUpDone = 1, lastReferencedAt = :nowMs WHERE id = :id")
    suspend fun markFollowUpDone(id: String, nowMs: Long = System.currentTimeMillis())

    @Query("UPDATE emotional_memories SET lastReferencedAt = :nowMs WHERE id = :id")
    suspend fun markReferenced(id: String, nowMs: Long = System.currentTimeMillis())

    @Query("DELETE FROM emotional_memories WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM emotional_memories")
    suspend fun wipeAll()
}
