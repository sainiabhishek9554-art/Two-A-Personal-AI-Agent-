package com.Two.assistant.autoreply

import java.util.Locale

object AutoReplyRuleMatcher {
    fun findBestRule(
        rules: List<AutoReplyRuleEntity>,
        platform: SocialPlatform,
        senderName: String
    ): AutoReplyRuleEntity? {
        if (platform == SocialPlatform.ALL) return null
        val normSender = senderName.trim().lowercase(Locale.ROOT)
        if (normSender.isBlank()) return null

        var bestRule: AutoReplyRuleEntity? = null
        var bestScore = -1

        for (rule in rules) {
            if (!rule.enabled) continue
            val rulePlatform = SocialPlatform.parse(rule.platform)
            if (rulePlatform != platform && rulePlatform != SocialPlatform.ALL) continue

            val filter = rule.contactFilter.trim().lowercase(Locale.ROOT)
            val isWildcard = filter.isBlank() || filter == "*" || filter == "all"

            val contactScore = when {
                !isWildcard && normSender == filter -> 200
                !isWildcard && (normSender.contains(filter) || filter.contains(normSender)) -> 120
                isWildcard -> 40
                else -> -1
            }
            if (contactScore < 0) continue

            val platformScore = if (rulePlatform == platform) 200 else 60
            val totalScore = platformScore + contactScore

            if (totalScore > bestScore || (totalScore == bestScore && rule.updatedAt > (bestRule?.updatedAt ?: 0L))) {
                bestScore = totalScore
                bestRule = rule
            }
        }
        return bestRule
    }
}
