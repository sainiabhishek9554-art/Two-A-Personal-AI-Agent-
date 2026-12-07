package com.Two.assistant.data

enum class LanguagePreference(val displayName: String, val promptInstruction: String) {
    AUTO("Auto (Follow Speech)", "Match the user turn by turn: if they speak Hindi, respond in Hindi. If Hinglish, respond in natural Hinglish. If English, respond in English. Never translate their words."),
    HINDI("Hindi (हिन्दी)", "Respond strictly in clear, natural Hindi (Devanagari script for written or spoken)."),
    HINGLISH("Hinglish", "Respond in conversational Hinglish (Roman script, everyday Hindi-English blend used in India)."),
    ENGLISH("English", "Respond in clear, natural conversational English.");

    companion object {
        fun fromString(value: String): LanguagePreference {
            return entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: AUTO
        }
    }
}
