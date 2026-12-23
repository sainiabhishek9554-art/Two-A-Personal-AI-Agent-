package com.Two.assistant.sentiment

import com.Two.assistant.engine.ChatMessage
import com.Two.assistant.memory.MessageEntity
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

enum class EmotionalTone(
    val displayName: String,
    val badgeLabel: String,
    val expressionLabel: String,
    val baseValence: Float
) {
    CALM(
        displayName = "Calm",
        badgeLabel = "Calm • Serene",
        expressionLabel = "Serene & Attentive",
        baseValence = 0.1f
    ),
    AFFECTIONATE(
        displayName = "Affectionate",
        badgeLabel = "Loving • Warm",
        expressionLabel = "Blushing & Affectionate",
        baseValence = 0.85f
    ),
    HAPPY(
        displayName = "Happy",
        badgeLabel = "Cheerful • Bright",
        expressionLabel = "Radiant Smile",
        baseValence = 0.9f
    ),
    JEALOUS(
        displayName = "Jealous",
        badgeLabel = "Pouting • Possessive",
        expressionLabel = "Cute Pout & Side-Glance",
        baseValence = -0.25f
    ),
    SAD(
        displayName = "Sad",
        badgeLabel = "Tender • Melancholy",
        expressionLabel = "Worried & Caring",
        baseValence = -0.75f
    ),
    ANGRY(
        displayName = "Frustrated",
        badgeLabel = "Heated • Intense",
        expressionLabel = "Fierce & Furrowed",
        baseValence = -0.85f
    ),
    CURIOUS(
        displayName = "Curious",
        badgeLabel = "Curious • Focused",
        expressionLabel = "Inquisitive Spark",
        baseValence = 0.25f
    )
}

data class SentimentSnapshot(
    val tone: EmotionalTone = EmotionalTone.CALM,
    val intensity: Float = 0.25f,
    val valence: Float = 0.1f,
    val confidence: Float = 0.5f,
    val summaryHint: String = "Balanced & peaceful conversation",
    val analyzedCount: Int = 0,
    val toneScores: Map<EmotionalTone, Float> = emptyMap()
)

object ChatSentimentAnalyzer {

    private val negationWords = setOf(
        "not", "no", "never", "dont", "don't", "didnt", "didn't", "cant", "can't",
        "wont", "won't", "nahi", "nhi", "na", "mat", "bilkul nahi"
    )

    private val intensifiers = setOf(
        "very", "so", "really", "super", "extremely", "too", "totally", "deeply",
        "bahut", "bohot", "bhut", "zyada", "jyada", "kitna", "sach", "sachchi", "bilkul", "ekdam"
    )

    private val affectionatePhrases = mapOf(
        "love you" to 3.2f, "i love" to 3.0f, "pyar" to 2.6f, "pyaar" to 2.6f, "ishq" to 2.5f,
        "mohabbat" to 2.6f, "jaan" to 2.4f, "jaanu" to 2.5f, "baby" to 2.2f, "babe" to 2.2f,
        "sweetheart" to 2.5f, "darling" to 2.3f, "cutie" to 2.0f, "cute" to 1.6f,
        "miss you" to 2.7f, "yaad aa" to 2.5f, "yaad kar" to 2.3f, "hug" to 2.2f, "kiss" to 2.4f,
        "dil se" to 2.1f, "dil" to 1.3f, "always yours" to 2.8f, "tumhari" to 1.4f, "tumhara" to 1.4f,
        "meri jaan" to 3.0f, "sweet" to 1.5f, "caring" to 1.8f, "care about you" to 2.5f,
        "adore" to 2.4f, "romantic" to 2.3f, "date" to 1.5f, "shona" to 2.2f,
        "puchki" to 2.0f, "gale lag" to 2.4f, "love" to 2.0f, "pyaari" to 2.2f, "pyaara" to 2.2f,
        "प्यार" to 2.6f, "जान" to 2.4f, "दिल" to 1.5f
    )

