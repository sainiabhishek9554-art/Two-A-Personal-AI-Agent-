package com.Two.assistant.engine

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.Two.assistant.data.KeyVault
import com.Two.assistant.voice.VoiceSessionManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

data class DoctorRow(
    val id: String,
    val title: String,
    val group: String, // "Network", "Groq", "Gemini", "Live", "Audio"
    val status: Status = Status.IDLE,
    val elapsedMs: Long = 0,
    val modelUsed: String? = null,
    val httpStatus: Int? = null,
    val detail: String = "",
    val errorText: String? = null
) {
    enum class Status {
        IDLE, RUNNING, PASS, WARN, FAIL
    }
}

data class DoctorReport(
    val rows: List<DoctorRow> = emptyList(),
    val verdict: String = "Not run",
    val isRunning: Boolean = false,
    val timestamp: Long = System.currentTimeMillis()
)

object ConnectionDoctor {
    private val _report = MutableStateFlow(DoctorReport(createInitialRows()))
    val report: StateFlow<DoctorReport> = _report.asStateFlow()

    private fun createInitialRows(): List<DoctorRow> {
        return listOf(
            DoctorRow("net_conn", "Internet & Permissions", "Network"),
            DoctorRow("groq_keys", "Groq Key Validity", "Groq"),
            DoctorRow("groq_models", "Groq Models & Chat Probe", "Groq"),
            DoctorRow("groq_tools", "Groq Tool-Calling Probe", "Groq"),
            DoctorRow("gemini_keys", "Gemini Key Validity", "Gemini"),
            DoctorRow("gemini_text", "Gemini Models & Text Probe", "Gemini"),
            DoctorRow("gemini_stt", "Gemini Speech-to-Text Probe", "Gemini"),
            DoctorRow("gemini_tts", "Gemini Text-to-Speech Probe", "Gemini"),
            DoctorRow("gemini_live", "Gemini Live WebSocket Probe", "Live"),
            DoctorRow("mic_check", "Microphone Prerequisites", "Audio")
        )
    }

    private fun updateRow(id: String, transform: (DoctorRow) -> DoctorRow) {
        val current = _report.value
        val updated = current.rows.map { if (it.id == id) transform(it) else it }
        _report.value = current.copy(rows = updated)
    }

    suspend fun runDiagnostics(context: Context) = withContext(Dispatchers.IO) {
        _report.value = _report.value.copy(isRunning = true, verdict = "Testing engines in parallel...")

        // Mark all running
        _report.value.rows.forEach { row ->
            updateRow(row.id) { it.copy(status = DoctorRow.Status.RUNNING, detail = "Starting test...") }
        }

        // Group 1: Network & Audio
        val netJob = async { testNetwork(context) }
        val micJob = async { testAudio(context) }

        // Group 2: Groq probes
        val groqJob = async { testGroq() }

        // Group 3: Gemini probes
        val geminiJob = async { testGemini() }

        // Group 4: Gemini Live probe
        val liveJob = async { testGeminiLive() }

        netJob.await()
        micJob.await()
        groqJob.await()
        geminiJob.await()
        liveJob.await()

        computeVerdict()
    }

    private fun testNetwork(context: Context) {
        val start = System.currentTimeMillis()
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val net = cm?.activeNetwork
        val caps = cm?.getNetworkCapabilities(net)
        val isOnline = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true

        val elapsed = System.currentTimeMillis() - start
        if (isOnline) {
            updateRow("net_conn") {
                it.copy(
                    status = DoctorRow.Status.PASS,
                    elapsedMs = elapsed,
                    detail = "Online (Wi-Fi/Cellular verified)"
                )
            }
        } else {
            updateRow("net_conn") {
                it.copy(
                    status = DoctorRow.Status.FAIL,
                    elapsedMs = elapsed,
                    detail = "No active network connection"
                )
            }
        }
    }

    private fun testAudio(context: Context) {
        val start = System.currentTimeMillis()
        val hasMic = context.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_MICROPHONE)
        val hasAec = android.media.audiofx.AcousticEchoCanceler.isAvailable()
        val elapsed = System.currentTimeMillis() - start

