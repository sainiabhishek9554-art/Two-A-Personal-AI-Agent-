package com.Two.assistant.engine

import com.Two.assistant.data.KeyVault
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

object ModelManager {
    enum class Role {
        GROQ_CHAT,
        GROQ_STT,
        GEMINI_TEXT,
        GEMINI_TTS,
        GEMINI_LIVE,
        GEMINI_EMBEDDING
    }

    data class ModelCandidate(
        val name: String,
        val cleanName: String,
        val displayName: String,
        val isExperimental: Boolean = false,
        val isVerified: Boolean = false,
        val rejectionReason: String? = null
    )

    data class LiveProbeResult(
        val model: String,
        val success: Boolean,
        val apiVersion: String = "v1beta",
        val latencyMs: Long = 0L,
        val error: String? = null
    )

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    // Verified model cache per role: role -> (modelName, timestamp)
    private val verifiedModelCache = ConcurrentHashMap<Role, Pair<String, Long>>()
    // Preferred API version for verified Live models ("v1beta" or "v1alpha")
    private val liveApiVersionCache = ConcurrentHashMap<String, String>()
    // Quota blocked models: modelName -> unblockTimestamp
    private val quotaBlockedUntil = ConcurrentHashMap<String, Long>()
    // Rejection reasons for doctor display: role -> List<ModelCandidate>
    private val candidateAuditLog = ConcurrentHashMap<Role, List<ModelCandidate>>()

    // Default seed lists
    val SEEDS_GROQ_CHAT = listOf(
        "llama-3.3-70b-versatile",
        "openai/gpt-oss-120b",
        "qwen/qwen3.8-27b",
        "llama-3.1-8b-instant",
        "openai/gpt-oss-20b"
    )

    val SEEDS_GEMINI_LIVE = listOf(
        "gemini-3.8-live",
        "gemini-3.1-flash-live-preview",
        "gemini-2.5-flash-native-audio"
    )

    val SEEDS_GEMINI_TTS = listOf(
        "gemini-3.8-flash-tts",
        "gemini-3.8-flash-lite-tts",
        "gemini-3.1-flash-tts-preview"
    )

    fun isQuotaBlocked(cleanModelName: String): Boolean {
        val expiry = quotaBlockedUntil[cleanModelName] ?: return false
        if (System.currentTimeMillis() > expiry) {
            quotaBlockedUntil.remove(cleanModelName)
            return false
        }
        return true
    }

    fun markQuotaBlocked(cleanModelName: String, durationMs: Long = 3600_000L) {
        quotaBlockedUntil[cleanModelName] = System.currentTimeMillis() + durationMs
    }

    fun clearKeyCaches() {
        verifiedModelCache.clear()
        liveApiVersionCache.clear()
        quotaBlockedUntil.clear()
        candidateAuditLog.clear()
    }

    fun getAuditLog(role: Role): List<ModelCandidate> {
        return candidateAuditLog[role] ?: emptyList()
    }

    fun getLiveApiVersion(cleanModelName: String): String {
        return liveApiVersionCache[ModelNormalizer.cleanName(cleanModelName)] ?: "v1beta"
    }

    fun setVerifiedModel(role: Role, cleanModelName: String, apiVersion: String? = null) {
        val clean = ModelNormalizer.cleanName(cleanModelName)
        verifiedModelCache[role] = Pair(clean, System.currentTimeMillis())
        if (role == Role.GEMINI_LIVE && apiVersion != null) {
            liveApiVersionCache[clean] = apiVersion
        }
    }

    fun getSelectedModel(role: Role): String {
        val cached = verifiedModelCache[role]
        if (cached != null && !isQuotaBlocked(cached.first)) {
            return cached.first
        }
        return when (role) {
            Role.GROQ_CHAT -> SEEDS_GROQ_CHAT.first()
            Role.GROQ_STT -> "whisper-large-v3"
            Role.GEMINI_TEXT -> "gemini-3.8-flash"
            Role.GEMINI_TTS -> SEEDS_GEMINI_TTS.first()
            Role.GEMINI_LIVE -> SEEDS_GEMINI_LIVE.first()
            Role.GEMINI_EMBEDDING -> "text-embedding-004"
        }
    }

