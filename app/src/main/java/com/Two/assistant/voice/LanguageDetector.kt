package com.Two.assistant.voice

object LanguageDetector {
    enum class DetectedLanguage {
        HINDI,
        HINGLISH,
        ENGLISH,
        UNKNOWN
    }

    private val HINGLISH_MARKERS = setOf(
        "hai", "hain", "ho", "kya", "kyun", "kaise", "nahi", "haan",
        "mujhe", "tumhe", "aap", "mera", "meri", "mere", "yaar", "bhai",
        "accha", "theek", "matlab", "karna", "karo", "raha", "rahi", "rahe",
        "chahiye", "batao", "suno", "dekho", "abhi", "phir", "lekin",
        "bahut", "thoda", "kuch", "sab", "wala", "wali", "wale", "kar",
        "do", "bhejo", "kholo", "banao", "ka", "ki", "ke", "ko", "se",
        "mein", "par", "pe", "hum", "tum", "vo", "wo", "kahan", "kab",
        "kitna", "kitne", "kitni", "chal", "chalo", "shuru", "band", "bata"
    )

    fun detect(text: String): DetectedLanguage {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return DetectedLanguage.UNKNOWN

        // Check for Devanagari script (U+0900..U+097F)
        for (ch in trimmed) {
            if (ch in '\u0900'..'\u097F') {
                return DetectedLanguage.HINDI
            }
        }

        // Tokenize by word characters (keeping apostrophes)
        val words = trimmed.lowercase()
            .split("[^a-zA-Z']+".toRegex())
            .filter { it.isNotBlank() }

        if (words.isEmpty()) return DetectedLanguage.UNKNOWN

        var hitCount = 0
        for (w in words) {
            if (HINGLISH_MARKERS.contains(w)) {
                hitCount++
            }
        }

        return if (words.size <= 4) {
            if (hitCount >= 1) DetectedLanguage.HINGLISH else DetectedLanguage.ENGLISH
        } else {
            val ratio = hitCount.toDouble() / words.size.toDouble()
            if (hitCount >= 2 || ratio >= 0.15) {
                DetectedLanguage.HINGLISH
            } else {
                DetectedLanguage.ENGLISH
            }
        }
    }
}
