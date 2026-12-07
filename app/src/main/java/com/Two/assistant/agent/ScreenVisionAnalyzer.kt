package com.Two.assistant.agent

import com.Two.assistant.data.KeyVault
import com.Two.assistant.engine.ModelManager
import com.Two.assistant.engine.ModelNormalizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

object ScreenVisionAnalyzer {
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    suspend fun analyze(service: TwoAccessibilityService): String? = withContext(Dispatchers.IO) {
        val geminiKey = KeyVault.get(KeyVault.SLOT_GEMINI)
        if (geminiKey.isNullOrBlank()) return@withContext null

        val jpegB64 = service.captureScreenJpegBase64() ?: return@withContext null
        try {
            val model = ModelManager.resolveModel(ModelManager.Role.GEMINI_TEXT)
            val formattedModel = ModelNormalizer.forGeminiApi(model)

            val reqJson = JSONObject().apply {
                put("contents", JSONArray().put(JSONObject().apply {
                    put("parts", JSONArray().apply {
                        put(JSONObject().put("text", "Briefly describe what is on this Android phone screen right now, including the active app, main content, and clearly visible clickable buttons/tabs/inputs (3-5 crisp lines, plain text). Do not invent anything not visible."))
                        put(JSONObject().put("inlineData", JSONObject().apply {
                            put("mimeType", "image/jpeg")
                            put("data", jpegB64)
                        }))
                    })
                }))
                put("generationConfig", JSONObject().apply {
                    put("maxOutputTokens", 300)
                    put("temperature", 0.2)
                })
            }

            val request = Request.Builder()
                .url("https://generativelanguage.googleapis.com/v1beta/$formattedModel:generateContent")
                .header("x-goog-api-key", geminiKey)
                .post(reqJson.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()

            httpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                val body = resp.body?.string() ?: return@withContext null
                val candidates = JSONObject(body).optJSONArray("candidates") ?: return@withContext null
                if (candidates.length() == 0) return@withContext null
                val parts = candidates.getJSONObject(0).getJSONObject("content").optJSONArray("parts") ?: return@withContext null
                val sb = StringBuilder()
                for (i in 0 until parts.length()) {
                    val p = parts.getJSONObject(i)
                    if (p.has("text") && !p.optBoolean("thought", false)) {
                        sb.append(p.getString("text"))
                    }
                }
                sb.toString().trim().takeIf { it.isNotBlank() }
            }
        } catch (_: Exception) {
            null
        }
    }
}
