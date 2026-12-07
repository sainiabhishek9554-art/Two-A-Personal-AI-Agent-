package com.Two.assistant.voice

import android.util.Base64
import com.Two.assistant.action.TwoToolCatalog
import com.Two.assistant.engine.EngineError
import com.Two.assistant.engine.ModelNormalizer
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import java.util.Collections
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class GeminiLiveClient(
    private val apiKey: String,
    private val modelName: String,
    private val systemInstructionText: String,
    private val voiceName: String = "Aoede",
    private val apiVersion: String = "v1beta",
    private val useFlatSetupLayout: Boolean = false,
    private val includeTools: Boolean = true,
    private val includeSpeechConfig: Boolean = true,
    private val includeTranscriptions: Boolean = true,
    private val resumptionHandle: String? = null,
    private val onSetupComplete: () -> Unit = {},
    private val onAudioReceived: (ByteArray) -> Unit,
    private val onInputTranscript: (String) -> Unit = {},
    private val onOutputTranscript: (String) -> Unit = {},
    private val onTurnComplete: () -> Unit,
    private val onInterrupted: () -> Unit,
    private val onResumptionHandle: (String) -> Unit = {},
    private val onGoAway: () -> Unit = {},
    private val onToolCall: (callId: String, name: String, arguments: JSONObject) -> Unit = { _, _, _ -> },
    private val onToolCallBatch: ((List<Triple<String, String, JSONObject>>) -> Unit)? = null,
    private val onError: (String) -> Unit
) {
    private var webSocket: WebSocket? = null
    private val isConnected = AtomicBoolean(false)
    private val isSetupComplete = AtomicBoolean(false)
    private val isManuallyDisconnected = AtomicBoolean(false)
    private val errorReported = AtomicBoolean(false)
    private val seenToolCallIds = Collections.synchronizedSet(LinkedHashSet<String>())
    private val receivedOutputTranscriptThisTurn = AtomicBoolean(false)

    private val httpClient = OkHttpClient.Builder()
        .protocols(listOf(Protocol.HTTP_1_1))
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()

    fun isReady(): Boolean = isConnected.get() && isSetupComplete.get()

    fun connect() {
        isManuallyDisconnected.set(false)
        errorReported.set(false)
        isConnected.set(false)
        isSetupComplete.set(false)
        seenToolCallIds.clear()
        receivedOutputTranscriptThisTurn.set(false)

        val formattedModel = ModelNormalizer.forGeminiApi(modelName)
        val versionSegment = if (apiVersion == "v1alpha") "v1alpha" else "v1beta"
        val url =
            "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.$versionSegment.GenerativeService.BidiGenerateContent?key=$apiKey"

        val request = Request.Builder()
            .url(url)
            .header("x-goog-api-key", apiKey)
            .build()

        webSocket = httpClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, response: Response) {
                if (isManuallyDisconnected.get()) {
                    ws.close(1000, "Cancelled")
                    return
                }
                isConnected.set(true)
                sendSetupMessage(ws, formattedModel)
            }

            override fun onMessage(ws: WebSocket, text: String) {
                handleServerMessage(text)
            }

            override fun onMessage(ws: WebSocket, bytes: ByteString) {
                handleServerMessage(bytes.utf8())
            }

            override fun onClosing(ws: WebSocket, code: Int, reason: String) {
                isConnected.set(false)
                val wasReady = isSetupComplete.getAndSet(false)
                try {
                    ws.close(1000, null)
                } catch (_: Exception) {}

                if (!isManuallyDisconnected.get() && (!wasReady || code != 1000)) {
                    val detail = reason.ifBlank { if (wasReady) "Connection closed ($code)" else "Setup rejected ($code)" }
                    reportErrorOnce(EngineError.sanitize(detail))
                }
            }

            override fun onClosed(ws: WebSocket, code: Int, reason: String) {
                isConnected.set(false)
                val wasReady = isSetupComplete.getAndSet(false)
                if (!isManuallyDisconnected.get() && (!wasReady || code != 1000)) {
                    val detail = reason.ifBlank { if (wasReady) "Connection closed ($code)" else "Setup closed ($code)" }
                    reportErrorOnce(EngineError.sanitize(detail))
                }
            }

            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                isConnected.set(false)
                isSetupComplete.set(false)
                if (isManuallyDisconnected.get()) return

                val httpInfo = response?.let { resp ->
                    val code = resp.code
                    val body = try {
                        resp.body?.string()?.take(200) ?: ""
                    } catch (_: Exception) {
                        ""
                    }
                    if (body.isNotBlank()) "HTTP $code: $body" else "HTTP $code"
                }
                val raw = httpInfo ?: t.message ?: "Live socket failure"
                reportErrorOnce(EngineError.sanitize(raw))
            }
        })
    }

    private fun reportErrorOnce(message: String) {
        if (errorReported.compareAndSet(false, true)) {
            onError(message)
        }
    }

    private fun sendSetupMessage(ws: WebSocket, model: String) {
        val setupObj = JSONObject().apply {
            put("model", model)

            if (useFlatSetupLayout) {
                put("responseModalities", JSONArray().put("AUDIO"))
                if (includeSpeechConfig) {
                    put("speechConfig", JSONObject().apply {
                        put("voiceConfig", JSONObject().apply {
                            put("prebuiltVoiceConfig", JSONObject().apply {
                                put("voiceName", voiceName)
                            })
                        })
                    })
                }
            } else {
                put("generationConfig", JSONObject().apply {
                    put("responseModalities", JSONArray().put("AUDIO"))
                    if (includeSpeechConfig) {
                        put("speechConfig", JSONObject().apply {
                            put("voiceConfig", JSONObject().apply {
                                put("prebuiltVoiceConfig", JSONObject().apply {
                                    put("voiceName", voiceName)
                                })
                            })
                        })
                    }
                })
            }

            if (includeTranscriptions) {
                put("inputAudioTranscription", JSONObject())
                put("outputAudioTranscription", JSONObject())
            }

            if (!resumptionHandle.isNullOrBlank()) {
                put("sessionResumption", JSONObject().apply {
                    put("handle", resumptionHandle)
                })
            }

            if (systemInstructionText.isNotBlank()) {
                put("systemInstruction", JSONObject().apply {
                    put("parts", JSONArray().put(JSONObject().put("text", systemInstructionText)))
                })
            }

            if (includeTools) {
                put("tools", JSONArray().put(JSONObject().apply {
                    put("functionDeclarations", TwoToolCatalog.getGeminiFunctionDeclarations())
                }))
            }
        }

        val frame = JSONObject().put("setup", setupObj)
        ws.send(frame.toString())
    }

    private fun handleServerMessage(jsonText: String) {
        if (isManuallyDisconnected.get()) return
        try {
            val json = JSONObject(jsonText)

            if (json.has("error")) {
                val errObj = json.optJSONObject("error")
                val errMsg = errObj?.optString("message")?.takeIf { it.isNotBlank() }
                    ?: json.optString("error", "Live server error")
                isConnected.set(false)
                isSetupComplete.set(false)
                reportErrorOnce(EngineError.sanitize(errMsg))
                return
            }

            if (json.has("setupComplete")) {
                if (isSetupComplete.compareAndSet(false, true)) {
                    onSetupComplete()
                }
                return
            }

            if (json.has("sessionResumptionUpdate")) {
                val update = json.optJSONObject("sessionResumptionUpdate")
                val newHandle = update?.optString("newHandle", "") ?: ""
                if (newHandle.isNotBlank()) {
                    onResumptionHandle(newHandle)
                }
            }

            if (json.has("goAway")) {
                onGoAway()
            }

            if (json.has("serverContent")) {
                val sc = json.getJSONObject("serverContent")
                if (sc.optBoolean("interrupted", false)) {
                    receivedOutputTranscriptThisTurn.set(false)
                    onInterrupted()
                }

                val inTrans = sc.optJSONObject("inputTranscription")?.optString("text", "") ?: ""
                if (inTrans.isNotBlank()) {
                    onInputTranscript(inTrans)
                }

                val outTrans = sc.optJSONObject("outputTranscription")?.optString("text", "") ?: ""
                if (outTrans.isNotBlank()) {
                    receivedOutputTranscriptThisTurn.set(true)
                    onOutputTranscript(outTrans)
                }

                if (sc.has("modelTurn")) {
                    val turn = sc.getJSONObject("modelTurn")
                    val parts = turn.optJSONArray("parts") ?: JSONArray()
                    for (i in 0 until parts.length()) {
                        val part = parts.getJSONObject(i)
                        if (part.has("inlineData")) {
                            val inline = part.getJSONObject("inlineData")
                            val mime = inline.optString("mimeType", "")
                            val dataBase64 = inline.optString("data", "")
                            if (dataBase64.isNotEmpty() && (mime.isEmpty() || mime.startsWith("audio/"))) {
                                val audioBytes = Base64.decode(dataBase64, Base64.NO_WRAP)
                                onAudioReceived(audioBytes)
                            }
                        } else if (part.has("text") && !part.optBoolean("thought", false)) {
                            // Only forward plain model text if server isn't already streaming outputTranscription
                            if (!receivedOutputTranscriptThisTurn.get()) {
                                val txt = part.optString("text", "")
                                if (txt.isNotBlank()) {
                                    onOutputTranscript(txt)
                                }
                            }
                        }
                    }
                }

                if (sc.optBoolean("turnComplete", false)) {
                    receivedOutputTranscriptThisTurn.set(false)
                    onTurnComplete()
                }
            }

            if (json.has("toolCall")) {
                val tc = json.getJSONObject("toolCall")
                val fns = tc.optJSONArray("functionCalls") ?: JSONArray()
                val batch = mutableListOf<Triple<String, String, JSONObject>>()
                for (i in 0 until fns.length()) {
                    val fn = fns.getJSONObject(i)
                    val id = fn.optString("id", "")
                    if (id.isNotBlank()) {
                        if (!seenToolCallIds.add(id)) continue
                        if (seenToolCallIds.size > 128) {
                            val first = seenToolCallIds.firstOrNull()
                            if (first != null) seenToolCallIds.remove(first)
                        }
                    }
                    val name = fn.getString("name")
                    val args = fn.optJSONObject("args") ?: JSONObject()
                    batch.add(Triple(id, name, args))
                }
                if (batch.isNotEmpty()) {
                    val batchHandler = onToolCallBatch
                    if (batchHandler != null) {
                        batchHandler(batch)
                    } else {
                        for ((id, name, args) in batch) {
                            onToolCall(id, name, args)
                        }
                    }
                }
            }
        } catch (_: Exception) {}
    }

    fun sendAudioChunk(pcmChunk: ByteArray) {
        if (!isConnected.get() || !isSetupComplete.get() || isManuallyDisconnected.get()) return
        if (pcmChunk.isEmpty()) return

        val b64 = Base64.encodeToString(pcmChunk, Base64.NO_WRAP)
        val audioBlob = JSONObject().apply {
            put("mimeType", "audio/pcm;rate=16000")
            put("data", b64)
        }
        val msg = JSONObject().apply {
            put("realtimeInput", JSONObject().apply {
                put("audio", audioBlob)
            })
        }
        webSocket?.send(msg.toString())
    }

    fun sendVideoFrame(jpegBytes: ByteArray) {
        if (!isConnected.get() || !isSetupComplete.get() || isManuallyDisconnected.get()) return
        if (jpegBytes.isEmpty()) return

        val b64 = Base64.encodeToString(jpegBytes, Base64.NO_WRAP)
        val videoBlob = JSONObject().apply {
            put("mimeType", "image/jpeg")
            put("data", b64)
        }
        val msg = JSONObject().apply {
            put("realtimeInput", JSONObject().apply {
                put("video", videoBlob)
            })
        }
        webSocket?.send(msg.toString())
    }

    fun sendClientText(text: String) {
        if (!isConnected.get() || !isSetupComplete.get() || isManuallyDisconnected.get()) return
        val msg = JSONObject().apply {
            put("clientContent", JSONObject().apply {
                put("turns", JSONArray().put(JSONObject().apply {
                    put("role", "user")
                    put("parts", JSONArray().put(JSONObject().put("text", text)))
                }))
                put("turnComplete", true)
            })
        }
        webSocket?.send(msg.toString())
    }

    fun sendToolResponse(callId: String, functionName: String, responseObj: JSONObject) {
        sendToolResponses(listOf(Triple(callId, functionName, responseObj)))
    }

    fun sendToolResponses(responses: List<Triple<String, String, JSONObject>>) {
        if (!isConnected.get() || isManuallyDisconnected.get() || responses.isEmpty()) return
        val arr = JSONArray()
        for ((callId, functionName, responseObj) in responses) {
            arr.put(JSONObject().apply {
                put("id", callId)
                put("name", functionName)
                put("response", responseObj)
            })
        }
        val msg = JSONObject().apply {
            put("toolResponse", JSONObject().apply {
                put("functionResponses", arr)
            })
        }
        webSocket?.send(msg.toString())
    }

    fun disconnect() {
        isManuallyDisconnected.set(true)
        isConnected.set(false)
        isSetupComplete.set(false)
        try {
            webSocket?.close(1000, "Normal closure")
        } catch (_: Exception) {
            try {
                webSocket?.cancel()
            } catch (_: Exception) {}
        }
        webSocket = null
    }
}

