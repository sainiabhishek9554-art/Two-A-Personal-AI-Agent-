package com.Two.assistant.sentiment

import android.content.Context
import com.Two.assistant.data.NovaPreferences
import com.Two.assistant.voice.LanguageDetector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * Learned communication style profile that smoothly adapts to how the user writes/speaks.
 * Stored locally in DataStore preferences so Two naturally mirrors pace, length, language blend, and warmth.
 */
data class StyleAdaptationProfile(
    val sampleCount: Int = 0,
    val avgWordCount: Float = 8f,
    val hinglishRatio: Float = 0.5f,
    val hindiScriptRatio: Float = 0.0f,
    val englishRatio: Float = 0.5f,
    val emojiRate: Float = 0.1f,
    val energyLevel: Float = 0.45f,
    val slangMarkers: List<String> = emptyList(),
    val lateNightCount: Int = 0,
    val updatedAt: Long = System.currentTimeMillis()
) {
    val lengthPreference: String
        get() = when {
            sampleCount < 2 -> "balanced"
            avgWordCount <= 6.5f -> "short & snappy (1–2 natural sentences)"
            avgWordCount >= 18f -> "thoughtful & detailed when helpful"
            else -> "balanced conversational (2–3 natural sentences)"
        }

    val emojiPreference: String
        get() = when {
            sampleCount < 2 -> "light"
            emojiRate < 0.08f -> "minimal (almost no emojis)"
            emojiRate < 0.45f -> "light & natural (max 1 occasional emoji)"
            else -> "expressive (1–2 warm fitting emojis)"
        }

    val languageBlendLabel: String
        get() = when {
            hindiScriptRatio >= 0.45f -> "Natural Hindi"
            hinglishRatio >= 0.40f -> "Natural conversational Hinglish"
            englishRatio >= 0.70f -> "Clear, warm English"
            else -> "Smooth Hinglish-English blend"
        }

    fun toJson(): String {
        return JSONObject().apply {
            put("sampleCount", sampleCount)
            put("avgWordCount", avgWordCount.toDouble())
            put("hinglishRatio", hinglishRatio.toDouble())
            put("hindiScriptRatio", hindiScriptRatio.toDouble())
            put("englishRatio", englishRatio.toDouble())
            put("emojiRate", emojiRate.toDouble())
            put("energyLevel", energyLevel.toDouble())
            put("lateNightCount", lateNightCount)
            put("updatedAt", updatedAt)
            put("slangMarkers", JSONArray().apply {
                slangMarkers.forEach { put(it) }
            })
        }.toString()
    }

    companion object {
        fun fromJson(raw: String): StyleAdaptationProfile {
            if (raw.isBlank()) return StyleAdaptationProfile()
            return try {
                val obj = JSONObject(raw)
                val arr = obj.optJSONArray("slangMarkers")
                val markers = buildList {
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            val item = arr.optString(i, "").trim()
                            if (item.isNotBlank()) add(item)
                        }
                    }
                }
                StyleAdaptationProfile(
                    sampleCount = obj.optInt("sampleCount", 0),
                    avgWordCount = obj.optDouble("avgWordCount", 8.0).toFloat(),
                    hinglishRatio = obj.optDouble("hinglishRatio", 0.5).toFloat(),
                    hindiScriptRatio = obj.optDouble("hindiScriptRatio", 0.0).toFloat(),
                    englishRatio = obj.optDouble("englishRatio", 0.5).toFloat(),
                    emojiRate = obj.optDouble("emojiRate", 0.1).toFloat(),
                    energyLevel = obj.optDouble("energyLevel", 0.45).toFloat(),
                    slangMarkers = markers,
                    lateNightCount = obj.optInt("lateNightCount", 0),
                    updatedAt = obj.optLong("updatedAt", System.currentTimeMillis())
                )
            } catch (_: Exception) {
                StyleAdaptationProfile()
            }
        }
    }
}

object StyleAdaptationEngine {

    private val trackedSlang = setOf(
        "yaar", "yar", "bhai", "bro", "dude", "boss", "arre", "arey",
        "oye", "jaan", "jaanu", "baby", "babe", "shona", "chill", "mast",
        "sahi", "scene", "vibe", "btw", "lol", "haha", "hehe", "hmm", "accha"
    )

    private val emojiRegex = Regex("[\\p{So}\\p{Cn}❤💕💖🥰😘😍😂😄😁🥳😢😭😔💔😡😠🤔🙄😒😤✨🎉🤗]")

