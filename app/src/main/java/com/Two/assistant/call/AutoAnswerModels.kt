package com.Two.assistant.call

import java.util.UUID

enum class AutoAnswerMode(val id: String, val displayName: String, val description: String) {
    OFF("OFF", "Off", "Two never auto-picks calls; Boss answers manually"),
    BUSY_MODE("BUSY_MODE", "Busy Mode", "Two picks up when your Busy / Meeting / Driving mode is ON"),
    AFTER_DELAY("AFTER_DELAY", "After Ring Delay", "Two picks up if you don't answer within configured seconds"),
    UNKNOWN_ONLY("UNKNOWN_ONLY", "Unknown Callers", "Two screens unknown numbers automatically"),
    ALL("ALL", "All Incoming", "Two auto-answers every allowed incoming call");

    companion object {
        fun parse(raw: String?): AutoAnswerMode {
            val clean = raw?.trim()?.uppercase() ?: return BUSY_MODE
            return entries.firstOrNull { it.id == clean } ?: BUSY_MODE
        }
    }
}

data class CallMission(
    val id: String = "mis_${UUID.randomUUID().toString().take(8)}",
    val targetNumber: String,
    val contactName: String?,
    val missionPrompt: String,
    val bossName: String,
    val introLine: String,
    val language: String = "Hinglish",
    val maxTurns: Int = 8,
    val createdAt: Long = System.currentTimeMillis()
)

data class LiveCallTurn(
    val id: String = UUID.randomUUID().toString(),
    val ts: Long = System.currentTimeMillis(),
    val speaker: String, // CallSpeaker.CALLER, CallSpeaker.TWO, CallSpeaker.SYSTEM
    val text: String,
    val intentTag: String? = null
)

enum class CallAudioRouteLabel(val label: String) {
    EARPIECE("Earpiece"),
    SPEAKER("Speaker"),
    BLUETOOTH("Bluetooth"),
    WIRED("Headset")
}

enum class LiveCallPhase {
    RINGING,
    DIALING,
    ACTIVE,
    HOLDING,
    DISCONNECTED
}

data class LiveCallUiState(
    val sessionId: String,
    val direction: String, // CallDirection.IN / CallDirection.OUT
    val number: String,
    val contactName: String?,
    val isKnownContact: Boolean,
    val phase: LiveCallPhase,
    val startedAt: Long,
    val connectedAt: Long? = null,
    val isMuted: Boolean = false,
    val isSpeakerOn: Boolean = false,
    val audioRoute: CallAudioRouteLabel = CallAudioRouteLabel.EARPIECE,
    val isAiControlling: Boolean = false,
    val isAiSpeaking: Boolean = false,
    val isAiListening: Boolean = false,
    val callerIntentBadge: String = "Connecting",
    val urgency: String = CallUrgency.NORMAL,
    val autoAnswerCountdownSec: Int? = null,
    val mission: CallMission? = null,
    val turns: List<LiveCallTurn> = emptyList(),
    val statusNote: String = "",
    val waitForCalleeHello: Boolean = false
) {
    val displayTitle: String
        get() = contactName?.takeIf { it.isNotBlank() } ?: number.ifBlank { "Private Number" }
}

data class AutoAnswerDecision(
    val shouldAutoAnswer: Boolean,
    val delaySeconds: Int,
    val reason: String
)

object AutoAnswerRuleEngine {
    fun evaluate(
        settings: CallAssistantSettings,
        isKnownContact: Boolean,
        callerNumber: String,
        isSpamOrBlocked: Boolean,
        isPlayRestricted: Boolean = false
    ): AutoAnswerDecision {
        if (!settings.masterEnabled) {
            return AutoAnswerDecision(false, 0, "Call Assistant is OFF")
        }
        if (isPlayRestricted) {
            return AutoAnswerDecision(false, 0, "Auto-answer disabled in Play Safe mode")
        }
        if (isSpamOrBlocked) {
            return AutoAnswerDecision(false, 0, "Blocked spam number — never auto-answered")
        }
        val cleanNum = CallAssistantConfig.normalizeNumberKey(callerNumber)
        if (cleanNum.isNotBlank() && settings.specialNumbers.any { CallAssistantConfig.normalizeNumberKey(it) == cleanNum }) {
            return AutoAnswerDecision(false, 0, "Special Number (VIP) — Two never answers; you receive directly")
        }
        if (cleanNum.isNotBlank() && settings.blockList.any { CallAssistantConfig.normalizeNumberKey(it) == cleanNum }) {
            return AutoAnswerDecision(false, 0, "Number in Block List")
        }
        if (!isKnownContact && settings.ignoreUnknownCalls) {
            return AutoAnswerDecision(false, 0, "Unknown caller ignored — Two will not answer or react")
        }

        val mode = AutoAnswerMode.parse(settings.autoAnswerMode)
        return when (mode) {
            AutoAnswerMode.OFF -> {
                if (settings.screenUnknownWithAi && !isKnownContact) {
                    AutoAnswerDecision(true, 4, "Unknown caller screening enabled")
                } else {
                    AutoAnswerDecision(false, 0, "Auto-answer mode is OFF")
                }
            }
            AutoAnswerMode.BUSY_MODE -> {
                if (settings.ownerBusyActive) {
                    AutoAnswerDecision(true, 2, "Boss Busy Mode is ON (${settings.ownerBusyStatus})")
                } else if (settings.screenUnknownWithAi && !isKnownContact) {
                    AutoAnswerDecision(true, settings.autoAnswerDelaySeconds.coerceIn(4, 15), "Unknown caller auto-screening")
                } else {
                    AutoAnswerDecision(false, 0, "Boss Busy Mode is OFF")
                }
            }
            AutoAnswerMode.AFTER_DELAY -> {
                AutoAnswerDecision(
                    true,
                    settings.autoAnswerDelaySeconds.coerceIn(3, 30),
                    "Auto-answer after ${settings.autoAnswerDelaySeconds}s ring delay"
                )
            }
            AutoAnswerMode.UNKNOWN_ONLY -> {
                if (!isKnownContact) {
                    AutoAnswerDecision(true, 3, "Unknown caller auto-screening")
                } else {
                    AutoAnswerDecision(false, 0, "Saved contact rings normally")
                }
            }
            AutoAnswerMode.ALL -> {
                AutoAnswerDecision(
                    true,
                    if (settings.ownerBusyActive) 2 else settings.autoAnswerDelaySeconds.coerceIn(2, 20),
                    "Auto-answering all allowed calls"
                )
            }
        }
    }
}
