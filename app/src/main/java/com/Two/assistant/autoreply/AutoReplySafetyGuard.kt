package com.Two.assistant.autoreply

import com.Two.assistant.safety.MoneyBlock
import java.util.Locale

object AutoReplySafetyGuard {
    private val OTP_CONTEXT_REGEX = Regex(
        "(?i)\\b(otp|one[ -]?time[ -]?password|verification code|verify code|pin|cvv|passcode|mpin|upi|credited|debited|a/c|account|txn|transaction)\\b"
    )
    private val DIGITS_REGEX = Regex("\\b\\d{4,8}\\b")

    private val SYSTEM_NOISE_PATTERNS = listOf(
        "checking for new messages",
        "syncing messages",
        "new messages",
        "messages from",
        "missed voice call",
        "missed video call",
        "incoming voice call",
        "incoming video call",
        "ongoing call",
        "tap to view",
        "is typing",
        "recording audio",
        "backup in progress",
        "finished backup"
    )

    private val SYSTEM_SENDER_TITLES = setOf(
        "whatsapp",
        "whatsapp business",
        "instagram",
        "facebook",
        "messenger",
        "you",
        "me"
    )

    fun normalizeSenderKey(platform: SocialPlatform, senderName: String): String {
        val cleanSender = senderName.trim()
            .lowercase(Locale.ROOT)
            .replace(Regex("\\s+"), " ")
        return "${platform.id}:$cleanSender"
    }

    fun isSensitiveOrFinancial(text: String): Boolean {
        if (text.isBlank()) return false
        if (MoneyBlock.isBlockedAction(text)) return true
        val lower = text.lowercase(Locale.ROOT)
        if (OTP_CONTEXT_REGEX.containsMatchIn(lower) && DIGITS_REGEX.containsMatchIn(lower)) {
            return true
        }
        return lower.contains("do not share this otp") ||
            lower.contains("valid for") && lower.contains("otp") ||
            lower.contains("bank") && lower.contains("password")
    }

    fun isSystemOrSummaryText(senderName: String, text: String): Boolean {
        val cleanSender = senderName.trim().lowercase(Locale.ROOT)
        val cleanText = text.trim().lowercase(Locale.ROOT)
        if (cleanSender.isBlank() || cleanText.isBlank()) return true
        if (cleanSender in SYSTEM_SENDER_TITLES) return true
        if (SYSTEM_NOISE_PATTERNS.any { cleanText.contains(it) }) return true
        if (Regex("^\\d+\\s+new\\s+messages?$").matches(cleanText)) return true
        if (Regex("^\\d+\\s+messages?\\s+from\\s+\\d+\\s+chats?$").matches(cleanText)) return true
        return false
    }

    fun isSelfEcho(
        senderName: String,
        text: String,
        recentSentReplies: Collection<String>
    ): Boolean {
        val cleanSender = senderName.trim().lowercase(Locale.ROOT)
        val cleanText = text.trim()
        val lowerText = cleanText.lowercase(Locale.ROOT)
        if (cleanSender == "you" || cleanSender == "me") return true
        if (lowerText.startsWith("you:") || lowerText.startsWith("me:")) return true

        val normalizedIncoming = normalizeComparable(cleanText)
        if (normalizedIncoming.isBlank()) return true
        return recentSentReplies.any { sent ->
            val normSent = normalizeComparable(sent)
            normSent.isNotBlank() && (
                normalizedIncoming == normSent ||
                    normalizedIncoming.endsWith(": $normSent")
                )
        }
    }

    fun isGroupConversation(
        senderName: String,
        conversationTitle: String?,
        isGroupExtra: Boolean
    ): Boolean {
        if (isGroupExtra) return true
        val cleanConv = conversationTitle?.trim().orEmpty()
        val cleanSender = senderName.trim()
        if (cleanConv.isNotBlank() && !cleanConv.equals(cleanSender, ignoreCase = true)) {
            return true
        }
        // WhatsApp/Messenger sometimes format group titles as "Group Name: Sender" or "Group (5)"
        if (cleanSender.contains(":") && !cleanSender.startsWith("http", ignoreCase = true)) {
            return true
        }
        return false
    }

    private fun normalizeComparable(value: String): String {
        return value.trim()
            .lowercase(Locale.ROOT)
            .replace(Regex("\\s+"), " ")
    }
}
