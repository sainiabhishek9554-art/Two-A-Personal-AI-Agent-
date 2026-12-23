package com.Two.assistant.memory

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object MemoryManager {
    // Regex safety patterns to never store sensitive secrets
    private val SENSITIVE_PATTERNS = listOf(
        Regex("""\b\d{4}[ -]?\d{4}[ -]?\d{4}[ -]?\d{4}\b"""), // Card numbers
        Regex("""\b\d{3,4}\b.*?(cvv|cvc)""", RegexOption.IGNORE_CASE),
        Regex("""\b(otp|pin|password|passcode)\b\s*[:=]?\s*\w+""", RegexOption.IGNORE_CASE),
        Regex("""\b[a-zA-Z0-9.\-_]{2,256}@[a-zA-Z]{2,64}\b"""), // UPI IDs e.g. user@okhdfcbank
        Regex("""\b\d{9,18}\b.*?(account|a/c)""", RegexOption.IGNORE_CASE)
    )

    fun containsProhibitedData(text: String): Boolean {
        for (pattern in SENSITIVE_PATTERNS) {
            if (pattern.containsMatchIn(text)) return true
        }
        return false
    }

    suspend fun rememberFact(context: Context, factText: String): String = withContext(Dispatchers.IO) {
        val trimmed = factText.trim()
        if (containsProhibitedData(trimmed)) {
            return@withContext "Security policy: OTP, passwords, card numbers and bank details cannot be stored in memory."
        }

        val dao = TwoDatabase.getInstance(context).memoryDao()
        // Deduplication check
        val existing = dao.searchFacts(trimmed)
        if (existing.isNotEmpty()) {
            return@withContext "I already remember this: '${existing.first().text}'"
        }

        dao.insertFact(FactEntity(text = trimmed))
        "Remembered: '$trimmed'"
    }

    suspend fun recallFacts(context: Context, query: String): String = withContext(Dispatchers.IO) {
        val dao = TwoDatabase.getInstance(context).memoryDao()
        val facts = dao.searchFacts(query)
        if (facts.isEmpty()) {
            val all = dao.getAllActiveFacts().take(5)
            if (all.isEmpty()) return@withContext "No stored memories found."
            return@withContext "Here are your general saved notes:\n" + all.joinToString("\n") { "• ${it.text}" }
        }
        facts.joinToString("\n") { "• ${it.text}" }
    }

    suspend fun forgetFact(context: Context, query: String): String = withContext(Dispatchers.IO) {
        val dao = TwoDatabase.getInstance(context).memoryDao()
        val matches = dao.searchFacts(query)
        if (matches.isEmpty()) {
            return@withContext "No matching memory found for '$query'."
        }
        for (m in matches) {
            dao.deleteFact(m.id)
        }
        "Deleted ${matches.size} saved memory entries."
    }

    suspend fun getFormattedMemorySnippets(context: Context): String = withContext(Dispatchers.IO) {
        val dao = TwoDatabase.getInstance(context).memoryDao()
        val active = dao.getAllActiveFacts().take(10)
        if (active.isEmpty()) return@withContext ""
        active.joinToString("\n") { "- ${it.text}" }
    }

    suspend fun wipeAll(context: Context) = withContext(Dispatchers.IO) {
        val db = TwoDatabase.getInstance(context)
        val dao = db.memoryDao()
        dao.wipeAllFacts()
        dao.wipeAllMessages()
        db.emotionalMemoryDao().wipeAll()
    }
}
