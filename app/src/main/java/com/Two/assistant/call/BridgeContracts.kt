package com.Two.assistant.call

/**
 * Clean interfaces for Part 2 (Cloud Voice Bridge), Part 3 (Conversation Brain),
 * and Part 4 (Outbound AI Calls). Part 1 exposes contracts + local persistence stubs.
 */
data class OutboundAiCallRequest(
    val sessionId: String,
    val targetNumber: String,
    val contactName: String?,
    val mission: String,
    val bossName: String,
    val introLine: String,
    val language: String,
    val bridgeNumber: String
)

data class BridgeCallAck(
    val accepted: Boolean,
    val sessionId: String,
    val message: String,
    val isStub: Boolean = false
)

interface BridgeClient {
    suspend fun startOutbound(request: OutboundAiCallRequest): BridgeCallAck
    suspend fun syncSettings(settings: CallAssistantSettings): Boolean
    suspend fun sendSpamFeedback(number: String, sessionId: String, isSpam: Boolean): Boolean
}

/**
 * Default stub implementation used until Part 2 (Cloud Voice Bridge) registers the live WebSocket/REST client.
 */
class StubBridgeClient : BridgeClient {
    override suspend fun startOutbound(request: OutboundAiCallRequest): BridgeCallAck {
        return BridgeCallAck(
            accepted = false,
            sessionId = request.sessionId,
            message = "Outbound AI call queued in local log for ${request.contactName ?: request.targetNumber}. Cloud Voice Bridge (Part 2) is required to place autonomous AI calls.",
            isStub = true
        )
    }

    override suspend fun syncSettings(settings: CallAssistantSettings): Boolean = false

    override suspend fun sendSpamFeedback(number: String, sessionId: String, isSpam: Boolean): Boolean = true
}

object BridgeRegistry {
    @Volatile
    var client: BridgeClient = StubBridgeClient()

    @Volatile
    var eventSink: CallEventSink? = null
}

data class BridgeTurnPayload(
    val ts: Long = System.currentTimeMillis(),
    val speaker: String, // "CALLER", "TWO", "SYSTEM"
    val text: String,
    val mood: String = "neutral"
)

data class BridgeNotePayload(
    val text: String,
    val type: String = "MESSAGE", // "MESSAGE", "TASK", "REMINDER"
    val isRead: Boolean = false
)

data class BridgeCallResult(
    val sessionId: String,
    val direction: String = "IN", // "IN" or "OUT"
    val number: String,
    val contactName: String? = null,
    val startedAt: Long = System.currentTimeMillis(),
    val endedAt: Long? = System.currentTimeMillis(),
    val handledBy: String = "TWO_AI", // "BOSS", "TWO_AI", "BLOCKED", "MISSED"
    val turns: List<BridgeTurnPayload> = emptyList(),
    val summary: String = "",
    val urgency: String = "NORMAL", // "LOW", "NORMAL", "URGENT"
    val notes: List<BridgeNotePayload> = emptyList(),
    val spamFlag: Boolean = false
)

/**
 * Result ingestion sink called by Part 2's transport layer (FCM or WebSocket).
 * Saves session/turns/notes into Room, applies mark_spam feedback, and dispatches notifications.
 */
interface CallEventSink {
    suspend fun onBridgeCallResult(result: BridgeCallResult)
    suspend fun onMarkSpam(number: String, isSpam: Boolean, reason: String = "Marked spam by bridge")
}
