package com.Two.assistant.call

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.provider.ContactsContract
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.TelecomManager
import android.telecom.VideoProfile
import android.util.Log
import androidx.core.content.ContextCompat
import com.Two.assistant.ui.screens.call.LiveCallActivity
import com.Two.assistant.voice.VoiceSessionManager
import com.Two.assistant.wake.WakeService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Callback interface registered by Phase 3/4 OnDeviceCallBrain when live audio loop runs.
 */
interface LiveCallAiController {
    fun onCallConnectedForAi(context: Context, state: LiveCallUiState)
    fun onBossTookOverCall()
    fun onCallDisconnected(finalState: LiveCallUiState)
}

/**
 * Singleton state coordinator between Android's TwoInCallService, TelecomFallbackCallMonitor,
 * LiveCallActivity UI, Auto-Answer timer, Outbound Call Missions, and Room CallMemoryRepository.
 */
object TwoCallStateManager {
    private const val TAG = "TwoCallStateManager"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _liveCall = MutableStateFlow<LiveCallUiState?>(null)
    val liveCall: StateFlow<LiveCallUiState?> = _liveCall.asStateFlow()

    private val _inCallServiceAttached = MutableStateFlow(false)
    val inCallServiceAttached: StateFlow<Boolean> = _inCallServiceAttached.asStateFlow()

    @Volatile
    private var appContextRef: Context? = null

    @Volatile
    private var activeCall: Call? = null

    @Volatile
    private var inCallServiceBridge: TwoInCallService? = null

    @Volatile
    var aiController: LiveCallAiController? = null

    private val pendingMissions = ConcurrentHashMap<String, CallMission>()
    private val recentScreeningHints = ConcurrentHashMap<String, Pair<SpamVerdict, Long>>()
    private val recentScreenerBlocked = ConcurrentHashMap<String, Long>()

    @Volatile
    private var lastSubmittedMission: CallMission? = null

    @Volatile
    private var lastScreenedIncomingNumber: Pair<String, Long>? = null

    @Volatile
    private var isFallbackSession: Boolean = false

    @Volatile
    private var fallbackAutoAnswerAsAi: Boolean = false

    private var autoAnswerJob: Job? = null
    private var fallbackOutboundAutoStartJob: Job? = null
    private var aiStartedForSessionId: String? = null

    fun isInCallServiceAttached(): Boolean = inCallServiceBridge != null

    fun hasOngoingCall(): Boolean =
        activeCall != null || isFallbackSession || (_liveCall.value?.phase?.let { it != LiveCallPhase.DISCONNECTED } == true)

    fun attachInCallService(service: TwoInCallService?) {
        inCallServiceBridge = service
        _inCallServiceAttached.value = service != null
        if (service != null) {
            appContextRef = service.applicationContext
        }
    }

    fun recordScreenerBlockedNumber(rawNumber: String) {
        val key = CallAssistantConfig.normalizeNumberKey(rawNumber).ifBlank { "HIDDEN" }
        recentScreenerBlocked[key] = System.currentTimeMillis()
    }

    private fun wasRecentlyBlockedByScreener(rawNumber: String): Boolean {
        val key = CallAssistantConfig.normalizeNumberKey(rawNumber).ifBlank { "HIDDEN" }
        val ts = recentScreenerBlocked[key] ?: return false
        return System.currentTimeMillis() - ts < 10_000L
    }

    fun evaluateAutoCutIncomingSpam(
        context: Context,
        rawNumber: String,
        isKnownContact: Boolean,
        settings: CallAssistantSettings
    ): SpamVerdict? {
        if (!settings.masterEnabled || !settings.autoCutSpam) return null
        if (CallAssistantConfig.isSpecialNumber(rawNumber, settings.specialNumbers)) return null
        val cleanKey = CallAssistantConfig.normalizeNumberKey(rawNumber)
        if (cleanKey.isNotBlank() && settings.allowList.any { CallAssistantConfig.normalizeNumberKey(it) == cleanKey }) {
            return null
        }
        val bridgeSpamSet = CallAssistantConfig.getBridgeSpamSetFast(context)
        val verdict = SpamClassifier.evaluate(
            input = SpamEvaluationInput(
                rawNumber = rawNumber,
                isHiddenOrPrivate = rawNumber.isBlank(),
                recentUnknownCallsInWindow = if (!isKnownContact && rawNumber.isNotBlank()) 1 else 0
            ),
            config = SpamClassifierConfig.fromSettings(settings, bridgeSpamSet)
        )
        return verdict.takeIf { it.decision == SpamDecision.REJECT }
    }

    fun recordLastScreenedIncomingNumber(rawNumber: String) {
        val clean = rawNumber.trim()
        if (clean.isNotBlank()) {
            lastScreenedIncomingNumber = clean to System.currentTimeMillis()
        }
    }

    private fun consumeLastScreenedIncomingNumber(): String {
        val entry = lastScreenedIncomingNumber ?: return ""
        lastScreenedIncomingNumber = null
        return if (System.currentTimeMillis() - entry.second < 25_000L) entry.first else ""
    }

    fun recordScreeningHint(rawNumber: String, verdict: SpamVerdict) {
        val key = CallAssistantConfig.normalizeNumberKey(rawNumber)
        if (key.isNotBlank()) {
            recentScreeningHints[key] = verdict to System.currentTimeMillis()
        }
    }

    fun consumeScreeningHint(rawNumber: String): SpamVerdict? {
        val key = CallAssistantConfig.normalizeNumberKey(rawNumber)
        if (key.isBlank()) return null
        val entry = recentScreeningHints.remove(key) ?: return null
        return if (System.currentTimeMillis() - entry.second < 60_000L) entry.first else null
    }

