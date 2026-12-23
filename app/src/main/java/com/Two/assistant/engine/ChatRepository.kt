package com.Two.assistant.engine

import android.util.Base64
import com.Two.assistant.action.ActionExecutor
import com.Two.assistant.action.TwoToolCatalog
import com.Two.assistant.data.KeyVault
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.TimeUnit

data class ChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val role: String, // "user", "assistant", "tool", "system"
    val content: String,
    val toolCallId: String? = null,
    val toolName: String? = null,
    val options: List<String> = emptyList(),
    val taskId: String? = null,
    val isStreaming: Boolean = false,
    val timestamp: Long = System.currentTimeMillis()
)

object ChatRepository {
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

    @Volatile
    private var lastUserMessage: Pair<String, Long>? = null

    fun getRecentUserMessage(maxAgeMs: Long = 20_000L): String? {
        val entry = lastUserMessage ?: return null
        return if (System.currentTimeMillis() - entry.second <= maxAgeMs) entry.first else null
    }

    suspend fun sendChat(
        systemPrompt: String,
        history: List<ChatMessage>,
        userMessage: String,
        imageJpeg: ByteArray? = null,
        onUpdate: (partialContent: String, isFinished: Boolean, options: List<String>, taskId: String?) -> Unit
    ): Result<String> = withContext(Dispatchers.IO) {
        if (userMessage.isNotBlank()) {
            lastUserMessage = userMessage.trim() to System.currentTimeMillis()
        }
        val groqKey = KeyVault.get(KeyVault.SLOT_GROQ)
        val geminiKey = KeyVault.get(KeyVault.SLOT_GEMINI)

        if (groqKey.isNullOrBlank() && geminiKey.isNullOrBlank()) {
            val err = "No API keys configured. Please add your Groq or Gemini key in AI Engine settings."
            onUpdate(err, true, emptyList(), null)
            return@withContext Result.failure(EngineError.AuthError(err))
        }

        // If a live camera frame is attached and Gemini is available, route directly via Gemini multimodal
        return@withContext if (imageJpeg != null && imageJpeg.isNotEmpty() && !geminiKey.isNullOrBlank()) {
            executeGeminiChat(
                key = geminiKey,
                systemPrompt = systemPrompt,
                history = history,
                userMessage = userMessage,
                imageJpeg = imageJpeg,
                allowFailover = !groqKey.isNullOrBlank(),
                onUpdate = onUpdate
            )
        } else if (!groqKey.isNullOrBlank()) {
            executeGroqChat(groqKey, systemPrompt, history, userMessage, allowFailover = true, onUpdate = onUpdate)
        } else {
            executeGeminiChat(geminiKey!!, systemPrompt, history, userMessage, imageJpeg = imageJpeg, allowFailover = true, onUpdate = onUpdate)
        }
    }