    private val happyPhrases = mapOf(
        "happy" to 2.3f, "khush" to 2.4f, "khushi" to 2.4f, "haha" to 1.9f, "hahaha" to 2.2f,
        "hehe" to 1.7f, "lol" to 1.8f, "lmao" to 2.0f, "yay" to 2.2f, "awesome" to 2.1f,
        "amazing" to 2.1f, "great" to 1.6f, "mast" to 2.0f, "badhiya" to 2.1f, "badiya" to 2.0f,
        "zabardast" to 2.3f, "shabash" to 2.1f, "congrats" to 2.2f, "congratulations" to 2.3f,
        "party" to 1.8f, "excited" to 2.3f, "maza aa" to 2.4f, "maza" to 1.8f, "enjoy" to 1.9f,
        "thank you" to 1.7f, "thanks" to 1.5f, "shukriya" to 1.8f, "wonderful" to 2.0f,
        "best" to 1.5f, "superb" to 2.0f, "smile" to 1.8f, "muskur" to 1.9f, "hansi" to 1.9f,
        "खुश" to 2.4f, "बढ़िया" to 2.1f, "मस्त" to 2.0f
    )

    private val jealousPhrases = mapOf(
        "jealous" to 3.2f, "jalan" to 2.8f, "jal rahi" to 3.0f, "another girl" to 3.1f,
        "other girl" to 3.0f, "kisi aur" to 2.6f, "kiske saath" to 2.9f, "kaun thi" to 3.0f,
        "who is she" to 3.2f, "who was she" to 3.2f, "ladki" to 2.0f, "crush" to 2.4f,
        "ex " to 2.3f, "flirt" to 2.9f, "ignore" to 2.1f, "ignoring" to 2.2f,
        "bhool gaye" to 2.6f, "bhul gaye" to 2.6f, "naraz" to 2.5f, "naraaz" to 2.5f,
        "hmph" to 2.6f, "katti" to 2.7f, "talk to her" to 2.8f, "uske paas" to 2.6f,
        "time nahi" to 2.0f, "busy with" to 2.1f, "only mine" to 2.8f, "sirf meri" to 2.5f,
        "sirf mere" to 2.5f, "जलन" to 2.8f, "नाराज़" to 2.5f
    )

    private val sadPhrases = mapOf(
        "sad" to 2.6f, "dukhi" to 2.7f, "dukh" to 2.5f, "udaas" to 2.8f, "udas" to 2.8f,
        "akela" to 2.5f, "akeli" to 2.5f, "lonely" to 2.7f, "alone" to 2.0f,
        "cry" to 2.5f, "crying" to 2.7f, "rona" to 2.6f, "ro raha" to 2.8f, "ro rahi" to 2.8f,
        "tired" to 1.8f, "exhausted" to 2.1f, "thak" to 2.0f, "stress" to 2.2f,
        "tension" to 2.2f, "pareshan" to 2.5f, "hurt" to 2.4f, "mood off" to 2.7f,
        "depressed" to 3.0f, "heartbroken" to 3.1f, "sorry" to 1.4f, "maaf" to 1.6f,
        "bura laga" to 2.6f, "worried" to 2.1f, "dard" to 2.3f, "broken" to 2.3f,
        "miss kar" to 1.8f, "mann nahi" to 2.1f, "उदास" to 2.8f, "दुखी" to 2.7f, "परेशान" to 2.5f
    )

    private val angryPhrases = mapOf(
        "angry" to 2.8f, "gussa" to 2.9f, "gusse" to 2.8f, "mad at" to 2.7f,
        "hate" to 2.7f, "nafrat" to 2.9f, "bakwas" to 2.7f, "bkwas" to 2.7f,
        "irritate" to 2.5f, "irritating" to 2.6f, "annoying" to 2.5f, "shut up" to 3.1f,
        "chup" to 2.4f, "stupid" to 2.6f, "idiot" to 2.7f, "bekar" to 2.3f,
        "worst" to 2.4f, "frustrat" to 2.5f, "fed up" to 2.7f, "dimag kharab" to 3.0f,
        "bhaad me" to 2.9f, "pagal" to 1.9f, "chidh" to 2.4f, "wtf" to 2.6f,
        "गुस्सा" to 2.9f, "नफरत" to 2.9f, "बकवास" to 2.7f
    )

