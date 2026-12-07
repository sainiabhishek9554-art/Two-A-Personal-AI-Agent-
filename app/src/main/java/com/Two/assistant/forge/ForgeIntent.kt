package com.Two.assistant.forge

data class ForgeIntentResult(
    val isForgeIntent: Boolean,
    val extractedPrompt: String? = null,
    val rejectionReason: String? = null
)

object ForgeIntent {
    private val SUBJECTS = setOf(
        "website", "web site", "site", "webpage", "web page",
        "landing page", "portfolio", "vebsite", "वेबसाइट", "साइट"
    )

    private val VERBS = setOf(
        "build", "create", "make", "design", "generate", "develop",
        "bana", "banao", "bana do", "bana de", "banado", "banaiye",
        "tayyar kar do", "chahiye", "बना", "बनाओ", "बना दो", "बनाइए"
    )

    private val QUESTION_MARKERS = listOf(
        "kaise banate hain", "kaise banti hai", "what is", "kya hai",
        "how do i", "how to make", "kaise banaye"
    )

    fun extract(text: String): ForgeIntentResult {
        val lower = text.lowercase().trim()

        // Check if query is merely an informational question
        for (qm in QUESTION_MARKERS) {
            if (lower.contains(qm)) {
                return ForgeIntentResult(isForgeIntent = false)
            }
        }

        var hasSubject = false
        for (subj in SUBJECTS) {
            if (lower.contains(subj)) {
                hasSubject = true
                break
            }
        }

        if (!hasSubject) {
            return ForgeIntentResult(isForgeIntent = false)
        }

        var hasVerb = false
        for (v in VERBS) {
            if (lower.contains(v)) {
                hasVerb = true
                break
            }
        }

        if (!hasVerb) {
            return ForgeIntentResult(isForgeIntent = false)
        }

        // Safety checks: phishing, banking impersonation, adult
        if (lower.contains("sbi login") || lower.contains("hdfc netbanking") ||
            lower.contains("phishing") || lower.contains("fake bank") ||
            lower.contains("porn") || lower.contains("gambling")) {
            return ForgeIntentResult(
                isForgeIntent = true,
                rejectionReason = "Banking impersonation, phishing, and restricted websites cannot be created."
            )
        }

        // Extract prompt by cleaning trigger words
        var cleaned = lower
        for (subj in SUBJECTS) {
            cleaned = cleaned.replace(subj, "")
        }
        for (v in VERBS) {
            cleaned = cleaned.replace(v, "")
        }
        cleaned = cleaned.replace("ek ", "")
            .replace("a ", "")
            .replace("ki ", "")
            .replace("ka ", "")
            .replace("for ", "")
            .trim()

        val prompt = if (cleaned.isNotBlank()) cleaned else text.trim()
        return ForgeIntentResult(
            isForgeIntent = true,
            extractedPrompt = prompt
        )
    }
}
