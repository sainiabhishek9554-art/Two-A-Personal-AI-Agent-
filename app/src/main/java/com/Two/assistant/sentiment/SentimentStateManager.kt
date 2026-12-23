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

    private val _empathyDirective = MutableStateFlow(
        EmpathyPacingEngine.buildDirective(SentimentSnapshot())
    )
    val empathyDirective: StateFlow<EmpathyDirective> = _empathyDirective.asStateFlow()

    private val _styleProfile = MutableStateFlow(StyleAdaptationProfile())
    val styleProfile: StateFlow<StyleAdaptationProfile> = _styleProfile.asStateFlow()

    fun updateFromMessages(messages: List<ChatMessage>): SentimentSnapshot {
        val computed = ChatSentimentAnalyzer.analyzeHistory(messages)
        val latestUserText = messages.lastOrNull {
            it.role.equals("user", ignoreCase = true) && it.content.isNotBlank()
        }?.content.orEmpty()
        _snapshot.value = computed
        _empathyDirective.value = EmpathyPacingEngine.buildDirective(
            snapshot = computed,
            latestUserText = latestUserText,
            styleProfile = _styleProfile.value
        )
        return computed
    }

    fun updateWithSingleTurn(userText: String, assistantText: String = ""): SentimentSnapshot {
        val turns = mutableListOf<ChatMessage>()
        if (userText.isNotBlank()) turns.add(ChatMessage(role = "user", content = userText))
        if (assistantText.isNotBlank()) turns.add(ChatMessage(role = "assistant", content = assistantText))
        if (turns.isEmpty()) return _snapshot.value
        val computed = ChatSentimentAnalyzer.analyzeHistory(turns)
        _snapshot.value = computed
        _empathyDirective.value = EmpathyPacingEngine.buildDirective(
            snapshot = computed,
            latestUserText = userText,
            styleProfile = _styleProfile.value
        )
        return computed
    }

    fun updateStyleProfile(profile: StyleAdaptationProfile) {
        _styleProfile.value = profile
        _empathyDirective.value = EmpathyPacingEngine.buildDirective(
            snapshot = _snapshot.value,
            styleProfile = profile
        )
    }

    fun refreshFromDatabase(context: Context, sessionId: String = "chat_main") {
        scope.launch {
            try {
                val loadedProfile = StyleAdaptationEngine.loadProfile(context)
                _styleProfile.value = loadedProfile
                val entities = TwoDatabase.getInstance(context).memoryDao().getMessagesForSession(sessionId)
                if (entities.isNotEmpty()) {
                    val computed = ChatSentimentAnalyzer.analyzeEntityHistory(entities)
                    val latestUser = entities.lastOrNull { it.role.equals("user", ignoreCase = true) }?.text.orEmpty()
                    _snapshot.value = computed
                    _empathyDirective.value = EmpathyPacingEngine.buildDirective(
                        snapshot = computed,
                        latestUserText = latestUser,
                        styleProfile = loadedProfile
                    )
                }
            } catch (_: Exception) {
                // Keep existing snapshot safely
            }
        }
    }

    fun reset() {
        _snapshot.value = SentimentSnapshot()
        _empathyDirective.value = EmpathyPacingEngine.buildDirective(SentimentSnapshot())
    }
}
