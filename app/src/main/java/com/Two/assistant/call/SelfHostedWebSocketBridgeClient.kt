package com.Two.assistant.call

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Phase 4 — Self-Hosted WebSocket + HTTP Bridge Client & Hybrid Router.
 *
 * Allows connecting Two to any free self-hosted Node/Python voice bridge (or second-phone relay)
 * when `bridgeWsUrl` is configured, while falling back seamlessly to 100% Free On-Device
 * Speakerphone AI when unconfigured.
 */
class SelfHostedWebSocketBridgeClient(
    private val context: Context,
    private val okHttpClient: OkHttpClient = defaultHttpClient
) : BridgeClient {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var activeSocket: WebSocket? = null

    @Volatile
    private var connectedUrl: String? = null

    @Volatile
    private var isSocketOpen: Boolean = false

    fun ensureSocketConnected(wsUrl: String): Boolean {
        val normalized = normalizeWsUrl(wsUrl)
        if (normalized.isBlank()) return false
        if (isSocketOpen && connectedUrl == normalized && activeSocket != null) {
            return true
        }
        closeSocket()
        connectedUrl = normalized
        val req = Request.Builder().url(normalized).build()
        activeSocket = okHttpClient.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                isSocketOpen = true
                Log.d(TAG, "Bridge WebSocket connected: $normalized")
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                handleIncomingMessage(text)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                isSocketOpen = false
                if (activeSocket == webSocket) activeSocket = null
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                isSocketOpen = false
                if (activeSocket == webSocket) activeSocket = null
                Log.w(TAG, "Bridge WebSocket failure: ${t.message}")
            }
        })
        return true
    }

    fun closeSocket() {
        isSocketOpen = false
        runCatching { activeSocket?.close(1000, "Client closing") }
        activeSocket = null
        connectedUrl = null
    }

    suspend fun connectIfConfigured(): Boolean {
        val settings = CallAssistantConfig.getSettings(context)
        val rawUrl = settings.bridgeWsUrl.trim()
        if (rawUrl.isBlank()) return false
        val wsUrl = normalizeWsUrl(rawUrl)
        if (wsUrl.startsWith("ws://") || wsUrl.startsWith("wss://")) {
            ensureSocketConnected(wsUrl)
        }
        return syncSettings(settings)
    }

    suspend fun testConnection(rawUrl: String): Pair<Boolean, String> = kotlinx.coroutines.withContext(Dispatchers.IO) {
        val clean = rawUrl.trim()
        if (clean.isBlank()) {
            return@withContext false to "Enter your Bridge Server URL first (e.g. https://your-bridge.onrender.com or ws://192.168.1.10:3000)."
        }
        val healthUrl = normalizeHttpEndpoint(clean, "health")
        if (healthUrl.isBlank()) {
            return@withContext false to "Invalid Bridge URL."
        }
        val httpResult = runCatching {
            val req = Request.Builder().url(healthUrl).get().build()
            okHttpClient.newCall(req).execute().use { resp ->
                val code = resp.code
                val body = resp.body?.string().orEmpty()
                Triple(resp.isSuccessful, code, body)
            }
        }
        val (ok, code, body) = httpResult.getOrElse { err ->
            return@withContext false to "Cannot reach $healthUrl (${err.message ?: "connection failed"})."
        }
        if (!ok) {
            return@withContext false to "Bridge returned HTTP $code from $healthUrl."
        }
        val wsUrl = normalizeWsUrl(clean)
        if (wsUrl.startsWith("ws://") || wsUrl.startsWith("wss://")) {
            ensureSocketConnected(wsUrl)
        }
        val json = runCatching { JSONObject(body) }.getOrNull()
        val detail = if (json != null) {
            val stt = if (json.optBoolean("groq", false)) "Groq OK" else "Groq key missing"
            val tts = if (json.optBoolean("gemini", false)) "Gemini TTS OK" else "Gemini key missing"
            val twilio = if (json.optBoolean("twilio", false)) "Twilio Ready" else "Web Simulator Only"
            "Bridge Connected ($stt • $tts • $twilio)"
        } else {
            "Bridge Connected (HTTP $code)"
        }
        true to detail
    }

    override suspend fun startOutbound(request: OutboundAiCallRequest): BridgeCallAck {
        val settings = CallAssistantConfig.getSettings(context)
        val rawUrl = settings.bridgeWsUrl.trim()
        if (rawUrl.isBlank()) {
            return BridgeCallAck(
                accepted = false,
                sessionId = request.sessionId,
                message = "Bridge URL not configured; using on-device Speakerphone AI.",
                isStub = true
            )
        }

        val payload = buildOutboundPayload(request)
        val wsUrl = normalizeWsUrl(rawUrl)
        if (wsUrl.startsWith("ws://") || wsUrl.startsWith("wss://")) {
            ensureSocketConnected(wsUrl)
            val sent = activeSocket?.send(payload.toString()) == true
            if (sent) {
                return BridgeCallAck(
                    accepted = true,
                    sessionId = request.sessionId,
                    message = "Outbound AI call dispatched to self-hosted bridge for ${request.contactName ?: request.targetNumber}."
                )
            }
        }

        // HTTP fallback endpoint (/outbound)
        val httpEndpoint = normalizeHttpEndpoint(rawUrl, "outbound")
        if (httpEndpoint.isNotBlank()) {
            val httpOk = postJson(httpEndpoint, payload)
            if (httpOk) {
                return BridgeCallAck(
                    accepted = true,
                    sessionId = request.sessionId,
                    message = "Outbound AI call accepted by HTTP bridge for ${request.contactName ?: request.targetNumber}."
                )
            }
        }

        return BridgeCallAck(
            accepted = false,
            sessionId = request.sessionId,
            message = "Could not reach self-hosted bridge at $rawUrl."
        )
    }

    override suspend fun syncSettings(settings: CallAssistantSettings): Boolean {
        val rawUrl = settings.bridgeWsUrl.trim()
        if (rawUrl.isBlank()) return false
        val payload = buildSyncSettingsPayload(settings)
        val wsUrl = normalizeWsUrl(rawUrl)
        if (wsUrl.startsWith("ws://") || wsUrl.startsWith("wss://")) {
            ensureSocketConnected(wsUrl)
            if (activeSocket?.send(payload.toString()) == true) return true
        }
        val httpEndpoint = normalizeHttpEndpoint(rawUrl, "sync-settings")
        return if (httpEndpoint.isNotBlank()) postJson(httpEndpoint, payload) else false
    }

    override suspend fun sendSpamFeedback(number: String, sessionId: String, isSpam: Boolean): Boolean {
        val rawUrl = CallAssistantConfig.getSettings(context).bridgeWsUrl.trim()
        if (rawUrl.isBlank()) return true
        val payload = buildSpamFeedbackPayload(number, sessionId, isSpam)
        if (isSocketOpen && activeSocket?.send(payload.toString()) == true) {
            return true
        }
        val httpEndpoint = normalizeHttpEndpoint(rawUrl, "mark-spam")
        return if (httpEndpoint.isNotBlank()) postJson(httpEndpoint, payload) else false
    }

    fun handleIncomingMessage(rawJson: String) {
        val parsed = parseIncomingBridgeEvent(rawJson) ?: return
        when (parsed) {
            is IncomingBridgeEvent.CallResult -> {
                scope.launch {
                    BridgeRegistry.eventSink?.onBridgeCallResult(parsed.result)
                }
            }
            is IncomingBridgeEvent.MarkSpam -> {
                scope.launch {
                    BridgeRegistry.eventSink?.onMarkSpam(parsed.number, parsed.isSpam, parsed.reason)
                }
            }
            is IncomingBridgeEvent.LiveTranscript -> {
                TwoCallStateManager.appendTurn(
                    speaker = parsed.speaker,
                    text = parsed.text,
                    intentTag = parsed.intentTag
                )
            }
        }
    }

    private fun postJson(url: String, json: JSONObject): Boolean {
        return runCatching {
            val req = Request.Builder()
                .url(url)
                .addHeader("Content-Type", "application/json")
                .post(json.toString().toRequestBody("application/json".toMediaType()))
                .build()
            okHttpClient.newCall(req).execute().use { resp -> resp.isSuccessful }
        }.getOrDefault(false)
    }

    sealed class IncomingBridgeEvent {
        data class CallResult(val result: BridgeCallResult) : IncomingBridgeEvent()
        data class MarkSpam(val number: String, val isSpam: Boolean, val reason: String) : IncomingBridgeEvent()
        data class LiveTranscript(val speaker: String, val text: String, val intentTag: String?) : IncomingBridgeEvent()
    }

    companion object {
        private const val TAG = "SelfHostedBridge"

        private val defaultHttpClient = OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .pingInterval(25, TimeUnit.SECONDS)
            .build()

        fun normalizeWsUrl(raw: String): String {
            val clean = raw.trim()
            if (clean.isBlank()) return ""
            return when {
                clean.startsWith("ws://", ignoreCase = true) || clean.startsWith("wss://", ignoreCase = true) -> clean
                clean.startsWith("https://", ignoreCase = true) -> "wss://" + clean.removePrefix("https://")
                clean.startsWith("http://", ignoreCase = true) -> "ws://" + clean.removePrefix("http://")
                else -> "wss://$clean"
            }
        }

        fun normalizeHttpEndpoint(raw: String, pathSuffix: String): String {
            val clean = raw.trim().trimEnd('/')
            if (clean.isBlank()) return ""
            val base = when {
                clean.startsWith("wss://", ignoreCase = true) -> "https://" + clean.removePrefix("wss://")
                clean.startsWith("ws://", ignoreCase = true) -> "http://" + clean.removePrefix("ws://")
                clean.startsWith("http://", ignoreCase = true) || clean.startsWith("https://", ignoreCase = true) -> clean
                else -> "https://$clean"
            }.removeSuffix("/ws")
            return "$base/$pathSuffix"
        }

        fun buildOutboundPayload(request: OutboundAiCallRequest): JSONObject {
            return JSONObject().apply {
                put("type", "start_outbound")
                put("session_id", request.sessionId)
                put("target_number", request.targetNumber)
                put("contact_name", request.contactName ?: "")
                put("mission", request.mission)
                put("boss_name", request.bossName)
                put("intro_line", request.introLine)
                put("language", request.language)
                put("bridge_number", request.bridgeNumber)
            }
        }

        fun buildSyncSettingsPayload(settings: CallAssistantSettings): JSONObject {
            return JSONObject().apply {
                put("type", "sync_settings")
                put("boss_name", settings.bossName)
                put("intro_line", settings.introLine)
                put("language", settings.language)
                put("auto_answer_mode", settings.autoAnswerMode)
                put("owner_busy_active", settings.ownerBusyActive)
                put("owner_busy_status", settings.ownerBusyStatus)
                put("allow_list", JSONArray(settings.allowList))
                put("block_list", JSONArray(settings.blockList))
                put("special_numbers", JSONArray(settings.specialNumbers))
                put("ignore_unknown_calls", settings.ignoreUnknownCalls)
                put("auto_cut_spam", settings.autoCutSpam)
            }
        }

        fun buildSpamFeedbackPayload(number: String, sessionId: String, isSpam: Boolean): JSONObject {
            return JSONObject().apply {
                put("type", "mark_spam")
                put("number", number)
                put("session_id", sessionId)
                put("is_spam", isSpam)
            }
        }

        fun parseIncomingBridgeEvent(rawJson: String): IncomingBridgeEvent? {
            val obj = runCatching { JSONObject(rawJson) }.getOrNull() ?: return null
            val type = obj.optString("type", "").trim().lowercase()
            return when (type) {
                "call_result" -> {
                    val turnsArr = obj.optJSONArray("turns") ?: JSONArray()
                    val turns = (0 until turnsArr.length()).mapNotNull { i ->
                        val t = turnsArr.optJSONObject(i) ?: return@mapNotNull null
                        BridgeTurnPayload(
                            ts = t.optLong("ts", System.currentTimeMillis()),
                            speaker = t.optString("speaker", CallSpeaker.CALLER),
                            text = t.optString("text", ""),
                            mood = t.optString("mood", "neutral")
                        )
                    }
                    val notesArr = obj.optJSONArray("notes") ?: JSONArray()
                    val notes = (0 until notesArr.length()).mapNotNull { i ->
                        val n = notesArr.optJSONObject(i) ?: return@mapNotNull null
                        BridgeNotePayload(
                            text = n.optString("text", ""),
                            type = n.optString("type", CallNoteType.MESSAGE),
                            isRead = n.optBoolean("is_read", false)
                        )
                    }
                    IncomingBridgeEvent.CallResult(
                        BridgeCallResult(
                            sessionId = obj.optString("session_id", "bridge_${System.currentTimeMillis()}"),
                            direction = obj.optString("direction", CallDirection.IN),
                            number = obj.optString("number", ""),
                            contactName = obj.optString("contact_name", "").takeIf { it.isNotBlank() },
                            startedAt = obj.optLong("started_at", System.currentTimeMillis()),
                            endedAt = if (obj.has("ended_at")) obj.optLong("ended_at") else System.currentTimeMillis(),
                            handledBy = obj.optString("handled_by", CallHandledBy.TWO_AI),
                            turns = turns,
                            summary = obj.optString("summary", ""),
                            urgency = obj.optString("urgency", CallUrgency.NORMAL),
                            notes = notes,
                            spamFlag = obj.optBoolean("spam_flag", false)
                        )
                    )
                }
                "mark_spam" -> {
                    val number = obj.optString("number", "").trim()
                    if (number.isBlank()) return null
                    IncomingBridgeEvent.MarkSpam(
                        number = number,
                        isSpam = obj.optBoolean("is_spam", true),
                        reason = obj.optString("reason", "Flagged spam by self-hosted bridge")
                    )
                }
                "live_transcript" -> {
                    val text = obj.optString("text", "").trim()
                    if (text.isBlank()) return null
                    IncomingBridgeEvent.LiveTranscript(
                        speaker = obj.optString("speaker", CallSpeaker.CALLER),
                        text = text,
                        intentTag = obj.optString("intent_tag", "").takeIf { it.isNotBlank() }
                    )
                }
                else -> null
            }
        }
    }
}