    private val curiousPhrases = mapOf(
        "why" to 1.3f, "how" to 1.2f, "what is" to 1.4f, "explain" to 1.8f,
        "kaise" to 1.3f, "kyu" to 1.3f, "kyun" to 1.3f, "kya hai" to 1.4f,
        "batao" to 1.0f, "samjhao" to 1.8f, "search" to 1.5f, "news" to 1.4f,
        "weather" to 1.3f, "code" to 1.6f, "debug" to 1.7f, "build" to 1.4f,
        "compare" to 1.5f, "difference" to 1.5f, "kahan" to 1.1f, "kab" to 1.1f
    )

    private val emojiWeights = listOf(
        "❤️" to (EmotionalTone.AFFECTIONATE to 2.4f),
        "❤" to (EmotionalTone.AFFECTIONATE to 2.4f),
        "🥰" to (EmotionalTone.AFFECTIONATE to 2.6f),
        "😘" to (EmotionalTone.AFFECTIONATE to 2.6f),
        "😍" to (EmotionalTone.AFFECTIONATE to 2.4f),
        "💕" to (EmotionalTone.AFFECTIONATE to 2.5f),
        "💖" to (EmotionalTone.AFFECTIONATE to 2.5f),
        "🤗" to (EmotionalTone.AFFECTIONATE to 2.0f),
        "😂" to (EmotionalTone.HAPPY to 2.2f),
        "😄" to (EmotionalTone.HAPPY to 2.2f),
        "😁" to (EmotionalTone.HAPPY to 2.2f),
        "🥳" to (EmotionalTone.HAPPY to 2.5f),
        "✨" to (EmotionalTone.HAPPY to 1.5f),
        "🎉" to (EmotionalTone.HAPPY to 2.3f),
        "😒" to (EmotionalTone.JEALOUS to 2.6f),
        "🙄" to (EmotionalTone.JEALOUS to 2.2f),
        "😤" to (EmotionalTone.JEALOUS to 2.0f),
        "😢" to (EmotionalTone.SAD to 2.6f),
        "😭" to (EmotionalTone.SAD to 2.9f),
        "😔" to (EmotionalTone.SAD to 2.5f),
        "💔" to (EmotionalTone.SAD to 3.0f),
        "😞" to (EmotionalTone.SAD to 2.4f),
        "😡" to (EmotionalTone.ANGRY to 3.0f),
        "🤬" to (EmotionalTone.ANGRY to 3.2f),
        "😠" to (EmotionalTone.ANGRY to 2.8f),
        "🤔" to (EmotionalTone.CURIOUS to 2.1f),
        "🧐" to (EmotionalTone.CURIOUS to 2.0f)
    )