    fun registerPendingMission(mission: CallMission) {
        val key = CallAssistantConfig.normalizeNumberKey(mission.targetNumber)
        if (key.isNotBlank()) {
            pendingMissions[key] = mission
        }
        lastSubmittedMission = mission
    }

    fun consumePendingMission(number: String): CallMission? {
        val key = CallAssistantConfig.normalizeNumberKey(number)
        val exact = if (key.isNotBlank()) pendingMissions.remove(key) else null
        if (exact != null) {
            if (lastSubmittedMission?.id == exact.id) lastSubmittedMission = null
            return exact
        }
        val fallback = lastSubmittedMission
        if (fallback != null && System.currentTimeMillis() - fallback.createdAt < 45_000L) {
            lastSubmittedMission = null
            return fallback
        }
        return null
    }

    fun stopConflictingVoiceCapture(context: Context?) {
        val ctx = context?.applicationContext ?: appContextRef ?: return
        runCatching { VoiceSessionManager.stop(ctx) }
        runCatching { ctx.stopService(Intent(ctx, WakeService::class.java)) }
    }

    fun onCallAdded(context: Context, call: Call) {
        val appCtx = context.applicationContext
        appContextRef = appCtx
        isFallbackSession = false
        fallbackOutboundAutoStartJob?.cancel()
        fallbackOutboundAutoStartJob = null
        activeCall = call

        val rawNumber = call.details?.handle?.schemeSpecificPart?.trim().orEmpty()
        val direction = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            call.details?.callDirection == Call.Details.DIRECTION_OUTGOING
        ) {
            CallDirection.OUT
        } else {
            val state = mapCallState(call)
            if (state == LiveCallPhase.DIALING) CallDirection.OUT else CallDirection.IN
        }

        val resolvedContact = resolveContactName(appCtx, rawNumber)
        val isKnown = !resolvedContact.isNullOrBlank()
        val mission = if (direction == CallDirection.OUT) consumePendingMission(rawNumber) else null
        val screeningHint = if (direction == CallDirection.IN) consumeScreeningHint(rawNumber) else null
        val settings = CallAssistantConfig.getFastSnapshot(appCtx)

        if (direction == CallDirection.IN) {
            val spamVerdict = evaluateAutoCutIncomingSpam(appCtx, rawNumber, isKnown, settings)
            if (spamVerdict != null) {
                Log.i(TAG, "Auto-cutting detected spam incoming call: $rawNumber (${spamVerdict.reason})")
                runCatching { call.reject(false, null) }
                if (!wasRecentlyBlockedByScreener(rawNumber)) {
                    recordScreenerBlockedNumber(rawNumber)
                    scope.launch(Dispatchers.IO) {
                        runCatching {
                            CallMemoryRepository.getInstance(appCtx).logScreenedCall(
                                number = rawNumber.ifBlank { "Private / Hidden" },
                                contactName = resolvedContact,
                                decision = SpamDecision.REJECT,
                                score = spamVerdict.score,
                                reason = "Auto-cut spam: ${spamVerdict.reason}"
                            )
                        }
                    }
                }
                activeCall = null
                return
            }
        }

        val isSpecial = direction == CallDirection.IN && CallAssistantConfig.isSpecialNumber(rawNumber, settings.specialNumbers)
        val isIgnoredUnknown = direction == CallDirection.IN && !isKnown && !isSpecial && settings.ignoreUnknownCalls
        val sessionId = mission?.id ?: "call_${UUID.randomUUID().toString().take(10)}"

        val initialPhase = mapCallState(call)
        val initialAiControl = mission != null && settings.speakerAiEnabled && !CallAssistantConfig.isPlayRestrictedMode()

        if (initialAiControl || mission != null) {
            stopConflictingVoiceCapture(appCtx)
        }

        val initialTurns = buildList {
            if (mission != null) {
                add(
                    LiveCallTurn(
                        speaker = CallSpeaker.SYSTEM,
                        text = "AI Mission Active: ${mission.missionPrompt}",
                        intentTag = "MISSION"
                    )
                )
            }
            if (isSpecial) {
                add(
                    LiveCallTurn(
                        speaker = CallSpeaker.SYSTEM,
                        text = "Special Number (VIP) — Two never auto-answers; ring directly for you.",
                        intentTag = "SPECIAL_VIP"
                    )
                )
            } else if (isIgnoredUnknown) {
                add(
                    LiveCallTurn(
                        speaker = CallSpeaker.SYSTEM,
                        text = "Ignore Unknown Callers is ON — Two will not pick up or react.",
                        intentTag = "IGNORE_UNKNOWN"
                    )
                )
            } else if (screeningHint != null && screeningHint.score >= 30) {
                add(
                    LiveCallTurn(
                        speaker = CallSpeaker.SYSTEM,
                        text = "Screening Alert (score ${screeningHint.score}): ${screeningHint.reason}",
                        intentTag = "SCREEN_HINT"
                    )
                )
            }
        }

        val badge = when {
            mission != null -> "AI Mission"
            isSpecial -> "Special Number (VIP)"
            isIgnoredUnknown -> "Unknown (Two Ignored)"
            screeningHint != null && screeningHint.score >= 35 -> "Suspicious Caller"
            isKnown -> "Saved Contact"
            else -> "Unknown Caller"
        }

        val uiState = LiveCallUiState(
            sessionId = sessionId,
            direction = direction,
            number = rawNumber.ifBlank { "Private / Unknown" },
            contactName = resolvedContact ?: mission?.contactName,
            isKnownContact = isKnown,
            phase = initialPhase,
            startedAt = System.currentTimeMillis(),
            isAiControlling = initialAiControl,
            callerIntentBadge = badge,
            mission = mission,
            turns = initialTurns,
            statusNote = when {
                mission != null -> "Dialing for mission..."
                isSpecial -> "Special number — receive yourself"
                isIgnoredUnknown -> "Unknown ignored — Two won't answer"
                direction == CallDirection.IN -> "Incoming call"
                else -> "Dialing..."
            }
        )
        _liveCall.value = uiState

