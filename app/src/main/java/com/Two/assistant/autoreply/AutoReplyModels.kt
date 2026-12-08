package com.Two.assistant.autoreply

import java.util.Locale

enum class SocialPlatform(
    val id: String,
    val displayName: String,
    val packages: Set<String>
) {
    INSTAGRAM(
        id = "INSTAGRAM",
        displayName = "Instagram",
        packages = setOf("com.instagram.android")
    ),
    FACEBOOK(
        id = "FACEBOOK",
        displayName = "Facebook / Messenger",
        packages = setOf(
            "com.facebook.orca",
            "com.facebook.mlite",
            "com.facebook.katana",
            "com.facebook.lite"
        )
    ),
    WHATSAPP(
        id = "WHATSAPP",
        displayName = "WhatsApp",
        packages = setOf("com.whatsapp", "com.whatsapp.w4b")
    ),
    ALL(
        id = "ALL",
        displayName = "All Apps",
        packages = emptySet()
    );

    companion object {
        fun fromPackage(packageName: String?): SocialPlatform? {
            if (packageName.isNullOrBlank()) return null
            val clean = packageName.trim().lowercase(Locale.ROOT)
            return entries.firstOrNull { it != ALL && clean in it.packages }
        }

        fun parse(raw: String?): SocialPlatform {
            val clean = raw?.trim()?.uppercase(Locale.ROOT).orEmpty()
            return when {
                clean.contains("INSTA") || clean == "IG" -> INSTAGRAM
                clean.contains("FACE") || clean.contains("MESSENGER") || clean == "FB" -> FACEBOOK
                clean.contains("WHATS") || clean == "WA" -> WHATSAPP
                else -> ALL
            }
        }
    }
}

enum class AutoReplyTone(val id: String, val displayName: String, val promptHint: String) {
    NATURAL_HINGLISH(
        id = "NATURAL_HINGLISH",
        displayName = "Natural Hinglish",
        promptHint = "Reply in natural, warm conversational Hinglish (matching the sender's vibe if they write in pure English or Hindi)."
    ),
    FRIENDLY(
        id = "FRIENDLY",
        displayName = "Dostana / Friendly",
        promptHint = "Talk like a chill, warm close friend — casual, natural, helpful, never robotic."
    ),
    PROFESSIONAL(
        id = "PROFESSIONAL",
        displayName = "Polite & Professional",
        promptHint = "Reply politely, clearly, and professionally while remaining courteous and concise."
    ),
    CONCISE(
        id = "CONCISE",
        displayName = "Short & Crisp",
        promptHint = "Keep replies ultra-short, direct, and natural (1 crisp sentence)."
    ),
    WARM_CARING(
        id = "WARM_CARING",
        displayName = "Warm & Caring",
        promptHint = "Reply gently with warmth, care, and thoughtfulness."
    ),
    CUSTOM(
        id = "CUSTOM",
        displayName = "Follow Custom Instruction",
        promptHint = "Follow the user's custom instruction verbatim for tone, language, and content."
    );

    companion object {
        fun fromString(raw: String?): AutoReplyTone {
            val clean = raw?.trim()?.uppercase(Locale.ROOT).orEmpty()
            return entries.firstOrNull {
                it.id == clean || it.displayName.equals(raw?.trim(), ignoreCase = true)
            } ?: when {
                clean.contains("PRO") || clean.contains("FORMAL") -> PROFESSIONAL
                clean.contains("SHORT") || clean.contains("CRISP") -> CONCISE
                clean.contains("FRIEND") || clean.contains("CHILL") -> FRIENDLY
                clean.contains("WARM") || clean.contains("CARE") -> WARM_CARING
                clean.contains("CUSTOM") -> CUSTOM
                else -> NATURAL_HINGLISH
            }
        }
    }
}