/**
 * Unified hybrid client that selects SelfHostedWebSocketBridgeClient when bridgeWsUrl
 * is configured, and gracefully returns local mode otherwise so Two's on-device Speakerphone AI handles calls.
 */
class HybridBridgeClient(private val context: Context) : BridgeClient {
    private val stub = StubBridgeClient()
    private val remote by lazy { SelfHostedWebSocketBridgeClient(context.applicationContext) }

    private suspend fun hasRemoteBridge(): Boolean {
        return CallAssistantConfig.getSettings(context).bridgeWsUrl.isNotBlank()
    }

    suspend fun connectIfConfigured(): Boolean {
        return if (hasRemoteBridge()) remote.connectIfConfigured() else false
    }

    suspend fun testConnection(rawUrl: String): Pair<Boolean, String> {
        return remote.testConnection(rawUrl)
    }

    override suspend fun startOutbound(request: OutboundAiCallRequest): BridgeCallAck {
        return if (hasRemoteBridge()) remote.startOutbound(request) else stub.startOutbound(request)
    }

    override suspend fun syncSettings(settings: CallAssistantSettings): Boolean {
        return if (settings.bridgeWsUrl.isNotBlank()) remote.syncSettings(settings) else stub.syncSettings(settings)
    }

    override suspend fun sendSpamFeedback(number: String, sessionId: String, isSpam: Boolean): Boolean {
        return if (hasRemoteBridge()) remote.sendSpamFeedback(number, sessionId, isSpam) else stub.sendSpamFeedback(number, sessionId, isSpam)
    }
}
