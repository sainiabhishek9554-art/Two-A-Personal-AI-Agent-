package com.Two.assistant.action

import android.content.Context
import android.provider.ContactsContract
import com.google.i18n.phonenumbers.PhoneNumberUtil
import java.text.Normalizer
import kotlin.math.min

data class ResolvedContact(
    val contactId: String,
    val displayName: String,
    val phoneNumber: String,
    val rawNumber: String,
    val score: Double,
    val accountType: String? = null
)

object ContactResolverV2 {
    private val phoneUtil = PhoneNumberUtil.getInstance()
    private val aliases = mutableMapOf<String, String>() // spoken alias -> normalized number

    fun registerAlias(alias: String, number: String) {
        aliases[alias.trim().lowercase()] = number
    }

    fun getAlias(alias: String): String? {
        return aliases[alias.trim().lowercase()]
    }

    fun normalizeNumber(raw: String, defaultRegion: String = "IN"): String {
        return try {
            val parsed = phoneUtil.parse(raw, defaultRegion)
            phoneUtil.format(parsed, PhoneNumberUtil.PhoneNumberFormat.E164)
        } catch (_: Exception) {
            raw.replace("[^0-9+]".toRegex(), "")
        }
    }

    fun normalizeText(raw: String): String {
        val nfkc = Normalizer.normalize(raw, Normalizer.Form.NFKC)
        return nfkc.lowercase()
            .replace("[\\p{Punct}\\p{So}\\p{Cn}]".toRegex(), " ")
            .trim()
            .replace("\\s+".toRegex(), " ")
    }

    fun resolve(context: Context, query: String): ResolutionResult {
        val cleanQuery = normalizeText(query)
        if (cleanQuery.isBlank()) {
            return ResolutionResult.NoneFound("Contact name was empty.")
        }

        // Check alias first
        val aliasNum = getAlias(cleanQuery)
        if (aliasNum != null) {
            return ResolutionResult.SingleMatch(
                ResolvedContact("alias", query, aliasNum, aliasNum, 100.0)
            )
        }

        val allContacts = loadPhoneContacts(context)
        if (allContacts.isEmpty()) {
            return ResolutionResult.NoneFound("No contacts found on device.")
        }

        val scored = mutableListOf<ResolvedContact>()
        for (c in allContacts) {
            val cleanName = normalizeText(c.displayName)
            val score = computeMatchScore(cleanQuery, cleanName)
            if (score > 40.0) {
                scored.add(c.copy(score = score))
            }
        }

        // Merge duplicate contacts sharing same normalized number
        val merged = mutableMapOf<String, ResolvedContact>()
        for (c in scored) {
            val existing = merged[c.phoneNumber]
            if (existing == null || c.score > existing.score) {
                merged[c.phoneNumber] = c
            }
        }

        val candidates = merged.values.sortedByDescending { it.score }
        if (candidates.isEmpty()) {
            return ResolutionResult.Ambiguous(
                listOf(
                    "WhatsApp me search karun",
                    "Naam spell karo ya number batao"
                )
            )
        }

        // High margin rule: exactly one candidate clearly highest (score >= 85 and margin >= 20 over #2)
        if (candidates.size == 1 && candidates[0].score >= 80.0) {
            return ResolutionResult.SingleMatch(candidates[0])
        }

        if (candidates.size > 1 && candidates[0].score >= 85.0 && (candidates[0].score - candidates[1].score) >= 25.0) {
            return ResolutionResult.SingleMatch(candidates[0])
        }

        // Multiple strong matches: return options for clarification
        val options = candidates.take(3).map {
            val tail = if (it.phoneNumber.length >= 4) it.phoneNumber.takeLast(4) else it.phoneNumber
            "${it.displayName} (...$tail)"
        } + listOf("WhatsApp me search karun", "Naam spell karo ya number batao")

        return ResolutionResult.Ambiguous(options)
    }

    fun resolveForCall(context: Context, query: String): ResolutionResult {
        val cleanQuery = normalizeText(query)
        if (cleanQuery.isBlank()) {
            return ResolutionResult.NoneFound("Contact name or phone number was empty.")
        }

        val aliasNum = getAlias(cleanQuery)
        if (aliasNum != null) {
            return ResolutionResult.SingleMatch(
                ResolvedContact("alias", query.trim(), aliasNum, aliasNum, 100.0)
            )
        }

        val allContacts = loadPhoneContacts(context)
        val matched = matchContacts(query, allContacts)
        if (matched !is ResolutionResult.NoneFound) {
            return matched
        }

        // Never dial numbers not in contacts unless the user explicitly dictated digits (>= 7 digits).
        val dictated = extractDictatedDigits(query)
        if (dictated != null) {
            return ResolutionResult.SingleMatch(
                ResolvedContact("dictated", dictated, dictated, query.trim(), 100.0)
            )
        }

        return ResolutionResult.NoneFound(
            "No saved contact found matching '$query'. I can only call saved contacts or digits you explicitly dictate."
        )
    }

