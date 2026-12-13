package com.Two.assistant.call

import org.json.JSONArray
import java.util.concurrent.ConcurrentHashMap

enum class SpamDecision {
    ALLOW,
    REJECT
}

enum class CallerVerificationStatus {
    UNKNOWN,
    PASSED,
    FAILED
}

data class SpamPrefixRule(
    val prefix: String,
    val score: Int,
    val label: String
)

data class SpamEvaluationInput(
    val rawNumber: String,
    val isHiddenOrPrivate: Boolean = false,
    val nowMs: Long = System.currentTimeMillis(),
    val recentUnknownCallsInWindow: Int = 0,
    val verificationStatus: CallerVerificationStatus = CallerVerificationStatus.UNKNOWN
)

data class SpamClassifierConfig(
    val specialNumbers: List<String> = emptyList(),
    val allowList: List<String> = emptyList(),
    val blockList: List<String> = emptyList(),
    val bridgeSpamNumbers: Set<String> = emptySet(),
    val blockHiddenNumbers: Boolean = false,
    val repeatWindowMinutes: Int = 10,
    val repeatThreshold: Int = 3,
    val prefixRules: List<SpamPrefixRule> = emptyList(),
    val rejectScoreThreshold: Int = 65
) {
    companion object {
        fun fromSettings(
            settings: CallAssistantSettings,
            bridgeSpamNumbers: Set<String> = emptySet()
        ): SpamClassifierConfig {
            return SpamClassifierConfig(
                specialNumbers = settings.specialNumbers,
                allowList = settings.allowList,
                blockList = settings.blockList,
                bridgeSpamNumbers = bridgeSpamNumbers,
                blockHiddenNumbers = settings.blockHiddenNumbers,
                repeatWindowMinutes = settings.repeatWindowMinutes,
                repeatThreshold = settings.repeatThreshold,
                prefixRules = SpamClassifier.parsePrefixRules(settings.spamRulesJson)
            )
        }
    }
}

data class SpamVerdict(
    val decision: SpamDecision,
    val score: Int,
    val reason: String,
    val matchedRules: List<String> = emptyList()
)

/**
 * Pure-Kotlin, zero-network spam & call screening evaluator designed to run in < 5ms.
 */
object SpamClassifier {