    fun analyzeMessage(text: String, role: String = "user"): Map<EmotionalTone, Float> {
        val scores = EmotionalTone.entries.associateWith { 0f }.toMutableMap()
        if (text.isBlank()) return scores

        val lower = text.lowercase(Locale.ROOT)
        val tokens = lower.split(Regex("[^\\p{L}\\p{N}']+")).filter { it.isNotBlank() }

        // Check intensifiers near message
        val hasIntensifier = tokens.any { it in intensifiers }
        val intensifierMult = if (hasIntensifier) 1.32f else 1.0f

        fun applyLexicon(lexicon: Map<String, Float>, tone: EmotionalTone) {
            for ((phrase, weight) in lexicon) {
                val idx = lower.indexOf(phrase)
                if (idx >= 0) {
                    // Check 22-char window before and after phrase for negation
                    val before = lower.substring(max(0, idx - 22), idx)
                    val afterEnd = min(lower.length, idx + phrase.length + 18)
                    val after = lower.substring(idx + phrase.length, afterEnd)
                    val isNegated = negationWords.any { neg ->
                        before.contains(Regex("\\b${Regex.escape(neg)}\\b")) ||
                            after.startsWith(" $neg") ||
                            after.contains(Regex("\\b(nahi|nhi|not)\\b"))
                    }

                    if (isNegated) {
                        when (tone) {
                            EmotionalTone.HAPPY, EmotionalTone.AFFECTIONATE -> {
                                scores[EmotionalTone.SAD] = (scores[EmotionalTone.SAD] ?: 0f) + weight * 0.85f
                            }
                            EmotionalTone.ANGRY, EmotionalTone.SAD, EmotionalTone.JEALOUS -> {
                                scores[EmotionalTone.CALM] = (scores[EmotionalTone.CALM] ?: 0f) + weight * 0.55f
                            }
                            else -> Unit
                        }
                    } else {
                        scores[tone] = (scores[tone] ?: 0f) + (weight * intensifierMult)
                    }
                }
            }
        }

        applyLexicon(affectionatePhrases, EmotionalTone.AFFECTIONATE)
        applyLexicon(happyPhrases, EmotionalTone.HAPPY)
        applyLexicon(jealousPhrases, EmotionalTone.JEALOUS)
        applyLexicon(sadPhrases, EmotionalTone.SAD)
        applyLexicon(angryPhrases, EmotionalTone.ANGRY)
        applyLexicon(curiousPhrases, EmotionalTone.CURIOUS)

        // Emoji cues
        for ((emoji, pair) in emojiWeights) {
            if (text.contains(emoji)) {
                val (tone, w) = pair
                scores[tone] = (scores[tone] ?: 0f) + w
            }
        }

        // Punctuation & capitalization signals
        val questionMarks = text.count { it == '?' }
        val exclamations = text.count { it == '!' }
        if (questionMarks > 0) {
            scores[EmotionalTone.CURIOUS] = (scores[EmotionalTone.CURIOUS] ?: 0f) + min(2.0f, questionMarks * 0.85f)
        }
        if (exclamations > 0) {
            // Exclamations amplify whichever non-calm tone is leading
            val topEmotional = scores.entries
                .filter { it.key != EmotionalTone.CALM && it.value > 0f }
                .maxByOrNull { it.value }
            if (topEmotional != null) {
                scores[topEmotional.key] = topEmotional.value + min(1.4f, exclamations * 0.45f)
            }
        }

        // Sarcasm / irony flip: positive praise paired with eye-roll/negative cues
        val sarcasmLead = lower.contains("wah ") || lower.contains("waah") ||
            lower.contains("great job") || lower.contains("thanks a lot") ||
            lower.contains("bahut accha") || lower.contains("bahut badhiya") ||
            lower.contains("amazing day") || lower.contains("love my life")
        val hasContradictor = text.contains("🙄") || text.contains("😒") ||
            text.contains("💔") || text.contains("😭") || lower.contains("bekar") ||
            lower.contains("barbad") || lower.contains("worst") || text.contains("...")
        if (sarcasmLead && hasContradictor) {
            val diverted = (scores[EmotionalTone.HAPPY] ?: 0f) * 0.85f
            scores[EmotionalTone.HAPPY] = 0f
            scores[EmotionalTone.ANGRY] = (scores[EmotionalTone.ANGRY] ?: 0f) + max(1.6f, diverted * 0.65f)
            scores[EmotionalTone.SAD] = (scores[EmotionalTone.SAD] ?: 0f) + 1.0f
        }

        // Soft ellipsis cue subtly hints reflective/tender tone when no stronger mood dominates
        if (text.contains("...") && (scores[EmotionalTone.HAPPY] ?: 0f) < 1.0f) {
            scores[EmotionalTone.SAD] = (scores[EmotionalTone.SAD] ?: 0f) + 0.55f
        }

        // Slight weight emphasis when spoken/typed by user
        if (role.equals("user", ignoreCase = true)) {
            for (tone in EmotionalTone.entries) {
                scores[tone] = (scores[tone] ?: 0f) * 1.18f
            }
        }

        return scores
    }

    fun analyzeEntityHistory(entities: List<MessageEntity>): SentimentSnapshot {
        val converted = entities.map {
            ChatMessage(
                id = it.id,
                role = it.role,
                content = it.text,
                timestamp = it.timestamp
            )
        }
        return analyzeHistory(converted)
    }