    private suspend fun executeGroqChat(
        key: String,
        systemPrompt: String,
        history: List<ChatMessage>,
        userMessage: String,
        allowFailover: Boolean,
        onUpdate: (partialContent: String, isFinished: Boolean, options: List<String>, taskId: String?) -> Unit
    ): Result<String> {
        val model = ModelManager.resolveModel(ModelManager.Role.GROQ_CHAT)
        val messagesArr = JSONArray()

        // System prompt
        messagesArr.put(JSONObject().apply {
            put("role", "system")
            put("content", systemPrompt)
        })

        // Last 10 turns
        val recentHistory = history.takeLast(10)
        for (m in recentHistory) {
            messagesArr.put(JSONObject().apply {
                put("role", m.role)
                put("content", m.content)
                m.toolCallId?.let { put("tool_call_id", it) }
            })
        }

        // Current message
        messagesArr.put(JSONObject().apply {
            put("role", "user")
            put("content", userMessage)
        })

        var loopStep = 0
        val maxSteps = 14
        var currentOptions = emptyList<String>()
        var currentTaskId: String? = null
        var accumulatedAssistantContent = ""

        return try {
            while (loopStep < maxSteps) {
                loopStep++

                val isExpressivePersona = systemPrompt.contains("GF_MODE") ||
                    systemPrompt.contains("Personality: Companion") ||
                    systemPrompt.contains("Personality: Nautanki") ||
                    systemPrompt.contains("Personality: Funny") ||
                    systemPrompt.contains("Personality: Friendly") ||
                    systemPrompt.contains("EMPATHY & VOICE PACING:")

                val reqBodyJson = JSONObject().apply {
                    put("model", model)
                    put("messages", messagesArr)
                    put("temperature", if (isExpressivePersona) 0.68 else 0.35)
                    put("max_tokens", 2048)
                    put("tools", TwoToolCatalog.getGroqToolsJson())
                    put("tool_choice", "auto")
                }

                val request = Request.Builder()
                    .url("https://api.groq.com/openai/v1/chat/completions")
                    .header("Authorization", "Bearer $key")
                    .post(reqBodyJson.toString().toRequestBody(JSON_MEDIA))
                    .build()

                var statusCode = 0
                var responseBody = ""
                var isSuccessful = false
                httpClient.newCall(request).execute().use { response ->
                    statusCode = response.code
                    isSuccessful = response.isSuccessful
                    responseBody = response.body?.string() ?: ""
                }

                if (statusCode == 429) {
                    val isQuota = responseBody.contains("quota", ignoreCase = true) ||
                            responseBody.contains("RESOURCE_EXHAUSTED", ignoreCase = true)
                    if (isQuota) {
                        ModelManager.markQuotaBlocked(model)
                    }
                    val geminiKey = KeyVault.get(KeyVault.SLOT_GEMINI)
                    if (allowFailover && !geminiKey.isNullOrBlank()) {
                        return executeGeminiChat(geminiKey, systemPrompt, history, userMessage, allowFailover = false, onUpdate = onUpdate)
                    }
                    throw if (isQuota) EngineError.QuotaExhausted() else EngineError.RateLimit()
                }

                if (!isSuccessful) {
                    throw EngineError.ServerError(statusCode, EngineError.sanitize(responseBody))
                }

                val jsonResp = JSONObject(responseBody)
                val choices = jsonResp.optJSONArray("choices")
                if (choices == null || choices.length() == 0) {
                    throw EngineError.ParseError("No choices returned from model")
                }

                val firstChoice = choices.getJSONObject(0)
                val assistantMsg = firstChoice.getJSONObject("message")
                val content = assistantMsg.optString("content", "")
                val toolCalls = assistantMsg.optJSONArray("tool_calls")

                if (content.isNotBlank()) {
                    accumulatedAssistantContent += (if (accumulatedAssistantContent.isEmpty()) "" else "\n") + content
                    onUpdate(accumulatedAssistantContent, toolCalls == null || toolCalls.length() == 0, currentOptions, currentTaskId)
                }

                // If no tool calls, task is finished
                if (toolCalls == null || toolCalls.length() == 0) {
                    onUpdate(accumulatedAssistantContent, true, currentOptions, currentTaskId)
                    return Result.success(accumulatedAssistantContent)
                }

                // Tool calls present: append assistant message with tool calls
                messagesArr.put(assistantMsg)

                // Execute each tool call (one by one)
                for (t in 0 until toolCalls.length()) {
                    val toolCall = toolCalls.getJSONObject(t)
                    val callId = toolCall.getString("id")
                    val functionObj = toolCall.getJSONObject("function")
                    val fnName = functionObj.getString("name")
                    val fnArgsStr = functionObj.optString("arguments", "{}")
                    val fnArgs = try { JSONObject(fnArgsStr) } catch (_: Exception) { JSONObject() }

                    val progressPreview = if (accumulatedAssistantContent.isBlank()) {
                        "[Running tool: $fnName...]"
                    } else {
                        "$accumulatedAssistantContent\n[Running tool: $fnName...]"
                    }
                    onUpdate(progressPreview, false, emptyList(), null)

                    val toolResult = ActionExecutor.execute(fnName, fnArgs)
                    if (toolResult.options.isNotEmpty()) {
                        currentOptions = toolResult.options
                    }
                    if (toolResult.taskId != null) {
                        currentTaskId = toolResult.taskId
                    }

                    // Append tool reply
                    messagesArr.put(JSONObject().apply {
                        put("role", "tool")
                        put("tool_call_id", callId)
                        put("content", toolResult.toJsonString())
                    })
                }
            }

            onUpdate(accumulatedAssistantContent, true, currentOptions, currentTaskId)
            Result.success(accumulatedAssistantContent)
        } catch (e: Exception) {
            val err = EngineError.fromException(e)
            val cleanMsg = EngineError.sanitize(err.messageText)
            onUpdate("Error: $cleanMsg", true, emptyList(), null)
            Result.failure(err)
        }
    }

