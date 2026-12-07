package com.Two.assistant.engine

object ModelNormalizer {
    /**
     * Strips any "models/" prefix for display, candidate filtering, and internal ranking.
     */
    fun cleanName(raw: String): String {
        var name = raw.trim()
        while (name.startsWith("models/")) {
            name = name.removePrefix("models/")
        }
        return name
    }

    /**
     * Formats for Gemini API calls: ensures "models/<name>" exactly once.
     * Prevents invalid names like "gemini-gemini-4-argon" or "models/models/...".
     */
    fun forGeminiApi(raw: String): String {
        val clean = cleanName(raw)
        return "models/$clean"
    }

    /**
     * Parse Gemini model version after stripping "models/".
     * Regex: gemini-(\d+)(?:\.(\d+))?
     * Returns null if unreadable.
     */
    fun parseGeminiVersion(cleanModelName: String): Double? {
        val regex = Regex("""^gemini-(\d+)(?:\.(\d+))?""", RegexOption.IGNORE_CASE)
        val match = regex.find(cleanModelName) ?: return null
        val major = match.groupValues[1]
        val minor = match.groupValues.getOrNull(2)?.ifBlank { "0" } ?: "0"
        return "$major.$minor".toDoubleOrNull()
    }
}