    /**
     * Pure-Kotlin contact matcher with exact-match priority, fuzzy scoring, and disambiguation.
     */
    fun matchContacts(query: String, contacts: List<ResolvedContact>): ResolutionResult {
        val cleanQuery = normalizeText(query)
        if (cleanQuery.isBlank() || contacts.isEmpty()) {
            return ResolutionResult.NoneFound("No matching contacts found.")
        }

        // 1. Exact normalized display-name matches FIRST
        val exactMatches = contacts.filter { normalizeText(it.displayName) == cleanQuery }
            .distinctBy { it.phoneNumber.ifBlank { normalizeNumber(it.rawNumber) } }
        if (exactMatches.size == 1) {
            val single = exactMatches[0]
            val normalizedNum = single.phoneNumber.ifBlank { normalizeNumber(single.rawNumber) }
            return ResolutionResult.SingleMatch(single.copy(phoneNumber = normalizedNum, score = 100.0))
        }
        if (exactMatches.size > 1) {
            val options = exactMatches.take(4).map {
                val num = it.phoneNumber.ifBlank { it.rawNumber }
                val tail = if (num.length >= 4) num.takeLast(4) else num
                "${it.displayName} (...$tail)"
            }
            return ResolutionResult.Ambiguous(options)
        }

        // 2. Prefix / contains / Levenshtein fuzzy matches
        val scored = mutableListOf<ResolvedContact>()
        for (c in contacts) {
            val cleanName = normalizeText(c.displayName)
            val score = computeMatchScore(cleanQuery, cleanName)
            if (score >= 55.0) {
                val normalizedNum = c.phoneNumber.ifBlank { normalizeNumber(c.rawNumber) }
                scored.add(c.copy(phoneNumber = normalizedNum, score = score))
            }
        }

        val merged = mutableMapOf<String, ResolvedContact>()
        for (c in scored) {
            val key = c.phoneNumber.ifBlank { c.rawNumber }
            val existing = merged[key]
            if (existing == null || c.score > existing.score) {
                merged[key] = c
            }
        }

        val candidates = merged.values.sortedByDescending { it.score }
        if (candidates.isEmpty()) {
            return ResolutionResult.NoneFound("No contact found matching '$query'.")
        }

        if (candidates.size == 1 && candidates[0].score >= 70.0) {
            return ResolutionResult.SingleMatch(candidates[0])
        }

        if (candidates.size > 1 && candidates[0].score >= 88.0 && (candidates[0].score - candidates[1].score) >= 20.0) {
            return ResolutionResult.SingleMatch(candidates[0])
        }

        val distinctNames = candidates.take(4).map { it.displayName }.distinct()
        val options = if (distinctNames.size >= 2 && distinctNames.size == candidates.take(4).size) {
            candidates.take(4).map { it.displayName }
        } else {
            candidates.take(4).map {
                val tail = if (it.phoneNumber.length >= 4) it.phoneNumber.takeLast(4) else it.phoneNumber
                "${it.displayName} (...$tail)"
            }
        }
        return ResolutionResult.Ambiguous(options)
    }

    /**
     * Extracts a phone number ONLY when the input primarily consists of dictated phone digits (>= 7 digits).
     */
    fun extractDictatedDigits(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val allowedChars = trimmed.all { it.isDigit() || it == '+' || it == '-' || it == ' ' || it == '(' || it == ')' }
        if (!allowedChars) return null
        val digitsOnly = trimmed.filter { it.isDigit() }
        if (digitsOnly.length < 7) return null
        return normalizeNumber(trimmed)
    }

    private fun computeMatchScore(query: String, target: String): Double {
        if (query == target) return 100.0
        if (target.startsWith(query)) return 90.0
        if (target.split(" ").any { it == query }) return 84.0
        if (target.contains(query)) return 76.0

        val dist = levenshteinDistance(query, target)
        val maxLen = maxOf(query.length, target.length)
        if (maxLen == 0) return 0.0
        val sim = (1.0 - (dist.toDouble() / maxLen)) * 100.0
        return sim
    }

    private fun levenshteinDistance(s1: String, s2: String): Int {
        val dp = Array(s1.length + 1) { IntArray(s2.length + 1) }
        for (i in 0..s1.length) dp[i][0] = i
        for (j in 0..s2.length) dp[0][j] = j
        for (i in 1..s1.length) {
            for (j in 1..s2.length) {
                val cost = if (s1[i - 1] == s2[j - 1]) 0 else 1
                dp[i][j] = min(dp[i - 1][j] + 1, min(dp[i][j - 1] + 1, dp[i - 1][j - 1] + cost))
            }
        }
        return dp[s1.length][s2.length]
    }

    private fun loadPhoneContacts(context: Context): List<ResolvedContact> {
        val list = mutableListOf<ResolvedContact>()
        val uri = ContactsContract.CommonDataKinds.Phone.CONTENT_URI
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER,
            ContactsContract.CommonDataKinds.Phone.ACCOUNT_TYPE_AND_DATA_SET
        )

        try {
            context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.CONTACT_ID)
                val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                val accIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.ACCOUNT_TYPE_AND_DATA_SET)

                while (cursor.moveToNext()) {
                    val id = cursor.getString(idIdx) ?: ""
                    val name = cursor.getString(nameIdx) ?: "Unknown"
                    val rawNum = cursor.getString(numIdx) ?: ""
                    val acc = if (accIdx != -1) cursor.getString(accIdx) else null
                    val norm = normalizeNumber(rawNum)

                    if (norm.isNotBlank()) {
                        list.add(ResolvedContact(id, name, norm, rawNum, 0.0, acc))
                    }
                }
            }
        } catch (_: SecurityException) {
            // Permission not granted
        } catch (_: Exception) {}

        return list
    }

    sealed class ResolutionResult {
        data class SingleMatch(val contact: ResolvedContact) : ResolutionResult()
        data class Ambiguous(val options: List<String>) : ResolutionResult()
        data class NoneFound(val reason: String) : ResolutionResult()
    }
}