    fun parsePrefixRules(json: String?): List<SpamPrefixRule> {
        if (json.isNullOrBlank()) return emptyList()
        val parsed = try {
            val arr = JSONArray(json)
            (0 until arr.length()).mapNotNull { idx ->
                val obj = arr.optJSONObject(idx) ?: return@mapNotNull null
                val prefix = obj.optString("prefix", "").trim()
                if (prefix.isEmpty()) return@mapNotNull null
                val score = obj.optInt("score", 50).coerceIn(0, 100)
                val label = obj.optString("label", "Prefix rule $prefix").ifBlank { "Prefix rule $prefix" }
                SpamPrefixRule(prefix = prefix, score = score, label = label)
            }
        } catch (_: Exception) {
            emptyList()
        }
        if (parsed.isNotEmpty() || !json.contains("{")) return parsed

        // Fallback for pure JVM unit tests where android.jar's org.json.JSONArray is stubbed
        val objRegex = Regex("""\{[^}]*\}""")
        val prefixRegex = Regex(""""prefix"\s*:\s*"([^"]+)"""")
        val scoreRegex = Regex(""""score"\s*:\s*(\d+)""")
        val labelRegex = Regex(""""label"\s*:\s*"([^"]+)"""")
        return objRegex.findAll(json).mapNotNull { match ->
            val block = match.value
            val prefix = prefixRegex.find(block)?.groupValues?.get(1)?.trim().orEmpty()
            if (prefix.isEmpty()) return@mapNotNull null
            val score = scoreRegex.find(block)?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(0, 100) ?: 50
            val label = labelRegex.find(block)?.groupValues?.get(1)?.takeIf { it.isNotBlank() }
                ?: "Prefix rule $prefix"
            SpamPrefixRule(prefix = prefix, score = score, label = label)
        }.toList()
    }

    fun normalizeDigits(raw: String): String {
        val cleaned = raw.filter { it.isDigit() || it == '+' }
        return cleaned.trim()
    }

    fun numberMatchKey(raw: String): String {
        val digitsOnly = raw.filter { it.isDigit() }
        return if (digitsOnly.length > 10) digitsOnly.takeLast(10) else digitsOnly
    }

    fun evaluate(
        input: SpamEvaluationInput,
        config: SpamClassifierConfig
    ): SpamVerdict {
        val normalized = normalizeDigits(input.rawNumber)
        val matchKey = numberMatchKey(normalized)
        val isHidden = input.isHiddenOrPrivate || normalized.isBlank()

        // 0. Special Numbers (VIP) ALWAYS win — Two never blocks or auto-picks them
        if (!isHidden && matchKey.isNotEmpty()) {
            val isSpecial = config.specialNumbers.any { numberMatchKey(it) == matchKey }
            if (isSpecial) {
                return SpamVerdict(
                    decision = SpamDecision.ALLOW,
                    score = 0,
                    reason = "Number is in Special Numbers (VIP — rings directly)",
                    matchedRules = listOf("special_number")
                )
            }
        }

        // 1. User Allow List ALWAYS wins (unless hidden number)
        if (!isHidden && matchKey.isNotEmpty()) {
            val onAllowList = config.allowList.any { numberMatchKey(it) == matchKey }
            if (onAllowList) {
                return SpamVerdict(
                    decision = SpamDecision.ALLOW,
                    score = 0,
                    reason = "Number is in user allow list",
                    matchedRules = listOf("allow_list")
                )
            }
        }

        // 2. User Block List immediately rejects
        if (!isHidden && matchKey.isNotEmpty()) {
            val onBlockList = config.blockList.any { numberMatchKey(it) == matchKey }
            if (onBlockList) {
                return SpamVerdict(
                    decision = SpamDecision.REJECT,
                    score = 100,
                    reason = "Number is in user block list",
                    matchedRules = listOf("block_list")
                )
            }
        }

        // 3. Bridge mark_spam feedback list rejects
        if (!isHidden && matchKey.isNotEmpty()) {
            val onBridgeSpam = config.bridgeSpamNumbers.any { numberMatchKey(it) == matchKey }
            if (onBridgeSpam) {
                return SpamVerdict(
                    decision = SpamDecision.REJECT,
                    score = 95,
                    reason = "Flagged as spam from previous bridge call",
                    matchedRules = listOf("bridge_mark_spam")
                )
            }
        }

        // 4. Hidden / private number rule
        if (isHidden) {
            return if (config.blockHiddenNumbers) {
                SpamVerdict(
                    decision = SpamDecision.REJECT,
                    score = 85,
                    reason = "Hidden / private number blocked by rule",
                    matchedRules = listOf("hidden_number")
                )
            } else {
                SpamVerdict(
                    decision = SpamDecision.ALLOW,
                    score = 20,
                    reason = "Hidden number allowed (hidden blocking off)",
                    matchedRules = listOf("hidden_allowed")
                )
            }
        }

        var score = 0
        val matched = mutableListOf<String>()
        val reasons = mutableListOf<String>()

        // 5. Repeated unknown caller burst within N minutes
        if (input.recentUnknownCallsInWindow >= config.repeatThreshold) {
            score += 70
            matched.add("repeat_unknown_burst")
            reasons.add("Repeated unknown caller (${input.recentUnknownCallsInWindow} calls in ${config.repeatWindowMinutes} min)")
        }

        // 6. Remotely updatable prefix rules
        val digitsOnly = normalized.filter { it.isDigit() }
        for (rule in config.prefixRules) {
            val ruleNormalized = rule.prefix.filter { it.isDigit() || it == '+' }
            val ruleDigits = rule.prefix.filter { it.isDigit() }
            val hit = (ruleNormalized.isNotEmpty() && normalized.startsWith(ruleNormalized)) ||
                (ruleDigits.isNotEmpty() && digitsOnly.startsWith(ruleDigits))
            if (hit) {
                score += rule.score
                matched.add("prefix:${rule.prefix}")
                reasons.add(rule.label)
            }
        }

        // 7. Carrier STIR/SHAKEN verification signal
        when (input.verificationStatus) {
            CallerVerificationStatus.FAILED -> {
                score += 35
                matched.add("stir_shaken_failed")
                reasons.add("Carrier caller ID verification failed")
            }
            CallerVerificationStatus.PASSED -> {
                score = (score - 15).coerceAtLeast(0)
                matched.add("stir_shaken_passed")
            }
            CallerVerificationStatus.UNKNOWN -> Unit
        }

        val cappedScore = score.coerceIn(0, 100)
        return if (cappedScore >= config.rejectScoreThreshold) {
            SpamVerdict(
                decision = SpamDecision.REJECT,
                score = cappedScore,
                reason = reasons.joinToString("; ").ifBlank { "High spam risk score ($cappedScore)" },
                matchedRules = matched
            )
        } else {
            SpamVerdict(
                decision = SpamDecision.ALLOW,
                score = cappedScore,
                reason = if (reasons.isNotEmpty()) {
                    "Below spam threshold ($cappedScore): ${reasons.joinToString("; ")}"
                } else {
                    "No spam risk detected"
                },
                matchedRules = matched
            )
        }
    }
}

/**
 * In-memory sliding-window tracker for rapid repeated unknown calls.
 * Zero I/O, safe for immediate use inside CallScreeningService.onScreenCall().
 */
object RecentUnknownCallerTracker {
    private val timestampsByNumber = ConcurrentHashMap<String, MutableList<Long>>()

    fun recordAndCountWithinWindow(
        rawNumber: String,
        windowMinutes: Int,
        nowMs: Long = System.currentTimeMillis()
    ): Int {
        val key = SpamClassifier.numberMatchKey(rawNumber)
        if (key.isEmpty()) return 0
        val cutoff = nowMs - windowMinutes.coerceAtLeast(1) * 60_000L
        val bucket = timestampsByNumber.getOrPut(key) { mutableListOf() }
        synchronized(bucket) {
            bucket.removeAll { it < cutoff }
            bucket.add(nowMs)
            return bucket.size
        }
    }

    fun clearForTests() {
        timestampsByNumber.clear()
    }
}
