package com.Two.assistant.call

import android.content.Context

/**
 * Default CallEventSink implementation for Part 1.
 * Part 2's FCM / WebSocket bridge client invokes this sink when a call finishes or spam feedback arrives.
 */
class RoomCallEventSink(private val context: Context) : CallEventSink {
    private val appContext = context.applicationContext
    private val repo by lazy { CallMemoryRepository.getInstance(appContext) }

    override suspend fun onBridgeCallResult(result: BridgeCallResult) {
        val detail = repo.saveBridgeResult(result)
        TwoCallStateManager.completeBridgeLiveSession(result.sessionId, result.summary)
        if (result.spamFlag && result.number.isNotBlank()) {
            CallAssistantConfig.markBridgeSpamFast(appContext, result.number, isSpam = true)
            CallAssistantConfig.addBlockListNumber(appContext, result.number)
        }
        CallNotificationHelper.notifyCallResult(appContext, detail)
    }

    override suspend fun onMarkSpam(number: String, isSpam: Boolean, reason: String) {
        if (number.isBlank()) return
        CallAssistantConfig.markBridgeSpamFast(appContext, number, isSpam = isSpam)
        if (isSpam) {
            CallAssistantConfig.addBlockListNumber(appContext, number)
            repo.logScreenedCall(
                number = number,
                contactName = null,
                decision = SpamDecision.REJECT,
                score = 95,
                reason = reason
            )
        } else {
            CallAssistantConfig.removeBlockListNumber(appContext, number)
        }
    }
}