    /**
     * Returns prioritized, deduplicated list of Live model candidates (seeds + discovered bidiGenerateContent models).
     */
    suspend fun getLiveCandidates(forceRefresh: Boolean = false): List<String> = withContext(Dispatchers.IO) {
        val list = if (forceRefresh || candidateAuditLog[Role.GEMINI_LIVE].isNullOrEmpty()) {
            fetchAndRankGeminiLive().also { candidateAuditLog[Role.GEMINI_LIVE] = it }
        } else {
            candidateAuditLog[Role.GEMINI_LIVE] ?: fetchAndRankGeminiLive()
        }
        list.filter { it.rejectionReason == null && !isQuotaBlocked(it.cleanName) }
            .map { it.cleanName }
            .distinct()
            .ifEmpty { SEEDS_GEMINI_LIVE }
    }

    /**
     * Resolves and selects best verified model for given role.
     */
    suspend fun resolveModel(role: Role, forceRefresh: Boolean = false): String = withContext(Dispatchers.IO) {
        val cached = verifiedModelCache[role]
        val now = System.currentTimeMillis()
        if (!forceRefresh && cached != null && (now - cached.second) < 24 * 3600_000L && !isQuotaBlocked(cached.first)) {
            return@withContext cached.first
        }

        val candidates = when (role) {
            Role.GROQ_CHAT -> fetchAndRankGroqChat()
            Role.GROQ_STT -> listOf(ModelCandidate("whisper-large-v3", "whisper-large-v3", "Whisper Large v3"))
            Role.GEMINI_TEXT -> fetchAndRankGeminiText()
            Role.GEMINI_LIVE -> fetchAndRankGeminiLive()
            Role.GEMINI_TTS -> SEEDS_GEMINI_TTS.map { ModelCandidate(it, it, it) }
            Role.GEMINI_EMBEDDING -> listOf(ModelCandidate("text-embedding-004", "text-embedding-004", "Embedding 004"))
        }

        candidateAuditLog[role] = candidates

        // Probe eligible candidates in order
        var selected: String? = null
        val updatedAudit = candidates.toMutableList()
        for (idx in candidates.indices) {
            val c = candidates[idx]
            if (c.rejectionReason != null) continue
            if (isQuotaBlocked(c.cleanName)) continue

            val works = probeCandidate(role, c.cleanName)
            if (works) {
                selected = c.cleanName
                updatedAudit[idx] = c.copy(isVerified = true)
                break
            }
        }
        candidateAuditLog[role] = updatedAudit

        val finalChoice = selected ?: candidates.firstOrNull { it.rejectionReason == null }?.cleanName
            ?: getSelectedModel(role)

        if (selected != null || role != Role.GEMINI_LIVE) {
            verifiedModelCache[role] = Pair(finalChoice, now)
        }
        finalChoice
    }

