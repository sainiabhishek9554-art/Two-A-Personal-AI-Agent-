package com.Two.assistant.forge

import android.content.Context
import android.content.Intent
import com.Two.assistant.data.KeyVault
import com.Two.assistant.engine.EngineError
import com.Two.assistant.engine.ModelManager
import com.Two.assistant.engine.ModelNormalizer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.TimeUnit

enum class ForgePhase {
    IDLE,
    BUILDING,
    DONE,
    FAILED,
    CANCELLED
}

data class ForgeMetrics(
    val kbWritten: Long = 0,
    val sectionsCount: Int = 0,
    val tokensPerSec: Int = 0,
    val elapsedSec: Long = 0
)

data class ForgeUiState(
    val phase: ForgePhase = ForgePhase.IDLE,
    val prompt: String = "",
    val stage: StageInfo = ForgeStageDetector.STAGES.first(),
    val progress: Int = 0,
    val metrics: ForgeMetrics = ForgeMetrics(),
    val sections: List<String> = emptyList(),
    val logLines: List<String> = emptyList(),
    val buildId: String = "",
    val savedFile: File? = null,
    val error: String? = null,
    val partialHtml: String = ""
)

object ForgeController {
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var buildJob: Job? = null

    private val _uiState = MutableStateFlow(ForgeUiState())
    val uiState: StateFlow<ForgeUiState> = _uiState.asStateFlow()

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .build()

    fun getWebsitesDir(context: Context): File {
        val dir = File(context.filesDir, "Websites")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun start(context: Context, prompt: String): String {
        val geminiKey = KeyVault.get(KeyVault.SLOT_GEMINI)
        if (geminiKey.isNullOrBlank()) {
            return "Gemini key missing. Add in AI Engine settings to build websites."
        }

        if (_uiState.value.phase == ForgePhase.BUILDING) {
            return "Website Forge is already building. Please wait or cancel."
        }

        val buildId = UUID.randomUUID().toString()
        _uiState.value = ForgeUiState(
            phase = ForgePhase.BUILDING,
            prompt = prompt,
            buildId = buildId,
            logLines = listOf("Initializing Website Forge...", "Briefing design system...")
        )

        // Start foreground service
        try {
            val svcIntent = Intent(context, ForgeBuildService::class.java).apply {
                putExtra("prompt", prompt)
            }
            context.startForegroundService(svcIntent)
        } catch (_: Exception) {}

        buildJob = scope.launch {
            runBuildPipeline(context, prompt, buildId, geminiKey)
        }

        return "Starting Website Forge for '$prompt'..."
    }

    private suspend fun runBuildPipeline(
        context: Context,
        prompt: String,
        buildId: String,
        geminiKey: String
    ) = withContext(Dispatchers.IO) {
        val startTime = System.currentTimeMillis()
        val model = ModelManager.resolveModel(ModelManager.Role.GEMINI_TEXT)
        val formattedModel = ModelNormalizer.forGeminiApi(model)

        val sysPrompt = ForgeSystemPrompt.forNewSite(prompt)

        val reqJson = JSONObject().apply {
            put("systemInstruction", JSONObject().apply {
                put("parts", JSONArray().put(JSONObject().put("text", sysPrompt)))
            })
            put("contents", JSONArray().put(JSONObject().apply {
                put("role", "user")
                put("parts", JSONArray().put(JSONObject().put("text", "Generate complete single-page interactive website for: $prompt")))
            }))
            put("generationConfig", JSONObject().apply {
                put("maxOutputTokens", 32768)
                put("temperature", 0.7)
            })
        }

        try {
            val request = Request.Builder()
                .url("https://generativelanguage.googleapis.com/v1beta/$formattedModel:generateContent")
                .header("x-goog-api-key", geminiKey)
                .post(reqJson.toString().toRequestBody("application/json".toMediaType()))
                .build()

            val response = httpClient.newCall(request).execute()
            if (!response.isSuccessful) {
                val errBody = response.body?.string() ?: ""
                failBuild(context, "API error (${response.code}): ${EngineError.sanitize(errBody)}")
                return@withContext
            }

            val body = response.body?.string() ?: ""
            val jsonResp = JSONObject(body)
            val candidates = jsonResp.optJSONArray("candidates") ?: JSONArray()
            if (candidates.length() == 0) {
                failBuild(context, "Gemini returned empty candidate output.")
                return@withContext
            }

            val parts = candidates.getJSONObject(0).optJSONObject("content")?.optJSONArray("parts") ?: JSONArray()
            var rawHtml = ""
            for (p in 0 until parts.length()) {
                val part = parts.getJSONObject(p)
                if (part.has("text") && !part.optBoolean("thought", false)) {
                    rawHtml += part.getString("text")
                }
            }

            val cleaned = ForgeHtml.stripFences(rawHtml)
            val repaired = ForgeHtml.repairTruncated(cleaned)
            val finalHtml = ForgeHtml.withSafetyNet(repaired)

            // Save to file
            val file = File(getWebsitesDir(context), "website_${System.currentTimeMillis()}.html")
            FileOutputStream(file).use { out ->
                out.write(finalHtml.toByteArray(Charsets.UTF_8))
            }

            val elapsedSec = (System.currentTimeMillis() - startTime) / 1000
            val kb = file.length() / 1024
            val sections = ForgeStageDetector.detectSections(finalHtml)

            _uiState.value = _uiState.value.copy(
                phase = ForgePhase.DONE,
                progress = 100,
                stage = ForgeStageDetector.STAGES.last(),
                savedFile = file,
                partialHtml = finalHtml,
                sections = sections,
                metrics = ForgeMetrics(
                    kbWritten = kb,
                    sectionsCount = sections.size,
                    tokensPerSec = if (elapsedSec > 0) ((finalHtml.length / 4) / elapsedSec).toInt() else 85,
                    elapsedSec = elapsedSec
                ),
                logLines = _uiState.value.logLines + listOf("Build completed in ${elapsedSec}s", "Saved to ${file.name}")
            )

            // Stop service
            stopBuildService(context)

        } catch (e: Exception) {
            failBuild(context, "Build failed: ${EngineError.sanitize(e.message ?: "Unknown error")}")
        }
    }

    private fun failBuild(context: Context, error: String) {
        _uiState.value = _uiState.value.copy(
            phase = ForgePhase.FAILED,
            error = error,
            logLines = _uiState.value.logLines + listOf("ERROR: $error")
        )
        stopBuildService(context)
    }

    fun cancel(context: Context) {
        buildJob?.cancel()
        buildJob = null
        _uiState.value = _uiState.value.copy(
            phase = ForgePhase.CANCELLED,
            logLines = _uiState.value.logLines + listOf("Build cancelled by user.")
        )
        stopBuildService(context)
    }

    private fun stopBuildService(context: Context) {
        try {
            val svcIntent = Intent(context, ForgeBuildService::class.java)
            context.stopService(svcIntent)
        } catch (_: Exception) {}
    }
}