    /**
     * Pure EMA update helper (unit-testable without Android Context).
     */
    fun updateProfile(
        current: StyleAdaptationProfile,
        userText: String,
        hourOfDay: Int = 14
    ): StyleAdaptationProfile {
        val clean = userText.trim()
        if (clean.length < 2) return current

        val words = clean.split(Regex("\\s+")).filter { it.isNotBlank() }
        val wordCount = words.size.toFloat().coerceIn(1f, 80f)
        val alpha = if (current.sampleCount < 5) 0.35f else 0.18f

        val detected = LanguageDetector.detect(clean)
        val isHinglish = if (detected == LanguageDetector.DetectedLanguage.HINGLISH) 1f else 0f
        val isHindi = if (detected == LanguageDetector.DetectedLanguage.HINDI) 1f else 0f
        val isEnglish = if (detected == LanguageDetector.DetectedLanguage.ENGLISH) 1f else 0f

        val emojiCount = emojiRegex.findAll(clean).count().coerceAtMost(5).toFloat()
        val lower = clean.lowercase(Locale.ROOT)
        val exclamations = clean.count { it == '!' }
        val elongated = Regex("(.)\\1{2,}").containsMatchIn(lower)
        val turnEnergy = (0.35f + exclamations * 0.18f + (if (elongated) 0.2f else 0f) + emojiCount * 0.08f)
            .coerceIn(0.15f, 1.0f)

        val matchedSlang = words
            .map { it.lowercase(Locale.ROOT).trim { ch -> !ch.isLetter() } }
            .filter { it in trackedSlang }
        val updatedSlang = (matchedSlang + current.slangMarkers)
            .distinct()
            .take(6)

        val isLateNight = hourOfDay >= 23 || hourOfDay <= 4

        return current.copy(
            sampleCount = current.sampleCount + 1,
            avgWordCount = ema(current.avgWordCount, wordCount, alpha),
            hinglishRatio = ema(current.hinglishRatio, isHinglish, alpha),
            hindiScriptRatio = ema(current.hindiScriptRatio, isHindi, alpha),
            englishRatio = ema(current.englishRatio, isEnglish, alpha),
            emojiRate = ema(current.emojiRate, emojiCount, alpha),
            energyLevel = ema(current.energyLevel, turnEnergy, alpha),
            slangMarkers = updatedSlang,
            lateNightCount = if (isLateNight) current.lateNightCount + 1 else current.lateNightCount,
            updatedAt = System.currentTimeMillis()
        )
    }

    private fun ema(prev: Float, value: Float, alpha: Float): Float {
        return prev * (1f - alpha) + value * alpha
    }

    suspend fun loadProfile(context: Context): StyleAdaptationProfile = withContext(Dispatchers.IO) {
        try {
            val raw = NovaPreferences.getFlow(context, NovaPreferences.KEY_STYLE_PROFILE_JSON, "").first()
            StyleAdaptationProfile.fromJson(raw)
        } catch (_: Exception) {
            StyleAdaptationProfile()
        }
    }

    suspend fun observeUserMessage(
        context: Context,
        userText: String,
        hourOfDay: Int = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
    ): StyleAdaptationProfile = withContext(Dispatchers.IO) {
        val current = loadProfile(context)
        val updated = updateProfile(current, userText, hourOfDay)
        try {
            NovaPreferences.set(context, NovaPreferences.KEY_STYLE_PROFILE_JSON, updated.toJson())
        } catch (_: Exception) {}
        updated
    }

    suspend fun resetProfile(context: Context) = withContext(Dispatchers.IO) {
        try {
            NovaPreferences.set(context, NovaPreferences.KEY_STYLE_PROFILE_JSON, "")
        } catch (_: Exception) {}
    }

    /**
     * Generates a compact natural-mirroring directive injected into the system prompt.
     */
    fun buildPromptDirective(
        profile: StyleAdaptationProfile,
        hourOfDay: Int = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
    ): String {
        val isLateNight = hourOfDay >= 23 || hourOfDay <= 4
        if (profile.sampleCount < 2) {
            return if (isLateNight) {
                "ADAPTATION: Late-night hours right now — keep your tone softer, calmer, and cozy."
            } else ""
        }

        val vibeDesc = when {
            profile.energyLevel >= 0.68f -> "warm, lively, expressive"
            profile.energyLevel <= 0.35f -> "calm, gentle, grounded"
            else -> "relaxed, natural, easygoing"
        }

        val slangHint = if (profile.slangMarkers.isNotEmpty()) {
            " Mirror occasional natural phrasing like (${profile.slangMarkers.take(4).joinToString(", ")}) lightly — never force or overdo it."
        } else ""

        val nightHint = if (isLateNight) {
            " It's late night — soften your pace and be slightly cozier/kinder."
        } else ""

        return buildString {
            append("Learned User Style (${profile.sampleCount} turns): ")
            append("Language blend = ${profile.languageBlendLabel}. ")
            append("Ideal reply length = ${profile.lengthPreference}. ")
            append("Energy/vibe = $vibeDesc. ")
            append("Emojis = ${profile.emojiPreference}.")
            append(slangHint)
            append(nightHint)
        }
    }
}