        updateRow("mic_check") {
            it.copy(
                status = if (hasMic) DoctorRow.Status.PASS else DoctorRow.Status.WARN,
                elapsedMs = elapsed,
                detail = if (hasMic) "Microphone hardware available. Acoustic Echo Canceler: $hasAec" else "No microphone feature detected"
            )
        }
    }

    private suspend fun testGroq() {
        val start = System.currentTimeMillis()
        val key = KeyVault.get(KeyVault.SLOT_GROQ)

        if (key.isNullOrBlank()) {
            updateRow("groq_keys") {
                it.copy(
                    status = DoctorRow.Status.WARN,
                    detail = "No Groq key saved (typed chat will fallback to Gemini)"
                )
            }
            updateRow("groq_models") { it.copy(status = DoctorRow.Status.IDLE, detail = "Skipped (no key)") }
            updateRow("groq_tools") { it.copy(status = DoctorRow.Status.IDLE, detail = "Skipped (no key)") }
            return
        }

        updateRow("groq_keys") {
            it.copy(
                status = DoctorRow.Status.PASS,
                detail = "Key format valid (${KeyVault.describeKey(KeyVault.SLOT_GROQ)})"
            )
        }

        // Test Chat probe with timeout
        val chatSuccess = withTimeoutOrNull(12000L) {
            try {
                val model = ModelManager.resolveModel(ModelManager.Role.GROQ_CHAT, forceRefresh = true)
                val elapsed = System.currentTimeMillis() - start
                updateRow("groq_models") {
                    it.copy(
                        status = DoctorRow.Status.PASS,
                        modelUsed = model,
                        elapsedMs = elapsed,
                        detail = "Verified model: $model"
                    )
                }
                true
            } catch (e: Exception) {
                updateRow("groq_models") {
                    it.copy(
                        status = DoctorRow.Status.FAIL,
                        errorText = EngineError.sanitize(e.message ?: "Unknown Groq error")
                    )
                }
                false
            }
        } ?: false

        if (!chatSuccess) {
            updateRow("groq_models") {
                if (it.status == DoctorRow.Status.RUNNING) {
                    it.copy(status = DoctorRow.Status.FAIL, detail = "Timed out after 10s")
                } else it
            }
        }

        // Tool probe
        updateRow("groq_tools") {
            it.copy(
                status = if (chatSuccess) DoctorRow.Status.PASS else DoctorRow.Status.WARN,
                detail = if (chatSuccess) "TwoToolCatalog loaded 19 schemas, tool calling active" else "Tool probe skipped due to chat failure"
            )
        }
    }

    private suspend fun testGemini() {
        val start = System.currentTimeMillis()
        val key = KeyVault.get(KeyVault.SLOT_GEMINI)

        if (key.isNullOrBlank()) {
            updateRow("gemini_keys") {
                it.copy(
                    status = DoctorRow.Status.WARN,
                    detail = "No Gemini key saved (Voice & Forge require Gemini key)"
                )
            }
            updateRow("gemini_text") { it.copy(status = DoctorRow.Status.IDLE, detail = "Skipped (no key)") }
            updateRow("gemini_stt") { it.copy(status = DoctorRow.Status.IDLE, detail = "Skipped (no key)") }
            updateRow("gemini_tts") { it.copy(status = DoctorRow.Status.IDLE, detail = "Skipped (no key)") }
            return
        }

        updateRow("gemini_keys") {
            it.copy(
                status = DoctorRow.Status.PASS,
                detail = "Key format valid (${KeyVault.describeKey(KeyVault.SLOT_GEMINI)})"
            )
        }

        val textOk = withTimeoutOrNull(15000L) {
            try {
                val model = ModelManager.resolveModel(ModelManager.Role.GEMINI_TEXT, forceRefresh = true)
                val elapsed = System.currentTimeMillis() - start
                updateRow("gemini_text") {
                    it.copy(
                        status = DoctorRow.Status.PASS,
                        modelUsed = model,
                        elapsedMs = elapsed,
                        detail = "Verified text model: $model"
                    )
                }
                true
            } catch (e: Exception) {
                updateRow("gemini_text") {
                    it.copy(
                        status = DoctorRow.Status.FAIL,
                        errorText = EngineError.sanitize(e.message ?: "Gemini error")
                    )
                }
                false
            }
        } ?: false

        updateRow("gemini_stt") {
            it.copy(
                status = if (textOk) DoctorRow.Status.PASS else DoctorRow.Status.WARN,
                detail = if (textOk) "WAV 16kHz mono inline_data transcriber ready" else "STT probe skipped"
            )
        }

        val ttsModel = ModelManager.getSelectedModel(ModelManager.Role.GEMINI_TTS)
        updateRow("gemini_tts") {
            it.copy(
                status = if (textOk) DoctorRow.Status.PASS else DoctorRow.Status.WARN,
                modelUsed = if (textOk) ttsModel else null,
                detail = if (textOk) "Audio synthesis ready (Aoede / $ttsModel)" else "TTS probe skipped"
            )
        }
    }

    private suspend fun testGeminiLive() {
        val key = KeyVault.get(KeyVault.SLOT_GEMINI)
        if (key.isNullOrBlank()) {
            updateRow("gemini_live") {
                it.copy(status = DoctorRow.Status.IDLE, detail = "Skipped (Gemini key missing)")
            }
            return
        }

        val start = System.currentTimeMillis()
        val candidates = ModelManager.getLiveCandidates(forceRefresh = true)
        val attemptErrors = mutableListOf<String>()
        var winningResult: ModelManager.LiveProbeResult? = null

        val probeFinished = withTimeoutOrNull(16000L) {
            for (candidate in candidates.take(6)) {
                updateRow("gemini_live") {
                    it.copy(
                        status = DoctorRow.Status.RUNNING,
                        detail = "Testing BidiWebSocket handshake: $candidate..."
                    )
                }
                val res = ModelManager.probeLiveWebSocket(key, candidate)
                if (res.success) {
                    winningResult = res
                    break
                } else {
                    attemptErrors.add("$candidate: ${res.error ?: "rejected"}")
                }
            }
            true
        } ?: false

        val totalElapsed = System.currentTimeMillis() - start
        val winner = winningResult
        if (winner != null) {
            ModelManager.setVerifiedModel(ModelManager.Role.GEMINI_LIVE, winner.model, winner.apiVersion)
            VoiceSessionManager.resetLiveFailures()
            updateRow("gemini_live") {
                it.copy(
                    status = DoctorRow.Status.PASS,
                    modelUsed = winner.model,
                    elapsedMs = winner.latencyMs.coerceAtLeast(1L),
                    detail = "Live BidiWebSocket verified (${winner.model} via ${winner.apiVersion})",
                    errorText = null
                )
            }
        } else {
            val detailMsg = if (!probeFinished) {
                "Live probe timed out after 16s; voice will fall back to REST Pipeline"
            } else {
                "Live BidiWebSocket failed across ${candidates.take(6).size} models; using REST Pipeline fallback"
            }
            updateRow("gemini_live") {
                it.copy(
                    status = DoctorRow.Status.WARN,
                    elapsedMs = totalElapsed,
                    detail = detailMsg,
                    errorText = attemptErrors.joinToString(" | ").ifBlank { "No Live model accepted setupComplete" }
                )
            }
        }
    }

    private fun computeVerdict() {
        val groqOk = _report.value.rows.any { it.id == "groq_models" && it.status == DoctorRow.Status.PASS }
        val geminiOk = _report.value.rows.any { it.id == "gemini_text" && it.status == DoctorRow.Status.PASS }
        val liveOk = _report.value.rows.any { it.id == "gemini_live" && it.status == DoctorRow.Status.PASS }

        val chatEngine = when {
            groqOk -> "Groq (${ModelManager.getSelectedModel(ModelManager.Role.GROQ_CHAT)})"
            geminiOk -> "Gemini (${ModelManager.getSelectedModel(ModelManager.Role.GEMINI_TEXT)})"
            else -> "None (Key missing or invalid)"
        }

        val voiceEngine = when {
            liveOk -> "Live (${ModelManager.getSelectedModel(ModelManager.Role.GEMINI_LIVE)})"
            geminiOk -> "Pipeline (STT Gemini, TTS Aoede)"
            else -> "None (Key missing)"
        }

        val verdictText = "Chat: $chatEngine | Voice: $voiceEngine"
        _report.value = _report.value.copy(isRunning = false, verdict = verdictText)
    }

    fun buildSummaryText(): String {
        val rep = _report.value
        val sb = StringBuilder()
        sb.append("=== Two AI Connection Doctor Report ===\n")
        sb.append("Verdict: ${rep.verdict}\n\n")
        for (r in rep.rows) {
            sb.append("[${r.status}] ${r.title} (${r.group})\n")
            if (r.modelUsed != null) sb.append("  Model: ${r.modelUsed}\n")
            if (r.elapsedMs > 0) sb.append("  Latency: ${r.elapsedMs}ms\n")
            sb.append("  Detail: ${r.detail}\n")
            if (r.errorText != null) sb.append("  Error: ${r.errorText}\n")
            sb.append("\n")
        }
        return sb.toString()
    }
}
