package com.Two.assistant.call

import android.os.Build
import android.telecom.Call
import android.telecom.CallScreeningService
import android.telecom.Connection
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Android CallScreeningService for incoming unknown calls.
 *
 * Strictly complies with Android & Google Play CallScreening rules:
 * - Incoming calls only; the OS only invokes this service for numbers NOT in Contacts.
 * - Zero network calls and zero blocking DB I/O before respondToCall().
 * - Never captures or injects call audio.
 */
class TwoCallScreeningService : CallScreeningService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onScreenCall(callDetails: Call.Details) {
        // Incoming calls only
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            callDetails.callDirection != Call.Details.DIRECTION_INCOMING
        ) {
            respondToCall(callDetails, CallResponse.Builder().build())
            return
        }

        val settings = CallAssistantConfig.getFastSnapshot(applicationContext)
        if (!settings.masterEnabled) {
            respondToCall(callDetails, CallResponse.Builder().build())
            return
        }

        val rawNumber = callDetails.handle?.schemeSpecificPart?.trim().orEmpty()
        val isPrivateOrRestricted = rawNumber.isBlank() ||
            callDetails.handlePresentation != android.telecom.TelecomManager.PRESENTATION_ALLOWED

        val verification = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            when (callDetails.callerNumberVerificationStatus) {
                Connection.VERIFICATION_STATUS_PASSED -> CallerVerificationStatus.PASSED
                Connection.VERIFICATION_STATUS_FAILED -> CallerVerificationStatus.FAILED
                else -> CallerVerificationStatus.UNKNOWN
            }
        } else {
            CallerVerificationStatus.UNKNOWN
        }

        val nowMs = System.currentTimeMillis()
        val recentCount = if (isPrivateOrRestricted) 0 else {
            RecentUnknownCallerTracker.recordAndCountWithinWindow(
                rawNumber = rawNumber,
                windowMinutes = settings.repeatWindowMinutes,
                nowMs = nowMs
            )
        }

        val bridgeSpamSet = CallAssistantConfig.getBridgeSpamSetFast(applicationContext)
        val classifierConfig = SpamClassifierConfig.fromSettings(settings, bridgeSpamSet)
        val verdict = SpamClassifier.evaluate(
            input = SpamEvaluationInput(
                rawNumber = rawNumber,
                isHiddenOrPrivate = isPrivateOrRestricted,
                nowMs = nowMs,
                recentUnknownCallsInWindow = recentCount,
                verificationStatus = verification
            ),
            config = classifierConfig
        )

        val shouldCutSpam = verdict.decision == SpamDecision.REJECT && settings.autoCutSpam
        val response = if (shouldCutSpam) {
            CallResponse.Builder()
                .setDisallowCall(true)
                .setRejectCall(true)
                .setSkipCallLog(false)
                .setSkipNotification(true)
                .build()
        } else {
            CallResponse.Builder()
                .setDisallowCall(false)
                .setRejectCall(false)
                .build()
        }

        // Return screening decision to Telecom within milliseconds
        respondToCall(callDetails, response)

        if (shouldCutSpam) {
            TwoCallStateManager.recordScreenerBlockedNumber(rawNumber)
        } else {
            val isSpecial = !isPrivateOrRestricted && CallAssistantConfig.isSpecialNumber(rawNumber, settings.specialNumbers)
            if (!isPrivateOrRestricted && !isSpecial && !settings.ignoreUnknownCalls) {
                TwoCallStateManager.recordScreeningHint(rawNumber, verdict)
            }
            if (!isPrivateOrRestricted) {
                TwoCallStateManager.recordLastScreenedIncomingNumber(rawNumber)
            }
        }

        // Persist decision asynchronously in our encrypted Room history
        serviceScope.launch {
            runCatching {
                val effectiveDecision = if (shouldCutSpam) SpamDecision.REJECT else SpamDecision.ALLOW
                val effectiveReason = when {
                    shouldCutSpam -> verdict.reason
                    verdict.decision == SpamDecision.REJECT && !settings.autoCutSpam ->
                        "Spam detected (${verdict.reason}) — Auto-cut disabled"
                    settings.ignoreUnknownCalls ->
                        "Unknown caller ignored (No-React mode ON)"
                    else -> verdict.reason
                }
                CallMemoryRepository.getInstance(applicationContext).logScreenedCall(
                    number = if (isPrivateOrRestricted) "Private / Hidden" else rawNumber,
                    contactName = null,
                    decision = effectiveDecision,
                    score = verdict.score,
                    reason = effectiveReason
                )
            }.onFailure { err ->
                Log.w(TAG, "Failed to log screened call: ${err.message}")
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
    }

    companion object {
        private const val TAG = "TwoCallScreeningService"
    }
}
