package com.Two.assistant.data

object KeyTypeDetector {
    enum class KeyType {
        GROQ,
        GEMINI,
        UNKNOWN,
        EMPTY
    }

    sealed class ValidationResult {
        object Valid : ValidationResult()
        data class Mismatched(
            val detectedType: KeyType,
            val message: String,
            val suggestedSlot: String
        ) : ValidationResult()
        data class Invalid(val message: String) : ValidationResult()
    }

    fun detectType(key: String): KeyType {
        val trimmed = key.trim()
        if (trimmed.isEmpty()) return KeyType.EMPTY
        if (trimmed.startsWith("gsk_")) return KeyType.GROQ
        if (trimmed.startsWith("AQ.") || trimmed.startsWith("AIza")) return KeyType.GEMINI
        // Groq keys almost always start with gsk_. If it has whitespace it's invalid
        if (trimmed.contains(" ") || trimmed.contains("\n")) return KeyType.UNKNOWN
        // Accept other non-empty Gemini keys without whitespace
        return KeyType.GEMINI
    }

    fun validateForSlot(targetSlot: String, key: String): ValidationResult {
        val trimmed = key.trim()
        if (trimmed.isEmpty()) {
            return ValidationResult.Valid
        }
        val detected = detectType(trimmed)

        return when (targetSlot) {
            KeyVault.SLOT_GROQ -> {
                if (detected == KeyType.GEMINI) {
                    ValidationResult.Mismatched(
                        detectedType = KeyType.GEMINI,
                        message = "Ye Gemini key lagti hai, Groq key gsk_ se shuru hoti hai",
                        suggestedSlot = KeyVault.SLOT_GEMINI
                    )
                } else if (!trimmed.startsWith("gsk_")) {
                    ValidationResult.Invalid("Groq key 'gsk_' se shuru honi chahiye")
                } else {
                    ValidationResult.Valid
                }
            }
            KeyVault.SLOT_GEMINI -> {
                if (detected == KeyType.GROQ) {
                    ValidationResult.Mismatched(
                        detectedType = KeyType.GROQ,
                        message = "Ye Groq key lagti hai (gsk_), Gemini key AIza ya AQ. se shuru hoti hai",
                        suggestedSlot = KeyVault.SLOT_GROQ
                    )
                } else {
                    ValidationResult.Valid
                }
            }
            else -> ValidationResult.Valid
        }
    }
}