        if (direction == CallDirection.IN && initialPhase == LiveCallPhase.RINGING) {
            scheduleAutoAnswerIfEligible(appCtx, call, isKnown, rawNumber, settings, screeningHint)
        } else {
            CallNotificationHelper.notifyOngoingCall(appCtx, uiState)
            if (direction == CallDirection.OUT && mission != null) {
                launchLiveCallActivity(appCtx)
            }
            if (initialPhase == LiveCallPhase.ACTIVE) {
                onCallBecameActive(appCtx)
            }
        }
    }

    fun onCallStateChanged(context: Context, call: Call, telecomState: Int) {
        if (activeCall != call) return
        val appCtx = context.applicationContext
        appContextRef = appCtx
        val phase = mapTelecomState(telecomState)
        val cur = _liveCall.value ?: return

        if (phase != LiveCallPhase.RINGING) {
            autoAnswerJob?.cancel()
            autoAnswerJob = null
        }

        val connectedAt = if (phase == LiveCallPhase.ACTIVE && cur.connectedAt == null) {
            System.currentTimeMillis()
        } else {
            cur.connectedAt
        }

        val updated = cur.copy(
            phase = phase,
            connectedAt = connectedAt,
            autoAnswerCountdownSec = if (phase == LiveCallPhase.RINGING) cur.autoAnswerCountdownSec else null,
            statusNote = when (phase) {
                LiveCallPhase.RINGING -> cur.statusNote
                LiveCallPhase.DIALING -> "Ringing ${cur.displayTitle}..."
                LiveCallPhase.ACTIVE -> if (cur.isAiControlling) "Two AI is speaking on call" else "Connected"
                LiveCallPhase.HOLDING -> "On Hold"
                LiveCallPhase.DISCONNECTED -> "Call Ended"
            }
        )
        _liveCall.value = updated

        if (phase == LiveCallPhase.ACTIVE || phase == LiveCallPhase.DIALING || phase == LiveCallPhase.HOLDING) {
            CallNotificationHelper.notifyOngoingCall(appCtx, updated)
        }
        if (phase == LiveCallPhase.ACTIVE) {
            onCallBecameActive(appCtx)
        } else if (phase == LiveCallPhase.DISCONNECTED) {
            CallNotificationHelper.cancelIncomingCallNotification(appCtx)
            CallNotificationHelper.cancelOngoingCallNotification(appCtx)
        }
    }

    fun onCallRemoved(context: Context, call: Call) {
        if (activeCall != call) return
        val appCtx = context.applicationContext
        appContextRef = appCtx
        autoAnswerJob?.cancel()
        autoAnswerJob = null

        val finalState = _liveCall.value?.copy(
            phase = LiveCallPhase.DISCONNECTED,
            isAiSpeaking = false,
            isAiListening = false,
            statusNote = "Call Ended"
        )
        activeCall = null
        aiStartedForSessionId = null
        isFallbackSession = false

        CallNotificationHelper.cancelIncomingCallNotification(appCtx)
        CallNotificationHelper.cancelOngoingCallNotification(appCtx)
        CallAiForegroundService.stop(appCtx)

        if (finalState != null) {
            runCatching { aiController?.onCallDisconnected(finalState) }
            persistCompletedCall(appCtx, finalState)
            _liveCall.value = finalState
        }

        scope.launch {
            delay(2_200L)
            if (activeCall == null && !isFallbackSession) {
                _liveCall.value = null
            }
        }
    }

    // --- Non-ROLE_DIALER Fallback Call Lifecycle ---

    fun onFallbackIncomingRinging(context: Context, incomingNumberRaw: String) {
        if (activeCall != null || inCallServiceBridge != null) return
        val appCtx = context.applicationContext
        appContextRef = appCtx
        isFallbackSession = true
        fallbackAutoAnswerAsAi = false

        val screenedNum = consumeLastScreenedIncomingNumber()
        val rawNumber = incomingNumberRaw.trim().ifBlank { screenedNum }
        val resolvedContact = resolveContactName(appCtx, rawNumber)
        val isKnown = !resolvedContact.isNullOrBlank()
        val screeningHint = if (rawNumber.isNotBlank()) consumeScreeningHint(rawNumber) else null
        val settings = CallAssistantConfig.getFastSnapshot(appCtx)

        val spamVerdict = evaluateAutoCutIncomingSpam(appCtx, rawNumber, isKnown, settings)
        val hasAnswerPerm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ContextCompat.checkSelfPermission(appCtx, Manifest.permission.ANSWER_PHONE_CALLS) == PackageManager.PERMISSION_GRANTED
        } else false

        if (spamVerdict != null && hasAnswerPerm && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val tm = appCtx.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
            @Suppress("DEPRECATION")
            val cutOk = runCatching { tm?.endCall() == true }.getOrDefault(false)
            if (cutOk) {
                isFallbackSession = false
                if (!wasRecentlyBlockedByScreener(rawNumber)) {
                    recordScreenerBlockedNumber(rawNumber)
                    scope.launch(Dispatchers.IO) {
                        runCatching {
                            CallMemoryRepository.getInstance(appCtx).logScreenedCall(
                                number = rawNumber.ifBlank { "Private / Hidden" },
                                contactName = resolvedContact,
                                decision = SpamDecision.REJECT,
                                score = spamVerdict.score,
                                reason = "Auto-cut spam: ${spamVerdict.reason}"
                            )
                        }
                    }
                }
                return
            }
        }

        val isSpecial = CallAssistantConfig.isSpecialNumber(rawNumber, settings.specialNumbers)
        val effectiveKnown = isKnown || (rawNumber.isBlank() && screeningHint == null)
        val isIgnoredUnknown = !effectiveKnown && !isSpecial && settings.ignoreUnknownCalls
        val sessionId = "fb_in_${UUID.randomUUID().toString().take(8)}"

        val turns = buildList {
            if (isSpecial) {
                add(
                    LiveCallTurn(
                        speaker = CallSpeaker.SYSTEM,
                        text = "Special Number (VIP) — Two never auto-answers; ring directly for you.",
                        intentTag = "SPECIAL_VIP"
                    )
                )
            } else if (isIgnoredUnknown) {
                add(
                    LiveCallTurn(
                        speaker = CallSpeaker.SYSTEM,
                        text = "Ignore Unknown Callers is ON — Two will not pick up or react.",
                        intentTag = "IGNORE_UNKNOWN"
                    )
                )
            } else if (screeningHint != null && screeningHint.score >= 30) {
                add(
                    LiveCallTurn(
                        speaker = CallSpeaker.SYSTEM,
                        text = "Screening Alert (score ${screeningHint.score}): ${screeningHint.reason}",
                        intentTag = "SCREEN_HINT"
                    )
                )
            }
        }

        val state = LiveCallUiState(
            sessionId = sessionId,
            direction = CallDirection.IN,
            number = rawNumber.ifBlank { if (screeningHint != null) "Unknown Caller" else "Incoming Call" },
            contactName = resolvedContact,
            isKnownContact = effectiveKnown,
            phase = LiveCallPhase.RINGING,
            startedAt = System.currentTimeMillis(),
            isAiControlling = false,
            callerIntentBadge = when {
                isSpecial -> "Special Number (VIP)"
                isIgnoredUnknown -> "Unknown (Two Ignored)"
                screeningHint != null && screeningHint.score >= 35 -> "Suspicious Caller"
                isKnown -> "Saved Contact"
                screeningHint != null -> "Unknown Caller"
                else -> "Incoming Call"
            },
            turns = turns,
            statusNote = when {
                isSpecial -> "Special number — receive yourself"
                isIgnoredUnknown -> "Unknown ignored — Two won't answer"
                else -> "Incoming call (Fallback Monitor)"
            }
        )
        _liveCall.value = state
        if (!isSpecial && !isIgnoredUnknown) {
            CallNotificationHelper.notifyIncomingCall(appCtx, state)
        }

        if (hasAnswerPerm && !isSpecial && !isIgnoredUnknown) {
            scheduleFallbackAutoAnswer(
                context = appCtx,
                sessionId = sessionId,
                isKnownContact = state.isKnownContact,
                rawNumber = rawNumber,
                settings = settings,
                screeningHint = screeningHint
            )
        }
    }

    fun onFallbackCallOffhook(context: Context) {
        if (activeCall != null || inCallServiceBridge != null) return
        val appCtx = context.applicationContext
        appContextRef = appCtx
        autoAnswerJob?.cancel()
        autoAnswerJob = null

        val existing = _liveCall.value
        if (existing != null && existing.direction == CallDirection.IN && isFallbackSession) {
            val aiControl = fallbackAutoAnswerAsAi && !CallAssistantConfig.isPlayRestrictedMode()
            val updated = existing.copy(
                phase = LiveCallPhase.ACTIVE,
                connectedAt = existing.connectedAt ?: System.currentTimeMillis(),
                isAiControlling = aiControl,
                autoAnswerCountdownSec = null,
                statusNote = if (aiControl) "Two AI speaking on call" else "Connected"
            )
            _liveCall.value = updated
            CallNotificationHelper.cancelIncomingCallNotification(appCtx)
            if (aiControl) {
                stopConflictingVoiceCapture(appCtx)
                CallNotificationHelper.notifyOngoingCall(appCtx, updated)
                launchLiveCallActivity(appCtx)
                onCallBecameActive(appCtx)
            }
            return
        }

        // Outbound mission call placed while Two does not hold ROLE_DIALER
        val pendingMission = lastSubmittedMission?.takeIf {
            System.currentTimeMillis() - it.createdAt < 45_000L
        } ?: pendingMissions.values.firstOrNull()
        if (pendingMission == null) return

        consumePendingMission(pendingMission.targetNumber)
        isFallbackSession = true
        stopConflictingVoiceCapture(appCtx)

        val settings = CallAssistantConfig.getFastSnapshot(appCtx)
        val speakerAiReady = settings.speakerAiEnabled && !CallAssistantConfig.isPlayRestrictedMode()
        val state = LiveCallUiState(
            sessionId = pendingMission.id,
            direction = CallDirection.OUT,
            number = pendingMission.targetNumber,
            contactName = pendingMission.contactName,
            isKnownContact = !pendingMission.contactName.isNullOrBlank(),
            phase = LiveCallPhase.ACTIVE,
            startedAt = System.currentTimeMillis(),
            connectedAt = System.currentTimeMillis(),
            isAiControlling = speakerAiReady,
            callerIntentBadge = "AI Mission (Waiting Pickup)",
            mission = pendingMission,
            turns = listOf(
                LiveCallTurn(
                    speaker = CallSpeaker.SYSTEM,
                    text = "AI Mission Active: ${pendingMission.missionPrompt}",
                    intentTag = "MISSION"
                )
            ),
            statusNote = if (speakerAiReady) "Waiting for caller's Hello..." else "Dialing...",
            waitForCalleeHello = speakerAiReady
        )
        _liveCall.value = state
        CallNotificationHelper.notifyOngoingCall(appCtx, state)
        launchLiveCallActivity(appCtx)

        if (speakerAiReady) {
            fallbackOutboundAutoStartJob?.cancel()
            fallbackOutboundAutoStartJob = scope.launch {
                delay(1_400L)
                val cur = _liveCall.value ?: return@launch
                if (isFallbackSession &&
                    cur.sessionId == pendingMission.id &&
                    cur.phase == LiveCallPhase.ACTIVE &&
                    cur.isAiControlling &&
                    aiStartedForSessionId != cur.sessionId
                ) {
                    onCallBecameActive(appCtx)
                }
            }
        }
    }

    fun onFallbackCallEnded(context: Context) {
        if (activeCall != null) return
        if (!isFallbackSession && _liveCall.value == null) return

        val appCtx = context.applicationContext
        appContextRef = appCtx
        autoAnswerJob?.cancel()
        autoAnswerJob = null
        fallbackOutboundAutoStartJob?.cancel()
        fallbackOutboundAutoStartJob = null

        val finalState = _liveCall.value?.copy(
            phase = LiveCallPhase.DISCONNECTED,
            isAiSpeaking = false,
            isAiListening = false,
            statusNote = "Call Ended"
        )
        isFallbackSession = false
        fallbackAutoAnswerAsAi = false
        aiStartedForSessionId = null

        CallNotificationHelper.cancelIncomingCallNotification(appCtx)
        CallNotificationHelper.cancelOngoingCallNotification(appCtx)
        CallAiForegroundService.stop(appCtx)

        if (finalState != null) {
            runCatching { aiController?.onCallDisconnected(finalState) }
            persistCompletedCall(appCtx, finalState)
            _liveCall.value = finalState
        }

        scope.launch {
            delay(2_200L)
            if (activeCall == null && !isFallbackSession) {
                _liveCall.value = null
            }
        }
    }

    fun launchLiveCallActivity(context: Context) {
        runCatching {
            val intent = Intent(context.applicationContext, LiveCallActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            context.applicationContext.startActivity(intent)
        }.onFailure { err ->
            Log.w(TAG, "Could not launch LiveCallActivity: ${err.message}")
        }
    }

    fun onAudioStateChanged(audioState: CallAudioState?) {
        val cur = _liveCall.value ?: return
        if (audioState == null) return
        val route = when {
            (audioState.route and CallAudioState.ROUTE_BLUETOOTH) != 0 -> CallAudioRouteLabel.BLUETOOTH
            (audioState.route and CallAudioState.ROUTE_SPEAKER) != 0 -> CallAudioRouteLabel.SPEAKER
            (audioState.route and CallAudioState.ROUTE_WIRED_HEADSET) != 0 -> CallAudioRouteLabel.WIRED
            else -> CallAudioRouteLabel.EARPIECE
        }
        _liveCall.value = cur.copy(
            isMuted = audioState.isMuted,
            isSpeakerOn = route == CallAudioRouteLabel.SPEAKER,
            audioRoute = route
        )
    }

    private fun scheduleAutoAnswerIfEligible(
        context: Context,
        call: Call,
        isKnownContact: Boolean,
        rawNumber: String,
        settings: CallAssistantSettings,
        screeningHint: SpamVerdict? = null
    ) {
        autoAnswerJob?.cancel()
        val isSpam = CallAssistantConfig.getBridgeSpamSetFast(context)
            .contains(CallAssistantConfig.normalizeNumberKey(rawNumber))
        val decision = AutoAnswerRuleEngine.evaluate(
            settings = settings,
            isKnownContact = isKnownContact,
            callerNumber = rawNumber,
            isSpamOrBlocked = isSpam,
            isPlayRestricted = CallAssistantConfig.isPlayRestrictedMode()
        )
        if (!decision.shouldAutoAnswer) return

        val effectiveDelay = if (screeningHint != null && screeningHint.score >= 35) {
            decision.delaySeconds.coerceAtMost(2)
        } else {
            decision.delaySeconds
        }

        autoAnswerJob = scope.launch {
            var remaining = effectiveDelay.coerceAtLeast(1)
            while (remaining > 0) {
                val cur = _liveCall.value ?: return@launch
                if (cur.phase != LiveCallPhase.RINGING || activeCall != call) return@launch
                _liveCall.value = cur.copy(
                    autoAnswerCountdownSec = remaining,
                    statusNote = "Two auto-answering in ${remaining}s (${decision.reason})"
                )
                delay(1_000L)
                remaining--
            }
            val cur = _liveCall.value ?: return@launch
            if (cur.phase == LiveCallPhase.RINGING && activeCall == call) {
                appendTurn(
                    speaker = CallSpeaker.SYSTEM,
                    text = "Two auto-answered call: ${decision.reason}",
                    intentTag = "AUTO_ANSWER"
                )
                answerCall(asAi = true, context = context)
            }
        }
    }

    private fun scheduleFallbackAutoAnswer(
        context: Context,
        sessionId: String,
        isKnownContact: Boolean,
        rawNumber: String,
        settings: CallAssistantSettings,
        screeningHint: SpamVerdict?
    ) {
        autoAnswerJob?.cancel()
        val isSpam = if (rawNumber.isNotBlank()) {
            CallAssistantConfig.getBridgeSpamSetFast(context)
                .contains(CallAssistantConfig.normalizeNumberKey(rawNumber))
        } else false

        val decision = AutoAnswerRuleEngine.evaluate(
            settings = settings,
            isKnownContact = isKnownContact,
            callerNumber = rawNumber,
            isSpamOrBlocked = isSpam,
            isPlayRestricted = CallAssistantConfig.isPlayRestrictedMode()
        )
        if (!decision.shouldAutoAnswer) return

        val effectiveDelay = if (screeningHint != null && screeningHint.score >= 35) {
            decision.delaySeconds.coerceAtMost(2)
        } else {
            decision.delaySeconds
        }

        autoAnswerJob = scope.launch {
            var remaining = effectiveDelay.coerceAtLeast(1)
            while (remaining > 0) {
                val cur = _liveCall.value ?: return@launch
                if (cur.phase != LiveCallPhase.RINGING || cur.sessionId != sessionId) return@launch
                _liveCall.value = cur.copy(
                    autoAnswerCountdownSec = remaining,
                    statusNote = "Two auto-answering in ${remaining}s (${decision.reason})"
                )
                delay(1_000L)
                remaining--
            }
            val cur = _liveCall.value ?: return@launch
            if (cur.phase == LiveCallPhase.RINGING && cur.sessionId == sessionId) {
                appendTurn(
                    speaker = CallSpeaker.SYSTEM,
                    text = "Two auto-answered call: ${decision.reason}",
                    intentTag = "AUTO_ANSWER"
                )
                answerCall(asAi = true, context = context)
            }
        }
    }

    private fun onCallBecameActive(context: Context) {
        val cur = _liveCall.value ?: return
        if (!cur.isAiControlling) return
        if (aiStartedForSessionId == cur.sessionId) return
        aiStartedForSessionId = cur.sessionId

        stopConflictingVoiceCapture(context)
        CallAiForegroundService.start(context, cur.displayTitle)
        if (CallAssistantConfig.getFastSnapshot(context).speakerAiEnabled) {
            setSpeakerEnabled(true, context)
        }
        aiController?.onCallConnectedForAi(context.applicationContext, cur)
    }

    fun startAiOnActiveCall(context: Context? = null) {
        val ctx = context?.applicationContext ?: appContextRef
        fallbackOutboundAutoStartJob?.cancel()
        fallbackOutboundAutoStartJob = null
        val cur = _liveCall.value ?: return
        if (CallAssistantConfig.isPlayRestrictedMode()) return
        if (ctx != null) stopConflictingVoiceCapture(ctx)

        val updated = cur.copy(
            phase = if (cur.phase == LiveCallPhase.DIALING) LiveCallPhase.ACTIVE else cur.phase,
            connectedAt = cur.connectedAt ?: System.currentTimeMillis(),
            isAiControlling = true,
            waitForCalleeHello = false,
            callerIntentBadge = if (cur.mission != null) "AI Mission" else "Two AI Active",
            statusNote = "Two AI is speaking on call"
        )
        _liveCall.value = updated
        aiStartedForSessionId = null
        if (ctx != null) {
            CallNotificationHelper.notifyOngoingCall(ctx, updated)
            onCallBecameActive(ctx)
        }
    }

    @SuppressLint("MissingPermission")
    fun answerCall(asAi: Boolean = false, context: Context? = null) {
        autoAnswerJob?.cancel()
        autoAnswerJob = null
        val ctx = context?.applicationContext ?: appContextRef
        if (asAi && ctx != null) {
            stopConflictingVoiceCapture(ctx)
        }

        val cur = _liveCall.value
        val aiAllowed = asAi && !CallAssistantConfig.isPlayRestrictedMode()
        if (cur != null) {
            _liveCall.value = cur.copy(
                isAiControlling = aiAllowed,
                autoAnswerCountdownSec = null,
                callerIntentBadge = if (aiAllowed) "AI Screening" else "Human Call",
                statusNote = if (aiAllowed) "Answering with Two AI..." else "Answering..."
            )
        }

        val call = activeCall
        if (call != null) {
            runCatching {
                call.answer(VideoProfile.STATE_AUDIO_ONLY)
            }.onFailure { err ->
                Log.e(TAG, "Failed to answer call: ${err.message}")
            }
            return
        }

        // Fallback answer using TelecomManager.acceptRingingCall() on Android 8+
        if (ctx != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val granted = ContextCompat.checkSelfPermission(
                ctx,
                Manifest.permission.ANSWER_PHONE_CALLS
            ) == PackageManager.PERMISSION_GRANTED
            if (granted) {
                fallbackAutoAnswerAsAi = aiAllowed
                val tm = ctx.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
                runCatching { tm?.acceptRingingCall() }.onFailure { err ->
                    Log.e(TAG, "Fallback acceptRingingCall failed: ${err.message}")
                }
            } else {
                Log.w(TAG, "Cannot fallback-answer: ANSWER_PHONE_CALLS not granted")
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun rejectOrHangupCall(context: Context? = null) {
        autoAnswerJob?.cancel()
        autoAnswerJob = null
        fallbackOutboundAutoStartJob?.cancel()
        fallbackOutboundAutoStartJob = null
        val ctx = context?.applicationContext ?: appContextRef
        if (ctx != null) {
            CallNotificationHelper.cancelIncomingCallNotification(ctx)
            CallNotificationHelper.cancelOngoingCallNotification(ctx)
        }

        val call = activeCall
        val cur = _liveCall.value
        if (call != null) {
            runCatching {
                if (cur?.phase == LiveCallPhase.RINGING) {
                    call.reject(false, null)
                } else {
                    call.disconnect()
                }
            }.onFailure { err ->
                Log.e(TAG, "Failed to hangup/reject call: ${err.message}")
            }
            return
        }

        if (ctx != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val granted = ContextCompat.checkSelfPermission(
                ctx,
                Manifest.permission.ANSWER_PHONE_CALLS
            ) == PackageManager.PERMISSION_GRANTED
            if (granted) {
                val tm = ctx.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
                @Suppress("DEPRECATION")
                runCatching { tm?.endCall() }.onFailure { err ->
                    Log.e(TAG, "Fallback endCall failed: ${err.message}")
                }
            }
        }
    }

    fun takeOverCall(context: Context? = null) {
        val ctx = context?.applicationContext ?: appContextRef
        autoAnswerJob?.cancel()
        autoAnswerJob = null
        fallbackOutboundAutoStartJob?.cancel()
        fallbackOutboundAutoStartJob = null

        val cur = _liveCall.value ?: return
        val updated = cur.copy(
            isAiControlling = false,
            isAiSpeaking = false,
            isAiListening = false,
            autoAnswerCountdownSec = null,
            callerIntentBadge = "Boss Active",
            statusNote = "You took over the call"
        )
        _liveCall.value = updated
        appendTurn(
            speaker = CallSpeaker.SYSTEM,
            text = "Boss took over the call manually.",
            intentTag = "TAKEOVER"
        )
        setSpeakerEnabled(false, ctx)
        setMuted(false, ctx)
        runCatching { aiController?.onBossTookOverCall() }
        if (ctx != null) {
            CallAiForegroundService.stop(ctx)
        }
        if (ctx != null && updated.phase == LiveCallPhase.ACTIVE) {
            CallNotificationHelper.notifyOngoingCall(ctx, _liveCall.value ?: updated)
        }
    }

    fun toggleMute() {
        val cur = _liveCall.value ?: return
        setMuted(!cur.isMuted)
    }

    fun setMuted(muted: Boolean, context: Context? = null) {
        val ctx = context?.applicationContext ?: appContextRef
        val bridge = inCallServiceBridge
        if (bridge != null) {
            runCatching { bridge.setMuted(muted) }
        } else if (ctx != null) {
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            runCatching { am?.isMicrophoneMute = muted }
        }
        val cur = _liveCall.value ?: return
        _liveCall.value = cur.copy(isMuted = muted)
    }

    fun toggleSpeaker() {
        val cur = _liveCall.value ?: return
        setSpeakerEnabled(!cur.isSpeakerOn)
    }

    fun setSpeakerEnabled(enabled: Boolean, context: Context? = null) {
        val ctx = context?.applicationContext ?: appContextRef
        val bridge = inCallServiceBridge
        if (bridge != null) {
            val route = if (enabled) CallAudioState.ROUTE_SPEAKER else CallAudioState.ROUTE_WIRED_OR_EARPIECE
            runCatching { bridge.setAudioRoute(route) }
        } else if (ctx != null) {
            applySystemSpeakerphone(ctx, enabled)
        }
        val cur = _liveCall.value ?: return
        _liveCall.value = cur.copy(
            isSpeakerOn = enabled,
            audioRoute = if (enabled) CallAudioRouteLabel.SPEAKER else CallAudioRouteLabel.EARPIECE
        )
    }

    @Suppress("DEPRECATION")
    private fun applySystemSpeakerphone(context: Context, enabled: Boolean) {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (enabled) {
                    val speaker = am.availableCommunicationDevices.firstOrNull {
                        it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                    }
                    if (speaker != null) {
                        am.setCommunicationDevice(speaker)
                    } else {
                        am.isSpeakerphoneOn = true
                    }
                } else {
                    am.clearCommunicationDevice()
                    am.isSpeakerphoneOn = false
                }
            } else {
                am.isSpeakerphoneOn = enabled
            }
        }
    }

    fun sendDtmf(digit: Char) {
        val call = activeCall ?: return
        runCatching {
            call.playDtmfTone(digit)
            call.stopDtmfTone()
        }
    }

    fun updateAiActivity(speaking: Boolean? = null, listening: Boolean? = null, intentBadge: String? = null, urgency: String? = null) {
        val cur = _liveCall.value ?: return
        _liveCall.value = cur.copy(
            isAiSpeaking = speaking ?: cur.isAiSpeaking,
            isAiListening = listening ?: cur.isAiListening,
            callerIntentBadge = intentBadge ?: cur.callerIntentBadge,
            urgency = urgency ?: cur.urgency
        )
    }

    fun appendTurn(speaker: String, text: String, intentTag: String? = null) {
        val clean = text.trim()
        if (clean.isBlank()) return
        val cur = _liveCall.value ?: return
        val nextTurns = (cur.turns + LiveCallTurn(speaker = speaker, text = clean, intentTag = intentTag)).takeLast(40)
        _liveCall.value = cur.copy(turns = nextTurns)
    }

    fun escalateUrgentCall(context: Context, callerSpeech: String) {
        val cur = _liveCall.value ?: return
        val updated = cur.copy(
            urgency = CallUrgency.URGENT,
            callerIntentBadge = "URGENT • Alerting Boss",
            statusNote = "Urgent call! Alerting you to take over"
        )
        _liveCall.value = updated
        appendTurn(
            speaker = CallSpeaker.SYSTEM,
            text = "URGENT alert triggered for Boss: \"$callerSpeech\"",
            intentTag = "URGENT"
        )
        CallNotificationHelper.notifyUrgentTakeoverAlert(context.applicationContext, updated, callerSpeech)
    }

    fun markLiveCallerSpamAndHangup(context: Context, reason: String) {
        val cur = _liveCall.value ?: return
        val number = cur.number
        _liveCall.value = cur.copy(
            callerIntentBadge = "Spam Blocked",
            statusNote = "Spam detected — disconnecting"
        )
        appendTurn(
            speaker = CallSpeaker.SYSTEM,
            text = "Flagged as spam ($reason) and blocked future calls.",
            intentTag = "SPAM"
        )
        scope.launch(Dispatchers.IO) {
            if (number.isNotBlank() && number != "Private / Unknown" && number != "Unknown Caller" && number != "Incoming Call") {
                CallAssistantConfig.markBridgeSpamFast(context.applicationContext, number, true)
                CallAssistantConfig.addBlockListNumber(context.applicationContext, number)
            }
        }
        rejectOrHangupCall(context.applicationContext)
    }

    fun startBridgeLiveSession(context: Context, request: OutboundAiCallRequest) {
        val appCtx = context.applicationContext
        appContextRef = appCtx
        isFallbackSession = false
        val mission = CallMission(
            id = request.sessionId,
            targetNumber = request.targetNumber,
            contactName = request.contactName,
            missionPrompt = request.mission,
            bossName = request.bossName,
            introLine = request.introLine,
            language = request.language
        )
        val state = LiveCallUiState(
            sessionId = request.sessionId,
            direction = CallDirection.OUT,
            number = request.targetNumber,
            contactName = request.contactName,
            isKnownContact = !request.contactName.isNullOrBlank(),
            phase = LiveCallPhase.ACTIVE,
            startedAt = System.currentTimeMillis(),
            connectedAt = System.currentTimeMillis(),
            isAiControlling = true,
            callerIntentBadge = "Voice Bridge • HD Audio",
            mission = mission,
            turns = listOf(
                LiveCallTurn(
                    speaker = CallSpeaker.SYSTEM,
                    text = "Voice Bridge active — HD two-way call audio handled on bridge server. Live transcript will stream below.",
                    intentTag = "BRIDGE_HD"
                )
            ),
            statusNote = "Bridge calling ${request.contactName ?: request.targetNumber}..."
        )
        _liveCall.value = state
        launchLiveCallActivity(appCtx)
    }

    fun completeBridgeLiveSession(sessionId: String, summary: String) {
        val cur = _liveCall.value ?: return
        if (cur.sessionId != sessionId && !cur.callerIntentBadge.contains("Bridge")) return
        _liveCall.value = cur.copy(
            phase = LiveCallPhase.DISCONNECTED,
            isAiSpeaking = false,
            isAiListening = false,
            statusNote = summary.ifBlank { "Bridge call completed" }
        )
        scope.launch {
            delay(2_200L)
            if (_liveCall.value?.phase == LiveCallPhase.DISCONNECTED) {
                _liveCall.value = null
            }
        }
    }

    private fun persistCompletedCall(context: Context, finalState: LiveCallUiState) {
        scope.launch(Dispatchers.IO) {
            runCatching {
                val handledBy = when {
                    finalState.isAiControlling || finalState.turns.any { it.speaker == CallSpeaker.TWO } -> CallHandledBy.TWO_AI
                    finalState.connectedAt == null && finalState.direction == CallDirection.IN -> CallHandledBy.MISSED
                    else -> CallHandledBy.BOSS
                }
                val callerNotes = finalState.turns
                    .filter { it.speaker == CallSpeaker.CALLER }
                    .map { it.text }
                val twoReplies = finalState.turns
                    .filter { it.speaker == CallSpeaker.TWO }
                    .map { it.text }
                val capturedOutcome = finalState.turns
                    .lastOrNull { it.intentTag == "MISSION_DONE" }
                    ?.text
                    ?.removePrefix("Captured outcome: ")
                    ?.trim()
                val summary = when {
                    !capturedOutcome.isNullOrBlank() ->
                        "${finalState.displayTitle}: $capturedOutcome"
                    callerNotes.isNotEmpty() ->
                        "${finalState.displayTitle}: \"${callerNotes.last()}\"" +
                            if (twoReplies.isNotEmpty()) " • Two replied: \"${twoReplies.last()}\"" else ""
                    finalState.mission != null ->
                        "Outbound mission (${finalState.mission.missionPrompt})"
                    handledBy == CallHandledBy.MISSED ->
                        "Missed call from ${finalState.displayTitle}"
                    else ->
                        "Call with ${finalState.displayTitle}"
                }

                val bridgeResult = BridgeCallResult(
                    sessionId = finalState.sessionId,
                    direction = finalState.direction,
                    number = finalState.number,
                    contactName = finalState.contactName,
                    startedAt = finalState.startedAt,
                    endedAt = System.currentTimeMillis(),
                    handledBy = handledBy,
                    turns = finalState.turns.map {
                        BridgeTurnPayload(ts = it.ts, speaker = it.speaker, text = it.text, mood = it.intentTag ?: "neutral")
                    },
                    summary = summary,
                    urgency = finalState.urgency,
                    notes = if (callerNotes.isNotEmpty() && handledBy == CallHandledBy.TWO_AI) {
                        listOf(
                            BridgeNotePayload(
                                text = callerNotes.joinToString(" | "),
                                type = CallNoteType.MESSAGE,
                                isRead = false
                            )
                        )
                    } else emptyList()
                )
                val detail = CallMemoryRepository.getInstance(context).saveBridgeResult(bridgeResult)
                if (handledBy == CallHandledBy.TWO_AI || finalState.urgency == CallUrgency.URGENT) {
                    CallNotificationHelper.notifyCallResult(context, detail)
                }
            }.onFailure { err ->
                Log.w(TAG, "Failed saving call session: ${err.message}")
            }
        }
    }

    @SuppressLint("Range")
    fun resolveContactName(context: Context, rawNumber: String): String? {
        if (rawNumber.isBlank()) return null
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) return null

        return runCatching {
            val uri = Uri.withAppendedPath(
                ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
                Uri.encode(rawNumber)
            )
            context.contentResolver.query(
                uri,
                arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0)?.takeIf { it.isNotBlank() } else null
            }
        }.getOrNull()
    }

    private fun mapCallState(call: Call): LiveCallPhase {
        val state = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            call.details.state
        } else {
            @Suppress("DEPRECATION")
            call.state
        }
        return mapTelecomState(state)
    }

    fun mapTelecomState(state: Int): LiveCallPhase {
        return when (state) {
            Call.STATE_RINGING -> LiveCallPhase.RINGING
            Call.STATE_NEW, Call.STATE_DIALING, Call.STATE_CONNECTING, Call.STATE_SELECT_PHONE_ACCOUNT -> LiveCallPhase.DIALING
            Call.STATE_HOLDING -> LiveCallPhase.HOLDING
            Call.STATE_DISCONNECTED, Call.STATE_DISCONNECTING -> LiveCallPhase.DISCONNECTED
            else -> LiveCallPhase.ACTIVE
        }
    }
}
