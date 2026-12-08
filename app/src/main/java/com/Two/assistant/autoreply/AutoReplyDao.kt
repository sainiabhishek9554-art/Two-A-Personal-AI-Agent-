package com.Two.assistant.autoreply

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface AutoReplyDao {
    @Query("SELECT * FROM auto_reply_rules ORDER BY updatedAt DESC")
    fun observeRules(): Flow<List<AutoReplyRuleEntity>>

    @Query("SELECT * FROM auto_reply_rules WHERE enabled = 1 ORDER BY updatedAt DESC")
    suspend fun getEnabledRules(): List<AutoReplyRuleEntity>

    @Query("SELECT * FROM auto_reply_rules ORDER BY updatedAt DESC")
    suspend fun getAllRules(): List<AutoReplyRuleEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRule(rule: AutoReplyRuleEntity)

    @Query("UPDATE auto_reply_rules SET enabled = :enabled, updatedAt = :updatedAt WHERE id = :id")
    suspend fun setRuleEnabled(id: String, enabled: Boolean, updatedAt: Long = System.currentTimeMillis())

    @Query("DELETE FROM auto_reply_rules WHERE id = :id")
    suspend fun deleteRule(id: String)

    @Query("UPDATE auto_reply_rules SET enabled = :enabled, updatedAt = :updatedAt")
    suspend fun setAllRulesEnabled(enabled: Boolean, updatedAt: Long = System.currentTimeMillis())

    @Query("SELECT * FROM auto_reply_messages ORDER BY timestamp DESC LIMIT :limit")
    fun observeRecentMessages(limit: Int = 120): Flow<List<AutoReplyMessageEntity>>

    @Query("SELECT * FROM auto_reply_messages ORDER BY timestamp DESC LIMIT :limit")
    suspend fun getRecentMessages(limit: Int = 40): List<AutoReplyMessageEntity>

    @Query("SELECT * FROM auto_reply_messages WHERE platform = :platform ORDER BY timestamp DESC LIMIT :limit")
    suspend fun getRecentByPlatform(platform: String, limit: Int = 30): List<AutoReplyMessageEntity>

    @Query("SELECT * FROM auto_reply_messages WHERE senderKey = :senderKey ORDER BY timestamp DESC LIMIT :limit")
    suspend fun getThreadHistory(senderKey: String, limit: Int = 16): List<AutoReplyMessageEntity>

    @Query(
        "SELECT COUNT(*) FROM auto_reply_messages " +
            "WHERE senderKey = :senderKey AND direction = 'OUTGOING_AI' AND status = 'SENT' AND timestamp >= :sinceMs"
    )
    suspend fun countAiRepliesSince(senderKey: String, sinceMs: Long): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMessage(msg: AutoReplyMessageEntity)

    @Query("UPDATE auto_reply_messages SET isRead = 1 WHERE senderKey = :senderKey AND isRead = 0")
    suspend fun markSenderRead(senderKey: String)

    @Query("DELETE FROM auto_reply_messages")
    suspend fun clearHistory()
}
