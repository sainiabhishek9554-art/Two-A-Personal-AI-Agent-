package com.Two.assistant.vision

import android.content.Context
import android.util.Base64
import com.Two.assistant.data.KeyVault
import com.Two.assistant.engine.ModelManager
import com.Two.assistant.engine.ModelNormalizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class VisionSnapshot(
    val isCameraActive: Boolean = false,
    val useFrontCamera: Boolean = true,
    val faceCount: Int = 0,
    val recognizedName: String? = null,
    val isOwner: Boolean = false,
    val confidencePercent: Int = 0,
    val moodHint: String = "",
    val lastUpdatedMs: Long = 0L
)

object VisionStateManager {
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    private val _snapshot = MutableStateFlow(VisionSnapshot())
    val snapshot: StateFlow<VisionSnapshot> = _snapshot.asStateFlow()

    @Volatile
    var latestFrameJpeg: ByteArray? = null
        private set

    fun setCameraActive(active: Boolean, useFrontCamera: Boolean = _snapshot.value.useFrontCamera) {
        if (!active) {
            latestFrameJpeg = null
            _snapshot.value = VisionSnapshot(
                isCameraActive = false,
                useFrontCamera = useFrontCamera
            )
        } else {
            _snapshot.value = _snapshot.value.copy(
                isCameraActive = true,
                useFrontCamera = useFrontCamera,
                lastUpdatedMs = System.currentTimeMillis()
            )
        }
    }

    fun setCameraFacing(useFront: Boolean) {
        _snapshot.value = _snapshot.value.copy(useFrontCamera = useFront)
    }

    fun updateRecognition(
        faceCount: Int,
        recognizedName: String?,
        isOwner: Boolean,
        confidencePercent: Int,
        moodHint: String
    ) {
        _snapshot.value = _snapshot.value.copy(
            isCameraActive = true,
            faceCount = faceCount,
            recognizedName = recognizedName,
            isOwner = isOwner,
            confidencePercent = confidencePercent,
            moodHint = moodHint,
            lastUpdatedMs = System.currentTimeMillis()
        )
    }

    fun updateFrameJpeg(jpegBytes: ByteArray) {
        if (jpegBytes.isNotEmpty()) {
            latestFrameJpeg = jpegBytes
        }
    }

    fun clear() {
        latestFrameJpeg = null
        _snapshot.value = VisionSnapshot(isCameraActive = false, useFrontCamera = _snapshot.value.useFrontCamera)
    }

    fun buildVisionContextSummary(context: Context): String {
        val profiles = FaceProfileStore.ensureLoaded(context)
        val ownerName = profiles.firstOrNull { it.isOwner }?.name
        val snap = _snapshot.value
        val enrolledSummary = if (profiles.isEmpty()) {
            "0 faces enrolled yet (user can enroll in Settings -> Face Recognition & Vision)"
        } else {
            val names = profiles.joinToString(", ") { if (it.isOwner) "${it.name} (Primary Owner)" else it.name }
            "${profiles.size} enrolled profile(s): $names"
        }

        val liveStatus = if (!snap.isCameraActive) {
            "Live Camera: OFF (user can tap Camera icon in Talk screen when they want you to see them)"
        } else {
            val facing = if (snap.useFrontCamera) "Front Camera" else "Back Camera"
            val who = when {
                snap.faceCount == 0 -> "No face currently visible in frame"
                snap.recognizedName != null -> {
                    val ownerTag = if (snap.isOwner) " [VERIFIED PRIMARY OWNER]" else " [KNOWN PERSON]"
                    "Recognized: ${snap.recognizedName}$ownerTag (${snap.confidencePercent}% confidence, expression: ${snap.moodHint.ifBlank { "neutral" }}, total faces: ${snap.faceCount})"
                }
                else -> "Unknown / unrecognized person in frame (${snap.faceCount} face(s), expression: ${snap.moodHint.ifBlank { "neutral" }})"
            }
            "Live Camera: ACTIVE ($facing) — $who"
        }

        val ownerLine = if (!ownerName.isNullOrBlank()) "Verified Owner Face Profile: $ownerName\n        " else ""
        return "${ownerLine}Face Profiles: $enrolledSummary\n        $liveStatus"
    }

    suspend fun describeCameraFrame(question: String = ""): String? = withContext(Dispatchers.IO) {
        val frame = latestFrameJpeg ?: return@withContext null
        val geminiKey = KeyVault.get(KeyVault.SLOT_GEMINI)
        if (geminiKey.isNullOrBlank()) return@withContext null

        val snap = _snapshot.value
        val identityHint = when {
            snap.recognizedName != null ->
                "On-device verified face recognition identified '${snap.recognizedName}'${if (snap.isOwner) " (Primary Owner)" else ""} at ${snap.confidencePercent}% confidence (mood: ${snap.moodHint})."
            snap.faceCount > 0 ->
                "On-device face detection sees ${snap.faceCount} unrecognized face(s) (mood: ${snap.moodHint})."
            else ->
                "No face was detected by on-device tracker in this frame."
        }

        val promptText = buildString {
            append("You are analyzing a live phone camera frame for the user's AI assistant. ")
            append(identityHint).append(" ")
            if (question.isNotBlank()) {
                append("Answer the user's visual question concisely and accurately: ").append(question)
            } else {
                append("Briefly describe what is visible in the camera view (people, expression, lighting, surroundings, objects) in 2-3 clear sentences.")
            }
            append(" Never invent details that are not clearly visible.")
        }

        try {
            val model = ModelManager.resolveModel(ModelManager.Role.GEMINI_TEXT)
            val formattedModel = ModelNormalizer.forGeminiApi(model)
            val b64 = Base64.encodeToString(frame, Base64.NO_WRAP)

            val reqJson = JSONObject().apply {
                put("contents", JSONArray().put(JSONObject().apply {
                    put("parts", JSONArray().apply {
                        put(JSONObject().put("text", promptText))
                        put(JSONObject().put("inlineData", JSONObject().apply {
                            put("mimeType", "image/jpeg")
                            put("data", b64)
                        }))
                    })
                }))
                put("generationConfig", JSONObject().apply {
                    put("maxOutputTokens", 260)
                    put("temperature", 0.25)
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
