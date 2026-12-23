package com.Two.assistant.sentiment

import java.util.Calendar
import java.util.Locale

/**
 * Rich empathy & vocal pacing directive produced from conversation tone, subtext,
 * user energy, and time-of-day awareness.
 */
data class EmpathyDirective(
    val tone: EmotionalTone,
    val subtextNote: String,
    val responseGoal: String,
    val suggestedReplyLength: String,
    val speechRateMultiplier: Float,
    val pitchMultiplier: Float,
    val voiceDeliveryNote: String,
    val promptGuidance: String
)

object EmpathyPacingEngine {

    private val sarcasmMarkers = listOf(
        "wah ", "waah", "great job", "thanks a lot", "bahut badhiya", "bahut accha",
        "bilkul mast", "wonderful", "amazing day", "kya din tha", "love my life"
    )
    private val sarcasmContradictors = listOf(
        "🙄", "😒", "💔", "😭", "sigh", "bekar", "barbad", "bakwas", "worst", "fml", "not", "nahi"
    )
    private val ventingMarkers = listOf(
        "bas sun", "just listen", "sun le", "bata raha", "thak gaya", "thak gayi",
        "dimag kharab", "mood off", "mann nahi", "akela", "lonely", "exhausted", "overwhelmed"
    )
    private val adviceMarkers = listOf(
        "kya karun", "kya karu", "what should i do", "suggest", "advice", "idea", "solution", "help me fix", "kaise karu"
    )

    fun detectSubtext(latestUserText: String, tone: EmotionalTone, hourOfDay: Int): String {
        val clean = latestUserText.trim()
        val lower = clean.lowercase(Locale.ROOT)
        val isLateNight = hourOfDay >= 23 || hourOfDay <= 4

        val looksSarcastic = sarcasmMarkers.any { lower.contains(it) } &&
            (sarcasmContradictors.any { lower.contains(it) } || clean.contains("..."))
        val isVenting = ventingMarkers.any { lower.contains(it) }
        val wantsAdvice = adviceMarkers.any { lower.contains(it) }

        return when {
            looksSarcastic -> "Possible sarcasm/irony detected — don't take positive words literally; acknowledge the real frustration playfully or gently."
            isVenting && !wantsAdvice -> "User seems to be venting, not asking for a lecture — listen warmly first and validate before suggesting fixes."
            tone == EmotionalTone.SAD && isLateNight -> "Late-night vulnerability — stay extra gentle, reassuring, unhurried, and comforting."
            tone == EmotionalTone.SAD -> "Low or tender mood — respond softly with genuine care, short warm sentences, no toxic positivity."
            tone == EmotionalTone.ANGRY -> "Frustrated/heated moment — stay steady, calm, non-defensive, and on their side without sounding preachy."
            tone == EmotionalTone.JEALOUS -> "Playful teasing/possessive mood — respond with affectionate humor and warmth, stay lighthearted."
            tone == EmotionalTone.AFFECTIONATE -> "Warm/affectionate connection — match genuine closeness and tenderness naturally."
            tone == EmotionalTone.HAPPY -> "Bright upbeat energy — celebrate with them authentically and keep momentum lively."
            tone == EmotionalTone.CURIOUS && wantsAdvice -> "Focused and looking for clear guidance — be sharp, warm, and genuinely helpful."
            isLateNight -> "Late-night quiet vibe — keep tone relaxed, softer, and friendly rather than loud or formal."
            else -> "Balanced conversational flow — stay natural, attentive, and human-paced."
        }
    }