    private suspend fun fetchAndRankGroqChat(): List<ModelCandidate> {
        val key = KeyVault.get(KeyVault.SLOT_GROQ)
        val result = mutableListOf<ModelCandidate>()
        if (key.isNullOrBlank()) {
            return SEEDS_GROQ_CHAT.map { ModelCandidate(it, it, it) }
        }

        try {
            val request = Request.Builder()
                .url("https://api.groq.com/openai/v1/models")
                .header("Authorization", "Bearer $key")
                .get()
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return SEEDS_GROQ_CHAT.map { ModelCandidate(it, it, it) }
                }

                val body = response.body?.string() ?: ""
                val json = JSONObject(body)
                val data = json.optJSONArray("data") ?: return SEEDS_GROQ_CHAT.map { ModelCandidate(it, it, it) }

                for (i in 0 until data.length()) {
                    val item = data.getJSONObject(i)
                    val id = item.optString("id", "")
                    val clean = ModelNormalizer.cleanName(id)
                    val lower = clean.lowercase()

                    val isRetired = lower.contains("gemma2") || lower.contains("mixtral") ||
                            lower.contains("playai-tts") || lower.contains("tool-use-preview") ||
                            (lower.contains("llama-3.2-") && lower.contains("preview"))
                    val isExcludedType = lower.contains("whisper") || lower.contains("tts") ||
                            lower.contains("orpheus") || lower.contains("guard") ||
                            lower.contains("safeguard") || lower.contains("embed") ||
                            lower.contains("compound")

                    val rejection = when {
                        isRetired -> "Retired model"
                        isExcludedType -> "Specialized non-chat role"
                        else -> null
                    }

                    result.add(ModelCandidate(id, clean, clean, rejectionReason = rejection))
                }
            }
        } catch (_: Exception) {
            return SEEDS_GROQ_CHAT.map { ModelCandidate(it, it, it) }
        }

        val valid = result.filter { it.rejectionReason == null }
            .sortedWith(Comparator { a, b ->
                val indexA = SEEDS_GROQ_CHAT.indexOf(a.cleanName)
                val indexB = SEEDS_GROQ_CHAT.indexOf(b.cleanName)
                if (indexA != -1 && indexB != -1) indexA.compareTo(indexB)
                else if (indexA != -1) -1
                else if (indexB != -1) 1
                else a.cleanName.compareTo(b.cleanName)
            })

        val rejected = result.filter { it.rejectionReason != null }
        return if (valid.isEmpty()) SEEDS_GROQ_CHAT.map { ModelCandidate(it, it, it) } else valid + rejected
    }

    private fun fetchGeminiModelList(key: String, apiVersion: String): List<JSONObject> {
        val rawList = mutableListOf<JSONObject>()
        var pageToken: String? = null
        try {
            do {
                val urlBuilder = StringBuilder("https://generativelanguage.googleapis.com/$apiVersion/models?pageSize=1000")
                if (!pageToken.isNullOrBlank()) {
                    urlBuilder.append("&pageToken=").append(pageToken)
                }

                val request = Request.Builder()
                    .url(urlBuilder.toString())
                    .header("x-goog-api-key", key)
                    .get()
                    .build()

                httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return rawList
                    val body = response.body?.string() ?: ""
                    val json = JSONObject(body)
                    val modelsArr = json.optJSONArray("models")
                    if (modelsArr != null) {
                        for (i in 0 until modelsArr.length()) {
                            rawList.add(modelsArr.getJSONObject(i))
                        }
                    }
                    pageToken = json.optString("nextPageToken").ifBlank { null }
                }
            } while (!pageToken.isNullOrBlank())
        } catch (_: Exception) {
            // Network fallback
        }
        return rawList
    }

    private suspend fun fetchAndRankGeminiText(): List<ModelCandidate> {
        val key = KeyVault.get(KeyVault.SLOT_GEMINI)
        if (key.isNullOrBlank()) {
            return listOf(
                ModelCandidate("gemini-3.8-flash", "gemini-3.8-flash", "Gemini 3.8 Flash"),
                ModelCandidate("gemini-3.7-flash", "gemini-3.7-flash", "Gemini 3.7 Flash")
            )
        }

        val rawList = fetchGeminiModelList(key, "v1beta")
        if (rawList.isEmpty()) {
            return listOf(
                ModelCandidate("gemini-3.8-flash", "gemini-3.8-flash", "Gemini 3.8 Flash"),
                ModelCandidate("gemini-3.7-flash", "gemini-3.7-flash", "Gemini 3.7 Flash")
            )
        }

        val candidates = mutableListOf<ModelCandidate>()
        val stablePattern = Regex("""^gemini-(\d+)(\.\d+)?-(flash|pro)$""", RegexOption.IGNORE_CASE)

        for (m in rawList) {
            val name = m.optString("name", "")
            val clean = ModelNormalizer.cleanName(name)
            val lower = clean.lowercase()

            val methods = m.optJSONArray("supportedGenerationMethods")
            var supportsGenerateContent = false
            if (methods != null) {
                for (j in 0 until methods.length()) {
                    if (methods.getString(j) == "generateContent") {
                        supportsGenerateContent = true
                        break
                    }
                }
            }

            val isExcluded = lower.contains("lite") || lower.contains("live") ||
                    lower.contains("image") || lower.contains("tts") ||
                    lower.contains("audio") || lower.contains("embedding") ||
                    lower.contains("imagen") || lower.contains("vision")

            val isCodename = lower.contains("argon") || lower.contains("exp") || lower.contains("thinking")
            val version = ModelNormalizer.parseGeminiVersion(clean)

            val rejection = when {
                !supportsGenerateContent -> "Does not support generateContent"
                isExcluded -> "Specialized or excluded modality"
                version == null -> "Version unreadable"
                version < 2.5 -> "Version $version below 2.5"
                else -> null
            }

            candidates.add(
                ModelCandidate(
                    name = name,
                    cleanName = clean,
                    displayName = clean,
                    isExperimental = isCodename,
                    rejectionReason = rejection
                )
            )
        }

        val valid = candidates.filter { it.rejectionReason == null && !it.isExperimental }
            .sortedWith(Comparator { a, b ->
                val vA = ModelNormalizer.parseGeminiVersion(a.cleanName) ?: 0.0
                val vB = ModelNormalizer.parseGeminiVersion(b.cleanName) ?: 0.0
                if (vA != vB) return@Comparator vB.compareTo(vA)

                val aStable = stablePattern.matches(a.cleanName)
                val bStable = stablePattern.matches(b.cleanName)
                if (aStable != bStable) return@Comparator if (aStable) -1 else 1

                val aFlash = a.cleanName.contains("flash", ignoreCase = true)
                val bFlash = b.cleanName.contains("flash", ignoreCase = true)
                if (aFlash != bFlash) return@Comparator if (aFlash) -1 else 1

                a.cleanName.compareTo(b.cleanName)
            })

        val experimental = candidates.filter { it.rejectionReason == null && it.isExperimental }
        val rejected = candidates.filter { it.rejectionReason != null }

        return if (valid.isNotEmpty()) valid + experimental + rejected else candidates
    }

    /**
     * Combines the three primary Live seeds with any active bidiGenerateContent models discovered
     * from the user's Gemini Studio key (excluding legacy < 2.5 models).
     */
    private suspend fun fetchAndRankGeminiLive(): List<ModelCandidate> {
        val seen = linkedSetOf<String>()
        val candidates = mutableListOf<ModelCandidate>()

        for (seed in SEEDS_GEMINI_LIVE) {
            if (seen.add(seed)) {
                candidates.add(ModelCandidate(seed, seed, seed))
            }
        }

        val key = KeyVault.get(KeyVault.SLOT_GEMINI)
        if (!key.isNullOrBlank()) {
            val discovered = mutableListOf<String>()
            for (apiVer in listOf("v1beta", "v1alpha")) {
                val rawList = fetchGeminiModelList(key, apiVer)
                for (m in rawList) {
                    val name = m.optString("name", "")
                    val clean = ModelNormalizer.cleanName(name)
                    if (clean.isBlank()) continue
                    val methods = m.optJSONArray("supportedGenerationMethods") ?: continue
                    var supportsBidi = false
                    for (j in 0 until methods.length()) {
                        if (methods.getString(j).equals("bidiGenerateContent", ignoreCase = true)) {
                            supportsBidi = true
                            break
                        }
                    }
                    if (!supportsBidi) continue

                    val version = ModelNormalizer.parseGeminiVersion(clean)
                    if (version != null && version < 2.5) continue

                    if (apiVer == "v1alpha" && !liveApiVersionCache.containsKey(clean)) {
                        liveApiVersionCache[clean] = "v1alpha"
                    }
                    discovered.add(clean)
                }
            }

            // Rank discovered models after primary seeds: higher version first, native-audio/live prioritized
            val rankedExtra = discovered.distinct()
                .filter { !seen.contains(it) }
                .sortedWith(Comparator { a, b ->
                    val vA = ModelNormalizer.parseGeminiVersion(a) ?: 0.0
                    val vB = ModelNormalizer.parseGeminiVersion(b) ?: 0.0
                    if (vA != vB) return@Comparator vB.compareTo(vA)
                    val aLive = a.contains("live", ignoreCase = true) || a.contains("native-audio", ignoreCase = true)
                    val bLive = b.contains("live", ignoreCase = true) || b.contains("native-audio", ignoreCase = true)
                    if (aLive != bLive) return@Comparator if (aLive) -1 else 1
                    b.compareTo(a)
                })

            for (model in rankedExtra) {
                if (seen.add(model)) {
                    candidates.add(ModelCandidate(model, model, model))
                }
            }
        }

        return candidates
    }

    /**
     * Actually opens a Gemini Live BidiGenerateContent WebSocket, sends the setup frame,
     * and waits for setupComplete (handling both text and binary WebSocket frames).
     * Tests v1beta first, then v1alpha if rejected.
     */
    suspend fun probeLiveWebSocket(key: String, cleanModelName: String): LiveProbeResult = withContext(Dispatchers.IO) {
        val clean = ModelNormalizer.cleanName(cleanModelName)
        val versionsToTry = listOf("v1beta", "v1alpha")
        var lastError: String? = null

        for (apiVer in versionsToTry) {
            val result = probeSingleLiveEndpoint(key, clean, apiVer)
            if (result.success) {
                liveApiVersionCache[clean] = apiVer
                return@withContext result
            }
            lastError = result.error
        }

        LiveProbeResult(
            model = clean,
            success = false,
            apiVersion = "v1beta",
            error = lastError ?: "Live handshake failed"
        )
    }

    private suspend fun probeSingleLiveEndpoint(
        key: String,
        cleanModelName: String,
        apiVersion: String
    ): LiveProbeResult {
        val start = System.currentTimeMillis()
        val deferred = CompletableDeferred<LiveProbeResult>()
        val url =
            "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.$apiVersion.GenerativeService.BidiGenerateContent?key=$key"

        val request = Request.Builder()
            .url(url)
            .header("x-goog-api-key", key)
            .build()

        var wsRef: WebSocket? = null
        wsRef = httpClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, response: Response) {
                val setupFrame = JSONObject().put(
                    "setup",
                    JSONObject().apply {
                        put("model", ModelNormalizer.forGeminiApi(cleanModelName))
                        put("generationConfig", JSONObject().apply {
                            put("responseModalities", JSONArray().put("AUDIO"))
                        })
                    }
                )
                ws.send(setupFrame.toString())
            }

            override fun onMessage(ws: WebSocket, text: String) {
                handleProbeMessage(ws, text)
            }

            override fun onMessage(ws: WebSocket, bytes: ByteString) {
                handleProbeMessage(ws, bytes.utf8())
            }

            private fun handleProbeMessage(ws: WebSocket, payload: String) {
                if (deferred.isCompleted) return
                try {
                    val json = JSONObject(payload)
                    if (json.has("setupComplete")) {
                        val elapsed = System.currentTimeMillis() - start
                        ws.close(1000, "Probe complete")
                        deferred.complete(
                            LiveProbeResult(
                                model = cleanModelName,
                                success = true,
                                apiVersion = apiVersion,
                                latencyMs = elapsed
                            )
                        )
                    } else if (json.has("error")) {
                        val errMsg = json.optJSONObject("error")?.optString("message")
                            ?.takeIf { it.isNotBlank() } ?: json.optString("error", "Setup error")
                        ws.close(1000, "Probe error")
                        deferred.complete(
                            LiveProbeResult(
                                model = cleanModelName,
                                success = false,
                                apiVersion = apiVersion,
                                latencyMs = System.currentTimeMillis() - start,
                                error = EngineError.sanitize(errMsg)
                            )
                        )
                    }
                } catch (_: Exception) {}
            }

            override fun onClosing(ws: WebSocket, code: Int, reason: String) {
                try {
                    ws.close(1000, null)
                } catch (_: Exception) {}
                if (!deferred.isCompleted) {
                    val msg = reason.ifBlank { "Closed with code $code" }
                    deferred.complete(
                        LiveProbeResult(
                            model = cleanModelName,
                            success = false,
                            apiVersion = apiVersion,
                            latencyMs = System.currentTimeMillis() - start,
                            error = EngineError.sanitize(msg)
                        )
                    )
                }
            }

            override fun onClosed(ws: WebSocket, code: Int, reason: String) {
                if (!deferred.isCompleted) {
                    val msg = reason.ifBlank { "Closed with code $code" }
                    deferred.complete(
                        LiveProbeResult(
                            model = cleanModelName,
                            success = false,
                            apiVersion = apiVersion,
                            latencyMs = System.currentTimeMillis() - start,
                            error = EngineError.sanitize(msg)
                        )
                    )
                }
            }

            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                if (!deferred.isCompleted) {
                    val httpInfo = response?.let { resp ->
                        val body = try { resp.body?.string()?.take(180) ?: "" } catch (_: Exception) { "" }
                        if (body.isNotBlank()) "HTTP ${resp.code}: $body" else "HTTP ${resp.code}"
                    }
                    deferred.complete(
                        LiveProbeResult(
                            model = cleanModelName,
                            success = false,
                            apiVersion = apiVersion,
                            latencyMs = System.currentTimeMillis() - start,
                            error = EngineError.sanitize(httpInfo ?: t.message ?: "Socket failure")
                        )
                    )
                }
            }
        })

        val result = withTimeoutOrNull(4500L) {
            deferred.await()
        }

        if (result == null) {
            try {
                wsRef.cancel()
            } catch (_: Exception) {}
            return LiveProbeResult(
                model = cleanModelName,
                success = false,
                apiVersion = apiVersion,
                latencyMs = System.currentTimeMillis() - start,
                error = "Timed out waiting for setupComplete ($apiVersion)"
            )
        }
        return result
    }

    private suspend fun probeCandidate(role: Role, cleanModelName: String): Boolean = withContext(Dispatchers.IO) {
        return@withContext try {
            when (role) {
                Role.GROQ_CHAT -> {
                    val key = KeyVault.get(KeyVault.SLOT_GROQ) ?: return@withContext false
                    val json = JSONObject().apply {
                        put("model", cleanModelName)
                        put("messages", JSONArray().put(JSONObject().apply {
                            put("role", "user")
                            put("content", "ping")
                        }))
                        put("max_tokens", 5)
                    }
                    val req = Request.Builder()
                        .url("https://api.groq.com/openai/v1/chat/completions")
                        .header("Authorization", "Bearer $key")
                        .post(json.toString().toRequestBody("application/json".toMediaType()))
                        .build()
                    httpClient.newCall(req).execute().use { resp -> resp.isSuccessful }
                }
                Role.GEMINI_TEXT -> {
                    val key = KeyVault.get(KeyVault.SLOT_GEMINI) ?: return@withContext false
                    val formatted = ModelNormalizer.forGeminiApi(cleanModelName)
                    val json = JSONObject().apply {
                        put("contents", JSONArray().put(JSONObject().apply {
                            put("parts", JSONArray().put(JSONObject().apply {
                                put("text", "ping")
                            }))
                        }))
                        put("generationConfig", JSONObject().apply {
                            put("maxOutputTokens", 5)
                        })
                    }
                    val req = Request.Builder()
                        .url("https://generativelanguage.googleapis.com/v1beta/$formatted:generateContent")
                        .header("x-goog-api-key", key)
                        .post(json.toString().toRequestBody("application/json".toMediaType()))
                        .build()
                    httpClient.newCall(req).execute().use { resp -> resp.isSuccessful }
                }
                Role.GEMINI_LIVE -> {
                    val key = KeyVault.get(KeyVault.SLOT_GEMINI) ?: return@withContext false
                    probeLiveWebSocket(key, cleanModelName).success
                }
                else -> true
            }
        } catch (_: Exception) {
            false
        }
    }
}
