package com.Two.assistant.sentiment

import android.content.Context
import com.Two.assistant.engine.ChatMessage
import com.Two.assistant.memory.TwoDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

object SentimentStateManager {
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    private val _snapshot = MutableStateFlow(SentimentSnapshot())
    val snapshot: StateFlow<SentimentSnapshot> = _snapshot.asStateFlow()

    fun updateFromMessages(messages: List<ChatMessage>): SentimentSnapshot {
        val computed = ChatSentimentAnalyzer.analyzeHistory(messages)
        _snapshot.value = computed
        return computed
    }

    fun updateWithSingleTurn(userText: String, assistantText: String = ""): SentimentSnapshot {
        val turns = mutableListOf<ChatMessage>()
        if (userText.isNotBlank()) turns.add(ChatMessage(role = "user", content = userText))
        if (assistantText.isNotBlank()) turns.add(ChatMessage(role = "assistant", content = assistantText))
        if (turns.isEmpty()) return _snapshot.value
        val computed = ChatSentimentAnalyzer.analyzeHistory(turns)
        _snapshot.value = computed
        return computed
    }

    fun refreshFromDatabase(context: Context, sessionId: String = "chat_main") {
        scope.launch {
            try {
                val entities = TwoDatabase.getInstance(context).memoryDao().getMessagesForSession(sessionId)
                if (entities.isNotEmpty()) {
                    _snapshot.value = ChatSentimentAnalyzer.analyzeEntityHistory(entities)
                }
            } catch (_: Exception) {
                // Keep existing snapshot safely
            }
        }
    }

    fun reset() {
        _snapshot.value = SentimentSnapshot()
    }
}
