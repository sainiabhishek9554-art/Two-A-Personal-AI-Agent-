package com.Two.assistant.autoreply

import android.content.Context
import com.Two.assistant.memory.TwoDatabase
import kotlinx.coroutines.flow.Flow
import java.util.UUID

class AutoReplyRepository(private val dao: AutoReplyDao) {
    val rulesFlow: Flow<List<AutoReplyRuleEntity>> = dao.observeRules()
    val recentMessagesFlow: Flow<List<AutoReplyMessageEntity>> = dao.observeRecentMessages(150)

    suspend fun getEnabledRules(): List<AutoReplyRuleEntity> = dao.getEnabledRules()

    suspend fun getAllRules(): List<AutoReplyRuleEntity> = dao.getAllRules()

    suspend fun upsertRule(rule: AutoReplyRuleEntity) {
        dao.upsertRule(rule.copy(updatedAt = System.currentTimeMillis()))
    }

    suspend fun createOrUpdateRule(
        platform: SocialPlatform,
        contactFilter: String,
        instruction: String,
        tone: AutoReplyTone,
        enabled: Boolean = true,
        allowGroups: Boolean = false,
        maxTurnsPerChat: Int = 10,
        cooldownSec: Int = 3
    ): AutoReplyRuleEntity {
        val normFilter = contactFilter.trim().ifBlank { "*" }
        val existing = dao.getAllRules().firstOrNull {
            it.platform == platform.id &&
                it.contactFilter.equals(normFilter, ignoreCase = true)
        }
        val now = System.currentTimeMillis()
        val entity = (existing ?: AutoReplyRuleEntity(
            id = UUID.randomUUID().toString(),
            createdAt = now
        )).copy(
            platform = platform.id,
            contactFilter = normFilter,
            instruction = instruction.trim(),
            tone = tone.id,
            enabled = enabled,
            allowGroups = allowGroups,
            maxTurnsPerChat = maxTurnsPerChat.coerceIn(1, 50),
            cooldownSec = cooldownSec.coerceIn(1, 30),
            updatedAt = now
        )
        dao.upsertRule(entity)
        return entity
    }

    suspend fun setRuleEnabled(id: String, enabled: Boolean) = dao.setRuleEnabled(id, enabled)

    suspend fun setAllRulesEnabled(enabled: Boolean) = dao.setAllRulesEnabled(enabled)

    suspend fun deleteRule(id: String) = dao.deleteRule(id)

    suspend fun logMessage(message: AutoReplyMessageEntity) = dao.insertMessage(message)

    suspend fun getThreadHistory(senderKey: String, limit: Int = 16): List<AutoReplyMessageEntity> {
        return dao.getThreadHistory(senderKey, limit)
    }

    suspend fun getRecentMessages(platform: SocialPlatform? = null, limit: Int = 30): List<AutoReplyMessageEntity> {
        return if (platform == null || platform == SocialPlatform.ALL) {
            dao.getRecentMessages(limit)
        } else {
            dao.getRecentByPlatform(platform.id, limit)
        }
    }

    suspend fun countAiRepliesLast12Hours(senderKey: String): Int {
        val twelveHoursAgo = System.currentTimeMillis() - 12L * 3600_000L
        return dao.countAiRepliesSince(senderKey, twelveHoursAgo)
    }

    suspend fun markSenderRead(senderKey: String) = dao.markSenderRead(senderKey)

    suspend fun clearHistory() = dao.clearHistory()

    companion object {
        @Volatile
        private var INSTANCE: AutoReplyRepository? = null

        fun getInstance(context: Context): AutoReplyRepository {
            return INSTANCE ?: synchronized(this) {
                val dao = TwoDatabase.getInstance(context.applicationContext).autoReplyDao()
                AutoReplyRepository(dao).also { INSTANCE = it }
            }
        }
    }
}