    fun buildDirective(
        snapshot: SentimentSnapshot,
        latestUserText: String = "",
        styleProfile: StyleAdaptationProfile? = null,
        hourOfDay: Int = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    ): EmpathyDirective {
        val isLateNight = hourOfDay >= 23 || hourOfDay <= 4
        val subtext = detectSubtext(latestUserText, snapshot.tone, hourOfDay)
        val isSarcastic = subtext.startsWith("Possible sarcasm")
        val isVenting = subtext.startsWith("User seems to be venting")

        val responseGoal = when {
            isSarcastic -> "READ_BETWEEN_LINES"
            snapshot.tone == EmotionalTone.SAD -> "COMFORT_SOFTLY"
            isVenting -> "LISTEN_AND_VALIDATE"
            snapshot.tone == EmotionalTone.ANGRY -> "GROUND_AND_SUPPORT"
            snapshot.tone == EmotionalTone.JEALOUS -> "PLAYFUL_WARMTH"
            snapshot.tone == EmotionalTone.AFFECTIONATE -> "WARM_CLOSENESS"
            snapshot.tone == EmotionalTone.HAPPY -> "CELEBRATE_ENERGY"
            snapshot.tone == EmotionalTone.CURIOUS -> "CLEAR_WARM_HELP"
            else -> "NATURAL_PRESENCE"
        }

        // Dynamic voice pacing (Android TTS rate/pitch multipliers + Gemini Live/TTS prosody note)
        val baseRate = when {
            snapshot.tone == EmotionalTone.SAD && isLateNight -> 0.86f
            snapshot.tone == EmotionalTone.SAD -> 0.89f
            snapshot.tone == EmotionalTone.AFFECTIONATE -> 0.91f
            snapshot.tone == EmotionalTone.ANGRY -> 0.94f
            snapshot.tone == EmotionalTone.HAPPY && snapshot.intensity >= 0.65f -> 1.07f
            snapshot.tone == EmotionalTone.HAPPY -> 1.04f
            snapshot.tone == EmotionalTone.JEALOUS -> 1.02f
            snapshot.tone == EmotionalTone.CURIOUS -> 1.00f
            isLateNight -> 0.92f
            else -> 0.98f
        }

        val pitch = when {
            snapshot.tone == EmotionalTone.SAD -> 0.94f
            snapshot.tone == EmotionalTone.AFFECTIONATE -> 0.97f
            snapshot.tone == EmotionalTone.ANGRY -> 0.95f
            snapshot.tone == EmotionalTone.HAPPY && snapshot.intensity >= 0.65f -> 1.05f
            snapshot.tone == EmotionalTone.JEALOUS -> 1.03f
            isLateNight -> 0.96f
            else -> 1.00f
        }

        val deliveryNote = when (responseGoal) {
            "COMFORT_SOFTLY" -> "soft, unhurried, gentle cadence with calm breathing pauses"
            "WARM_CLOSENESS" -> "warm, intimate, affectionate tone with slightly slower pacing"
            "GROUND_AND_SUPPORT" -> "calm, steady, reassuring tone — never rushed or sharp"
            "CELEBRATE_ENERGY" -> "bright, smiling, upbeat energy with natural enthusiasm"
            "PLAYFUL_WARMTH" -> "lighthearted, teasing smile in the voice"
            "LISTEN_AND_VALIDATE" -> "attentive, soft, empathetic pace — let feelings land"
            "READ_BETWEEN_LINES" -> "knowing, slightly empathetic warm tone"
            else -> if (isLateNight) "quiet, cozy late-night cadence" else "relaxed, natural conversational cadence"
        }

        val suggestedLength = when {
            isVenting || snapshot.tone == EmotionalTone.SAD -> "short & warm (1–3 gentle sentences, no walls of text)"
            snapshot.tone == EmotionalTone.AFFECTIONATE || snapshot.tone == EmotionalTone.JEALOUS -> "intimate & concise (1–2 expressive lines)"
            styleProfile != null && styleProfile.sampleCount >= 2 -> styleProfile.lengthPreference
            else -> "balanced conversational (2–3 natural sentences)"
        }

        val promptGuidance = buildString {
            appendLine("Detected Mood: ${snapshot.tone.displayName} (intensity ${(snapshot.intensity * 100).toInt()}%, valence ${"%.2f".format(snapshot.valence)})")
            appendLine("Subtext Read: $subtext")
            appendLine("Response Approach: $responseGoal — aim for $suggestedLength")
            appendLine("Voice Pacing / Prosody: Speak with a $deliveryNote.")
            appendLine("HUMAN CONVERSATION RULES (Anti-Robotic):")
            appendLine("- Never open with canned lines like 'Main samajh sakta hoon', 'How can I assist you?', or 'I hear that you are feeling...'")
            appendLine("- Never dump bullet points or unsolicited advice when the user just wants someone to talk to or vent.")
            appendLine("- Never sound overly clinical, formal, or fake-cheerful when they are tired or upset.")
            appendLine("- Notice time & context naturally (e.g., late night = softer cozy check-in, NOT reciting clock/battery stats like a robot).")
            append("- React like someone who genuinely knows them — concise, real, emotionally present.")
        }

        return EmpathyDirective(
            tone = snapshot.tone,
            subtextNote = subtext,
            responseGoal = responseGoal,
            suggestedReplyLength = suggestedLength,
            speechRateMultiplier = baseRate,
            pitchMultiplier = pitch,
            voiceDeliveryNote = deliveryNote,
            promptGuidance = promptGuidance
        )
    }

    /**
     * Combines user's base speed preference with mood-driven pacing multiplier safely clamped for Android TTS.
     */
    fun computeEffectiveSpeechRate(userBaseSpeed: Float, directive: EmpathyDirective): Float {
        val safeBase = if (userBaseSpeed <= 0.1f) 1.0f else userBaseSpeed
        return (safeBase * directive.speechRateMultiplier).coerceIn(0.75f, 1.35f)
    }

    fun computeEffectivePitch(directive: EmpathyDirective): Float {
        return directive.pitchMultiplier.coerceIn(0.88f, 1.12f)
    }
}
