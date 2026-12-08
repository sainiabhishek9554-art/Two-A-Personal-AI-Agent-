package com.Two.assistant.ui.screens.autoreply

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.Two.assistant.agent.TwoNotificationListenerService
import com.Two.assistant.autoreply.AutoReplyEngine
import com.Two.assistant.autoreply.AutoReplyLlmBrain
import com.Two.assistant.autoreply.AutoReplyMessageEntity
import com.Two.assistant.autoreply.AutoReplyRepository
import com.Two.assistant.autoreply.AutoReplyRuleEntity
import com.Two.assistant.autoreply.AutoReplyRuleMatcher
import com.Two.assistant.autoreply.AutoReplyTone
import com.Two.assistant.autoreply.SocialPlatform
import com.Two.assistant.data.NovaPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class AutoReplyViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = AutoReplyRepository.getInstance(app)

    val masterEnabled: StateFlow<Boolean> = NovaPreferences.getFlow(
        app,
        NovaPreferences.KEY_AUTOREPLY_ENABLED,
        false
    ).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val defaultInstruction: StateFlow<String> = NovaPreferences.getFlow(
        app,
        NovaPreferences.KEY_AUTOREPLY_DEFAULT_INSTRUCTION,
        NovaPreferences.DEFAULT_AUTOREPLY_INSTRUCTION
    ).stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        NovaPreferences.DEFAULT_AUTOREPLY_INSTRUCTION
    )

    val defaultTone: StateFlow<String> = NovaPreferences.getFlow(
        app,
        NovaPreferences.KEY_AUTOREPLY_DEFAULT_TONE,
        NovaPreferences.DEFAULT_AUTOREPLY_TONE
    ).stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        NovaPreferences.DEFAULT_AUTOREPLY_TONE
    )

    val rules: StateFlow<List<AutoReplyRuleEntity>> = repo.rulesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val messages: StateFlow<List<AutoReplyMessageEntity>> = repo.recentMessagesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _notifAccessConnected = MutableStateFlow(TwoNotificationListenerService.isConnected)
    val notifAccessConnected: StateFlow<Boolean> = _notifAccessConnected.asStateFlow()

    private val _simulatorPreview = MutableStateFlow<String?>(null)
    val simulatorPreview: StateFlow<String?> = _simulatorPreview.asStateFlow()

    private val _simulatorLoading = MutableStateFlow(false)
    val simulatorLoading: StateFlow<Boolean> = _simulatorLoading.asStateFlow()

    private val _actionFeedback = MutableStateFlow<String?>(null)
    val actionFeedback: StateFlow<String?> = _actionFeedback.asStateFlow()

    fun refreshStatus() {
        _notifAccessConnected.value = TwoNotificationListenerService.isConnected
    }

    fun setMasterEnabled(enabled: Boolean) {
        viewModelScope.launch {
            NovaPreferences.set(getApplication(), NovaPreferences.KEY_AUTOREPLY_ENABLED, enabled)
            if (enabled && repo.getAllRules().isEmpty()) {
                val instr = defaultInstruction.value
                val tone = AutoReplyTone.fromString(defaultTone.value)
                repo.createOrUpdateRule(
                    platform = SocialPlatform.ALL,
                    contactFilter = "*",
                    instruction = instr,
                    tone = tone,
                    enabled = true
                )
            }
        }
    }

    fun saveDefaultInstruction(instruction: String, tone: AutoReplyTone) {
        viewModelScope.launch {
            val clean = instruction.trim().ifBlank { NovaPreferences.DEFAULT_AUTOREPLY_INSTRUCTION }
            NovaPreferences.set(getApplication(), NovaPreferences.KEY_AUTOREPLY_DEFAULT_INSTRUCTION, clean)
            NovaPreferences.set(getApplication(), NovaPreferences.KEY_AUTOREPLY_DEFAULT_TONE, tone.id)
            _actionFeedback.value = "Default talking instruction saved."
        }
    }

    fun saveRule(
        platform: SocialPlatform,
        contactFilter: String,
        instruction: String,
        tone: AutoReplyTone,
        allowGroups: Boolean,
        maxTurns: Int
    ) {
        viewModelScope.launch {
            repo.createOrUpdateRule(
                platform = platform,
                contactFilter = contactFilter,
                instruction = instruction.trim().ifBlank { defaultInstruction.value },
                tone = tone,
                enabled = true,
                allowGroups = allowGroups,
                maxTurnsPerChat = maxTurns
            )
            _actionFeedback.value = "Rule saved for ${platform.displayName}."
        }
    }

    fun toggleRule(rule: AutoReplyRuleEntity, enabled: Boolean) {
        viewModelScope.launch {
            repo.setRuleEnabled(rule.id, enabled)
        }
    }

    fun deleteRule(ruleId: String) {
        viewModelScope.launch {
            repo.deleteRule(ruleId)
        }
    }

    fun quickReplyToThread(platform: String, senderName: String, instructionOverride: String? = null) {
        viewModelScope.launch {
            val (status, detail) = AutoReplyEngine.replyToMessageForTool(
                context = getApplication(),
                platformRaw = platform,
                senderQuery = senderName,
                explicitReplyText = null,
                instruction = instructionOverride,
                enableAutoChat = false,
                autoChatInstruction = null,
                maxAutoTurns = 10
            )
            _actionFeedback.value = if (status == "done_verified") {
                "Reply sent to $senderName."
            } else {
                detail
            }
        }
    }

    fun runPreviewSimulation(
        platform: SocialPlatform,
        senderName: String,
        sampleMessage: String
    ) {
        if (sampleMessage.isBlank()) {
            _simulatorPreview.value = "Please enter a sample incoming message first."
            return
        }
        viewModelScope.launch {
            _simulatorLoading.value = true
            val ctx = getApplication<Application>()
            val ownerName = NovaPreferences.getFlow(ctx, NovaPreferences.KEY_USER_NAME, "").first()
                .ifBlank { NovaPreferences.getFlow(ctx, NovaPreferences.KEY_CALL_BOSS_NAME, "Boss").first() }
            val enabledRules = repo.getEnabledRules()
            val matchedRule = AutoReplyRuleMatcher.findBestRule(enabledRules, platform, senderName.ifBlank { "Friend" })
            val effectiveInstr = matchedRule?.instruction?.takeIf { it.isNotBlank() } ?: defaultInstruction.value
            val effectiveTone = AutoReplyTone.fromString(matchedRule?.tone ?: defaultTone.value)

            val res = AutoReplyLlmBrain.generateReply(
                ownerName = ownerName,
                platform = platform,
                senderName = senderName.ifBlank { "Friend" },
                incomingMessage = sampleMessage.trim(),
                recentHistory = emptyList(),
                customInstruction = effectiveInstr,
                tone = effectiveTone,
                isGroup = false
            )
            _simulatorLoading.value = false
            _simulatorPreview.value = res.fold(
                onSuccess = { reply -> "Two would reply:\n“$reply”" },
                onFailure = { err -> "Preview failed: ${err.message}" }
            )
        }
    }

    fun clearHistory() {
        viewModelScope.launch {
            repo.clearHistory()
            _actionFeedback.value = "Auto-reply history cleared."
        }
    }

    fun clearFeedback() {
        _actionFeedback.value = null
    }
}