    private suspend fun executeGeminiChat(
        key: String,
        systemPrompt: String,
        history: List<ChatMessage>,
        userMessage: String,
        imageJpeg: ByteArray? = null,
        allowFailover: Boolean,
        onUpdate: (partialContent: String, isFinished: Boolean, options: List<String>, taskId: String?) -> Unit
    ): Result<String> {
        val model = ModelManager.resolveModel(ModelManager.Role.GEMINI_TEXT)
        val formattedModel = ModelNormalizer.forGeminiApi(model)

        val contentsArr = JSONArray()

        // History
        val recent = history.takeLast(8)
        for (m in recent) {
            contentsArr.put(JSONObject().apply {
                put("role", if (m.role == "assistant") "model" else "user")
                put("parts", JSONArray().put(JSONObject().put("text", m.content)))
            })
        }

        // Current user message (+ optional live camera JPEG frame)
        val userParts = JSONArray().apply {
            put(JSONObject().put("text", userMessage))
            if (imageJpeg != null && imageJpeg.isNotEmpty()) {
                put(JSONObject().put("inlineData", JSONObject().apply {
                    put("mimeType", "image/jpeg")
                    put("data", Base64.encodeToString(imageJpeg, Base64.NO_WRAP))
                }))
            }
        }
        contentsArr.put(JSONObject().apply {
            put("role", "user")
            put("parts", userParts)
        })

        val v = ModelNormalizer.parseGeminiVersion(model)
        // Thinking config retry ladder: thinkingLevel:minimal -> thinkingBudget:0 -> none
        var thinkingMode = if (v != null && v >= 2.5) 0 else 2

        var loopStep = 0
        val maxSteps = 14
        var currentOptions = emptyList<String>()
        var currentTaskId: String? = null
        var accumulatedText = ""

        try {
            while (loopStep < maxSteps) {
                loopStep++

                var stepResponseBody = ""
                var attemptSuccess = false
                var lastCode = 0
                var lastErrBody = ""

                val isExpressivePersona = systemPrompt.contains("GF_MODE") ||
                    systemPrompt.contains("Personality: Companion") ||
                    systemPrompt.contains("Personality: Nautanki") ||
                    systemPrompt.contains("Personality: Funny") ||
                    systemPrompt.contains("Personality: Friendly")

                while (thinkingMode <= 2) {
                    val genConfig = JSONObject().apply {
                        put("maxOutputTokens", 2048)
                        put("temperature", if (isExpressivePersona) 0.65 else 0.4)
                        when (thinkingMode) {
                            0 -> put("thinkingConfig", JSONObject().put("thinkingLevel", "minimal"))
                            1 -> put("thinkingConfig", JSONObject().put("thinkingBudget", 0))
                        }
                    }

                    val reqJson = JSONObject().apply {
                        put("systemInstruction", JSONObject().apply {
                            put("parts", JSONArray().put(JSONObject().put("text", systemPrompt)))
                        })
                        put("contents", contentsArr)
                        put("generationConfig", genConfig)
                        put("tools", JSONArray().put(JSONObject().apply {
                            put("functionDeclarations", TwoToolCatalog.getGeminiFunctionDeclarations())
                        }))
                    }

                    val request = Request.Builder()
                        .url("https://generativelanguage.googleapis.com/v1beta/$formattedModel:generateContent")
                        .header("x-goog-api-key", key)
                        .post(reqJson.toString().toRequestBody(JSON_MEDIA))
                        .build()

                    httpClient.newCall(request).execute().use { response ->
                        lastCode = response.code
                        lastErrBody = response.body?.string() ?: ""
                        if (response.isSuccessful) {
                            stepResponseBody = lastErrBody
                            attemptSuccess = true
                        }
                    }

                    if (attemptSuccess) break

                    if (lastCode == 429) {
                        val isQuota = lastErrBody.contains("quota", ignoreCase = true) ||
                                lastErrBody.contains("RESOURCE_EXHAUSTED", ignoreCase = true)
                        if (isQuota) {
                            ModelManager.markQuotaBlocked(model)
                        }
                        val groqKey = KeyVault.get(KeyVault.SLOT_GROQ)
                        if (allowFailover && !groqKey.isNullOrBlank()) {
                            return executeGroqChat(groqKey, systemPrompt, history, userMessage, allowFailover = false, onUpdate = onUpdate)
                        }
                        throw if (isQuota) EngineError.QuotaExhausted() else EngineError.RateLimit()
                    }

                    if (lastCode == 400 && (
                                lastErrBody.contains("thinking", ignoreCase = true) ||
                                        lastErrBody.contains("thinkingLevel", ignoreCase = true) ||
                                        lastErrBody.contains("thinkingBudget", ignoreCase = true)
                                )
                    ) {
                        thinkingMode++
                        continue
                    }

                    throw EngineError.ServerError(lastCode, EngineError.sanitize(lastErrBody))
                }

                if (!attemptSuccess) {
                    throw EngineError.ServerError(lastCode, EngineError.sanitize(lastErrBody))
                }

                val respObj = JSONObject(stepResponseBody)
                val candidates = respObj.optJSONArray("candidates")
                if (candidates == null || candidates.length() == 0) {
                    throw EngineError.ParseError("No candidates returned from Gemini")
                }

                val firstCand = candidates.getJSONObject(0)
                val candContent = firstCand.getJSONObject("content")
                val parts = candContent.optJSONArray("parts") ?: JSONArray()

                var stepText = ""
                val functionCalls = mutableListOf<Pair<String, JSONObject>>()

                for (p in 0 until parts.length()) {
                    val part = parts.getJSONObject(p)
                    if (part.has("text") && !part.optBoolean("thought", false)) {
                        stepText += part.getString("text")
                    }
                    if (part.has("functionCall")) {
                        val fc = part.getJSONObject("functionCall")
                        val fnName = fc.optString("name", "")
                        val fnArgs = fc.optJSONObject("args") ?: JSONObject()
                        if (fnName.isNotBlank()) {
                            functionCalls.add(fnName to fnArgs)
                        }
                    }
                }

                if (stepText.isNotBlank()) {
                    accumulatedText += (if (accumulatedText.isEmpty()) "" else "\n") + stepText
                }

                if (functionCalls.isEmpty()) {
                    onUpdate(accumulatedText, true, currentOptions, currentTaskId)
                    return Result.success(accumulatedText)
                }

                // Append model turn containing functionCall(s)
                contentsArr.put(JSONObject().apply {
                    put("role", "model")
                    put("parts", parts)
                })

                // Execute all requested tool calls and send functionResponse parts back
                val responseParts = JSONArray()
                for ((fnName, fnArgs) in functionCalls) {
                    val progressPreview = if (accumulatedText.isBlank()) {
                        "[Running tool: $fnName...]"
                    } else {
                        "$accumulatedText\n[Running tool: $fnName...]"
                    }
                    onUpdate(progressPreview, false, emptyList(), null)

                    val toolResult = ActionExecutor.execute(fnName, fnArgs)
                    if (toolResult.options.isNotEmpty()) {
                        currentOptions = toolResult.options
                    }
                    if (toolResult.taskId != null) {
                        currentTaskId = toolResult.taskId
                    }

                    val respObjPayload = try {
                        JSONObject(toolResult.toJsonString())
                    } catch (_: Exception) {
                        JSONObject().put("status", toolResult.status).put("detail", toolResult.detail)
                    }

                    responseParts.put(JSONObject().apply {
                        put("functionResponse", JSONObject().apply {
                            put("name", fnName)
                            put("response", respObjPayload)
                        })
                    })
                }

                contentsArr.put(JSONObject().apply {
                    put("role", "user")
                    put("parts", responseParts)
                })
            }

            onUpdate(accumulatedText, true, currentOptions, currentTaskId)
            return Result.success(accumulatedText)
        } catch (e: Exception) {
            val err = EngineError.fromException(e)
            val cleanMsg = EngineError.sanitize(err.messageText)
            onUpdate("Error: $cleanMsg", true, emptyList(), null)
            return Result.failure(err)
        }
    }
}