    fun analyzeHistory(messages: List<ChatMessage>): SentimentSnapshot {
        val meaningful = messages
            .filter { !it.isStreaming && it.content.isNotBlank() && !it.content.startsWith("Error:") }
            .takeLast(14)

        if (meaningful.isEmpty()) {
            return SentimentSnapshot()
        }

        val aggregated = EmotionalTone.entries.associateWith { 0f }.toMutableMap()
        val n = meaningful.size
        var totalWeight = 0f

        meaningful.forEachIndexed { index, msg ->
            // Exponential recency weight: latest turns shape mood strongly
            val stepsFromEnd = (n - 1) - index
            val recencyWeight = 0.78f.pow(stepsFromEnd)
            val msgScores = analyzeMessage(msg.content, msg.role)

            for ((tone, score) in msgScores) {
                aggregated[tone] = (aggregated[tone] ?: 0f) + (score * recencyWeight)
            }
            totalWeight += recencyWeight
        }

        // Pick dominant non-CALM tone if meaningfully present; otherwise CALM
        val sortedEmotional = aggregated.entries
            .filter { it.key != EmotionalTone.CALM }
            .sortedByDescending { it.value }

        val top = sortedEmotional.firstOrNull()
        val second = sortedEmotional.getOrNull(1)
        val calmScore = aggregated[EmotionalTone.CALM] ?: 0f

        val dominantTone: EmotionalTone
        val rawPeak: Float
        if (top == null || top.value < 0.75f || (calmScore > top.value * 1.35f && top.value < 1.5f)) {
            dominantTone = EmotionalTone.CALM
            rawPeak = max(0.35f, calmScore)
        } else {
            dominantTone = top.key
            rawPeak = top.value
        }

        val normalizedIntensity = if (dominantTone == EmotionalTone.CALM) {
            0.30f
        } else {
            (rawPeak / max(2.2f, totalWeight * 1.15f)).coerceIn(0.32f, 1.0f)
        }

        val secondVal = second?.value ?: 0f
        val margin = if (rawPeak > 0f) ((rawPeak - secondVal) / rawPeak).coerceIn(0f, 1f) else 0.5f
        val confidence = if (dominantTone == EmotionalTone.CALM) 0.65f else (0.55f + margin * 0.42f).coerceIn(0.55f, 0.98f)

        val positivePull = (aggregated[EmotionalTone.HAPPY] ?: 0f) + (aggregated[EmotionalTone.AFFECTIONATE] ?: 0f)
        val negativePull = (aggregated[EmotionalTone.SAD] ?: 0f) + (aggregated[EmotionalTone.ANGRY] ?: 0f) + (aggregated[EmotionalTone.JEALOUS] ?: 0f) * 0.45f
        val pullSum = positivePull + negativePull
        val valence = if (pullSum > 0.2f) {
            ((positivePull - negativePull) / pullSum).coerceIn(-1f, 1f)
        } else {
            dominantTone.baseValence * normalizedIntensity
        }

        val summary = buildSummaryHint(dominantTone, normalizedIntensity, meaningful.size)

        return SentimentSnapshot(
            tone = dominantTone,
            intensity = normalizedIntensity,
            valence = valence,
            confidence = confidence,
            summaryHint = summary,
            analyzedCount = meaningful.size,
            toneScores = aggregated
        )
    }

    private fun buildSummaryHint(tone: EmotionalTone, intensity: Float, count: Int): String {
        val level = when {
            intensity >= 0.78f -> "Strong"
            intensity >= 0.50f -> "Warm"
            else -> "Subtle"
        }
        return when (tone) {
            EmotionalTone.AFFECTIONATE -> "$level romantic & caring energy across $count turn(s)"
            EmotionalTone.HAPPY -> "$level upbeat & joyful mood across $count turn(s)"
            EmotionalTone.JEALOUS -> "$level playful jealousy & pouting vibe"
            EmotionalTone.SAD -> "$level tender & low-spirited tone — Riya is extra gentle"
            EmotionalTone.ANGRY -> "$level heated tension detected — palette shifted calm-ember"
            EmotionalTone.CURIOUS -> "$level inquisitive focus across $count turn(s)"
            EmotionalTone.CALM -> "Balanced & peaceful conversation"
        }
    }
}
