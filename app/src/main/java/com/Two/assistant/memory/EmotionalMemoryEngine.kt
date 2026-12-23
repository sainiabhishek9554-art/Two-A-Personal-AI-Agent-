package com.Two.assistant.memory

import android.content.Context
import com.Two.assistant.data.KeyVault
import com.Two.assistant.engine.ModelManager
import com.Two.assistant.engine.ModelNormalizer
import com.Two.assistant.sentiment.ChatSentimentAnalyzer
import com.Two.assistant.sentiment.EmotionalTone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/**
 * Emotional & Relational Memory Engine.
 * Automatically captures significant life events, moods, important people, milestones,
 * and gentle future follow-up moments from chat and voice turns — strictly local in Room.
 */
object EmotionalMemoryEngine {

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(18, TimeUnit.SECONDS)
        .build()

    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

    private val eventMarkers = listOf(
        "exam", "test", "interview", "meeting", "presentation", "deadline", "salary",
        "job", "office", "college", "school", "birthday", "bday", "anniversary",
        "trip", "travel", "flight", "train", "hospital", "doctor", "fever", "sick",
        "tabiyat", "beemar", "bimari", "bimaar", "wedding", "shaadi", "party", "date",
        "result", "promotion", "breakup", "fight", "jhagda", "ladai", "project", "launch",
        "neend", "sleep", "headache", "sir dard", "tension", "stress", "gym", "workout"
    )

    private val peopleRelationMarkers = mapOf(
        "mom" to "Mom", "mummy" to "Mom", "maa" to "Mom", "mother" to "Mom",
        "dad" to "Dad", "papa" to "Dad", "father" to "Dad",
        "bhai" to "Brother", "brother" to "Brother", "bhaiya" to "Brother",
        "behen" to "Sister", "sister" to "Sister", "didi" to "Sister",
        "boss" to "Boss", "sir" to "Sir", "friend" to "Friend", "dost" to "Friend",
        "gf" to "Girlfriend", "girlfriend" to "Girlfriend", "bf" to "Boyfriend",
        "boyfriend" to "Boyfriend", "wife" to "Wife", "husband" to "Husband",
        "family" to "Family", "gharwale" to "Family", "roommate" to "Roommate"
    )

    private val futureMarkers = listOf(
        "kal", "tomorrow", "parso", "next week", "aaj shaam", "tonight", "aaj raat",
        "subah", "later", "soon", "is hafte", "monday", "tuesday", "wednesday",
        "thursday", "friday", "saturday", "sunday", "exam hai", "meeting hai", "interview hai"
    )

    private val milestoneMarkers = listOf(
        "first time", "pehli baar", "selected", "placed", "won", "jeet", "promoted",
        "achieved", "completed", "finished", "launched", "pass ho", "passed", "best day",
        "proud", "happy birthday", "congrats"
    )

    private val commandPrefixNoise = listOf(
        "open ", "kholo", "turn on", "turn off", "volume ", "brightness", "timer",
        "alarm", "search ", "google ", "youtube ", "weather", "mausam", "news", "time kya"
    )

    data class ExtractedMemory(
        val category: String,
        val summary: String,
        val mood: EmotionalTone,
        val intensity: Float,
        val peopleTag: String,
        val followUpPrompt: String,
        val followUpDueAt: Long?,
        val importance: Int
    )

    /**
     * Pure deterministic extraction (fast, zero-cost, offline-safe, unit-testable).
     * Returns null when the turn is trivial/command-only so memory stays high-signal.
     */
    fun extractHeuristic(
        userText: String,
        nowMs: Long = System.currentTimeMillis()
    ): ExtractedMemory? {
        val clean = userText.trim()
        if (clean.length < 10) return null
        if (MemoryManager.containsProhibitedData(clean)) return null

        val lower = clean.lowercase(Locale.ROOT)
        // Skip pure utility/phone commands unless they also carry strong emotional weight
        val scores = ChatSentimentAnalyzer.analyzeMessage(clean, "user")
        val topEmotional = scores.entries
            .filter { it.key != EmotionalTone.CALM && it.key != EmotionalTone.CURIOUS }
            .maxByOrNull { it.value }
        val hasStrongEmotion = (topEmotional?.value ?: 0f) >= 1.6f
        val hasEvent = eventMarkers.any { lower.contains(it) }
        val hasMilestone = milestoneMarkers.any { lower.contains(it) }
        val hasFuture = futureMarkers.any { lower.contains(it) }

        val isCommandOnly = commandPrefixNoise.any { lower.startsWith(it) || lower.contains(" $it") } &&
            !hasStrongEmotion && !hasEvent && !hasMilestone
        if (isCommandOnly) return null

        // Extract people tags (relations + capitalized proper names after common Hinglish/English prepositions)
        val foundPeople = linkedSetOf<String>()
        for ((token, label) in peopleRelationMarkers) {
            if (Regex("\\b${Regex.escape(token)}\\b").containsMatchIn(lower)) {
                foundPeople.add(label)
            }
        }
        val nameRegex = Regex(
            """\b(?:with|from|to|ne|se|ke saath|ko|about)\s+([A-Z][a-z]{2,14})\b"""
        )
        nameRegex.findAll(clean).forEach { m ->
            val candidate = m.groupValues[1]
            if (candidate.lowercase(Locale.ROOT) !in setOf("the", "this", "that", "today", "tomorrow", "google", "youtube", "whatsapp", "instagram", "facebook", "two", "riya")) {
                foundPeople.add(candidate)
            }
        }

        if (!hasStrongEmotion && !hasEvent && !hasMilestone && foundPeople.isEmpty()) {
            return null
        }

        val mood = topEmotional?.key ?: EmotionalTone.CALM
        val intensity = ((topEmotional?.value ?: 0.9f) / 4.2f).coerceIn(0.35f, 1.0f)

        val category = when {
            hasMilestone -> "milestone"
            hasFuture && (hasEvent || hasStrongEmotion) -> "followup"
            hasEvent -> "event"
            foundPeople.isNotEmpty() && !hasStrongEmotion -> "person"
            else -> "mood"
        }

        val importance = when {
            hasMilestone -> 5
            category == "followup" -> 4
            hasStrongEmotion && intensity >= 0.7f -> 4
            hasEvent || foundPeople.isNotEmpty() -> 3
            else -> 2
        }

        val followUpPrompt: String
        val followUpDueAt: Long?
        when {
            category == "followup" -> {
                followUpPrompt = buildFollowUpHint(clean, mood, foundPeople.firstOrNull())
                followUpDueAt = nowMs + TimeUnit.HOURS.toMillis(if (lower.contains("kal") || lower.contains("tomorrow")) 16L else 6L)
            }
            mood == EmotionalTone.SAD && intensity >= 0.55f -> {
                followUpPrompt = "Gently ask how they're feeling now after: ${clean.take(70)}"
                followUpDueAt = nowMs + TimeUnit.HOURS.toMillis(10L)
            }
            mood == EmotionalTone.ANGRY && intensity >= 0.6f -> {
                followUpPrompt = "Check warmly if things calmed down regarding: ${clean.take(65)}"
                followUpDueAt = nowMs + TimeUnit.HOURS.toMillis(8L)
            }
            lower.contains("beemar") || lower.contains("fever") || lower.contains("sick") || lower.contains("tabiyat") || lower.contains("headache") || lower.contains("sir dard") -> {
                followUpPrompt = "Warmly ask how their health is doing now"
                followUpDueAt = nowMs + TimeUnit.HOURS.toMillis(8L)
            }
            else -> {
                followUpPrompt = ""
                followUpDueAt = null
            }
        }

        val condensed = clean.replace(Regex("\\s+"), " ").take(130)
        return ExtractedMemory(
            category = category,
            summary = condensed,
            mood = mood,
            intensity = intensity,
            peopleTag = foundPeople.take(4).joinToString(", "),
            followUpPrompt = followUpPrompt,
            followUpDueAt = followUpDueAt,
            importance = importance
        )
    }

    private fun buildFollowUpHint(clean: String, mood: EmotionalTone, person: String?): String {
        val lower = clean.lowercase(Locale.ROOT)
        return when {
            lower.contains("exam") || lower.contains("test") -> "Ask how the exam/test went and encourage them"
            lower.contains("interview") -> "Ask warmly how the interview went"
            lower.contains("meeting") || lower.contains("presentation") -> "Check in on how the meeting/presentation went"
            lower.contains("doctor") || lower.contains("hospital") -> "Ask caring follow-up about the doctor visit"
            lower.contains("trip") || lower.contains("travel") -> "Ask how the trip is going or went"
            person != null -> "Check in gently about what happened with $person"
            mood == EmotionalTone.SAD -> "Check in gently if they're feeling lighter today"
            else -> "Follow up casually on: ${clean.take(65)}"
        }
    }

    /**
     * Observes a user turn in background:
     * 1) Saves fast heuristic memory immediately if meaningful
     * 2) Optionally enriches nuanced memories via Groq/Gemini JSON mode when keys are configured
     */
    suspend fun observeTurn(
        context: Context,
        userText: String,
        channel: String = "chat",
        assistantReply: String = ""
    ) = withContext(Dispatchers.IO) {
        if (userText.isBlank() || MemoryManager.containsProhibitedData(userText)) return@withContext
        val dao = TwoDatabase.getInstance(context).emotionalMemoryDao()
        val now = System.currentTimeMillis()

        // Try nuanced LLM extraction first for rich/longer messages when API key is available
        val llmExtracted = if (userText.trim().length >= 22) {
            extractWithLlm(userText, assistantReply, now)
        } else null

        val extracted = llmExtracted ?: extractHeuristic(userText, now) ?: return@withContext

        // Lightweight deduplication against last 24h entries
        val recent = dao.getRecentSince(now - TimeUnit.HOURS.toMillis(24))
        val normNew = extracted.summary.lowercase(Locale.ROOT)
        val duplicate = recent.any { old ->
            val normOld = old.summary.lowercase(Locale.ROOT)
            normOld == normNew ||
                (old.mood == extracted.mood.name && old.category == extracted.category && tokenOverlap(normOld, normNew) >= 0.72f)
        }
        if (duplicate) return@withContext

        dao.insert(
            EmotionalMemoryEntity(
                category = extracted.category,
                summary = extracted.summary,
                mood = extracted.mood.name,
                intensity = extracted.intensity,
                peopleTag = extracted.peopleTag,
                followUpPrompt = extracted.followUpPrompt,
                followUpDueAt = extracted.followUpDueAt,
                followUpDone = false,
                importance = extracted.importance,
                sourceChannel = channel,
                createdAt = now,
                lastReferencedAt = now
            )
        )
    }

    private suspend fun extractWithLlm(
        userText: String,
        assistantReply: String,
        nowMs: Long
    ): ExtractedMemory? {
        val groqKey = KeyVault.get(KeyVault.SLOT_GROQ)
        val geminiKey = KeyVault.get(KeyVault.SLOT_GEMINI)
        if (groqKey.isNullOrBlank() && geminiKey.isNullOrBlank()) return null

        val instruction = """
            Analyze this single user message (and optional assistant reply) for a personal companion app's Emotional Memory Engine.
            Return ONLY strict JSON (no markdown):
            {
              "should_save": true/false,
              "category": "event|mood|person|milestone|followup|preference",
              "summary": "short 1-line third-person note (max 110 chars)",
              "mood": "CALM|AFFECTIONATE|HAPPY|JEALOUS|SAD|ANGRY|CURIOUS",
              "intensity": 0.0 to 1.0,
              "people": ["names or relations if any"],
              "followup_prompt": "natural future check-in hint or empty string",
              "followup_hours": integer hours until check-in (0 if none, 6-48 if relevant),
              "importance": 1 to 5
            }
            Set should_save=false for simple factual commands, greetings, jokes, or small talk with no emotional/life value.
            NEVER store passwords, OTPs, bank/card/UPI details, or sensitive secrets.
        """.trimIndent()

        val payloadText = buildString {
            append("User: ").append(userText.take(400))
            if (assistantReply.isNotBlank()) {
                append("\nAssistant: ").append(assistantReply.take(240))
            }
        }

        val rawJson = try {
            if (!groqKey.isNullOrBlank()) {
                callGroqJson(groqKey, instruction, payloadText)
            } else {
                callGeminiJson(geminiKey!!, instruction, payloadText)
            }
        } catch (_: Exception) {
            null
        } ?: return null

        return parseLlmMemoryJson(rawJson, nowMs)
    }

    internal fun parseLlmMemoryJson(raw: String, nowMs: Long): ExtractedMemory? {
        return try {
            val cleaned = raw.trim()
                .removePrefix("```json")
                .removePrefix("```")
                .removeSuffix("```")
                .trim()
            val start = cleaned.indexOf('{')
            val end = cleaned.lastIndexOf('}')
            if (start < 0 || end <= start) return null
            val obj = JSONObject(cleaned.substring(start, end + 1))
            if (!obj.optBoolean("should_save", false)) return null

            val summary = obj.optString("summary", "").trim()
            if (summary.isBlank() || MemoryManager.containsProhibitedData(summary)) return null

            val category = obj.optString("category", "mood").lowercase(Locale.ROOT)
                .takeIf { it in setOf("event", "mood", "person", "milestone", "followup", "preference") } ?: "mood"
            val moodStr = obj.optString("mood", "CALM").uppercase(Locale.ROOT)
            val mood = EmotionalTone.entries.firstOrNull { it.name == moodStr } ?: EmotionalTone.CALM
            val intensity = obj.optDouble("intensity", 0.5).toFloat().coerceIn(0.15f, 1.0f)
            val peopleArr = obj.optJSONArray("people")
            val people = buildList {
                if (peopleArr != null) {
                    for (i in 0 until minOf(4, peopleArr.length())) {
                        val name = peopleArr.optString(i, "").trim()
                        if (name.isNotBlank()) add(name)
                    }
                }
            }.joinToString(", ")

            val followUpPrompt = obj.optString("followup_prompt", "").trim().take(120)
            val followUpHours = obj.optInt("followup_hours", 0).coerceIn(0, 168)
            val dueAt = if (followUpPrompt.isNotBlank() && followUpHours > 0) {
                nowMs + TimeUnit.HOURS.toMillis(followUpHours.toLong())
            } else null

            val importance = obj.optInt("importance", 3).coerceIn(1, 5)

            ExtractedMemory(
                category = category,
                summary = summary.take(140),
                mood = mood,
                intensity = intensity,
                peopleTag = people,
                followUpPrompt = followUpPrompt,
                followUpDueAt = dueAt,
                importance = importance
            )
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun callGroqJson(key: String, system: String, user: String): String? {
        val model = ModelManager.resolveModel(ModelManager.Role.GROQ_CHAT)
        val body = JSONObject().apply {
            put("model", model)
            put("temperature", 0.1)
            put("max_tokens", 280)
            put("response_format", JSONObject().put("type", "json_object"))
            put("messages", JSONArray().apply {
                put(JSONObject().put("role", "system").put("content", system))
                put(JSONObject().put("role", "user").put("content", user))
            })
        }
        val req = Request.Builder()
            .url("https://api.groq.com/openai/v1/chat/completions")
            .header("Authorization", "Bearer $key")
            .post(body.toString().toRequestBody(JSON_MEDIA))
            .build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val root = JSONObject(resp.body?.string() ?: return null)
            return root.optJSONArray("choices")?.optJSONObject(0)
                ?.optJSONObject("message")?.optString("content")
        }
    }

    private suspend fun callGeminiJson(key: String, system: String, user: String): String? {
        val model = ModelNormalizer.forGeminiApi(ModelManager.resolveModel(ModelManager.Role.GEMINI_TEXT))
        val body = JSONObject().apply {
            put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
            put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", user)))))
            put("generationConfig", JSONObject().apply {
                put("temperature", 0.1)
                put("maxOutputTokens", 280)
                put("responseMimeType", "application/json")
            })
        }
        val req = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/$model:generateContent")
            .header("x-goog-api-key", key)
            .post(body.toString().toRequestBody(JSON_MEDIA))
            .build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val root = JSONObject(resp.body?.string() ?: return null)
            return root.optJSONArray("candidates")?.optJSONObject(0)
                ?.optJSONObject("content")?.optJSONArray("parts")?.optJSONObject(0)
                ?.optString("text")
        }
    }

    suspend fun markFollowUpDone(context: Context, id: String) = withContext(Dispatchers.IO) {
        TwoDatabase.getInstance(context).emotionalMemoryDao().markFollowUpDone(id)
    }

    suspend fun deleteMemory(context: Context, id: String) = withContext(Dispatchers.IO) {
        TwoDatabase.getInstance(context).emotionalMemoryDao().deleteById(id)
    }

    /**
     * Builds a compact, high-signal prompt block injected into Chat and Voice instructions.
     */
    suspend fun buildPromptBlock(context: Context): String = withContext(Dispatchers.IO) {
        try {
            val dao = TwoDatabase.getInstance(context).emotionalMemoryDao()
            val now = System.currentTimeMillis()
            val dueFollowUps = dao.getDueFollowUps(nowMs = now, limit = 2)
            val topMemories = dao.getTopMemories(limit = 8)
            val peopleMemories = dao.getPeopleMemories(limit = 4)

            if (dueFollowUps.isEmpty() && topMemories.isEmpty() && peopleMemories.isEmpty()) {
                return@withContext ""
            }

            val sb = StringBuilder()
            if (dueFollowUps.isNotEmpty()) {
                sb.appendLine("Gentle Follow-Up Opportunities (weave ONE in naturally ONLY if the moment fits; never interrogate or sound like a checklist):")
                for (item in dueFollowUps) {
                    sb.appendLine("- [${formatRelativeAge(item.createdAt, now)}] ${item.followUpPrompt} (context: ${item.summary})")
                }
            }
            if (topMemories.isNotEmpty()) {
                if (sb.isNotEmpty()) sb.appendLine()
                sb.appendLine("Key Emotional Moments & Experiences:")
                for (item in topMemories.take(6)) {
                    val who = if (item.peopleTag.isNotBlank()) " • with ${item.peopleTag}" else ""
                    sb.appendLine("- [${formatRelativeAge(item.createdAt, now)} • ${item.mood.lowercase(Locale.ROOT)}$who] ${item.summary}")
                }
            }
            if (peopleMemories.isNotEmpty()) {
                val distinctPeople = peopleMemories
                    .flatMap { entry -> entry.peopleTag.split(",").map { it.trim() to entry.mood.lowercase(Locale.ROOT) } }
                    .filter { it.first.isNotBlank() }
                    .distinctBy { it.first.lowercase(Locale.ROOT) }
                    .take(6)
                if (distinctPeople.isNotEmpty()) {
                    sb.appendLine()
                    sb.appendLine("People Who Matter: " + distinctPeople.joinToString(", ") { "${it.first} (${it.second})" })
                }
            }
            sb.toString().trim()
        } catch (_: Exception) {
            ""
        }
    }

    fun formatRelativeAge(timestampMs: Long, nowMs: Long = System.currentTimeMillis()): String {
        val diffMs = (nowMs - timestampMs).coerceAtLeast(0L)
        val mins = TimeUnit.MILLISECONDS.toMinutes(diffMs)
        val hours = TimeUnit.MILLISECONDS.toHours(diffMs)
        val days = TimeUnit.MILLISECONDS.toDays(diffMs)
        return when {
            mins < 5 -> "just now"
            mins < 60 -> "${mins}m ago"
            hours < 24 -> "${hours}h ago"
            days == 1L -> "yesterday"
            days < 7 -> "${days}d ago"
            else -> "${days / 7}w ago"
        }
    }

    private fun tokenOverlap(a: String, b: String): Float {
        val sa = a.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length > 2 }.toSet()
        val sb = b.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length > 2 }.toSet()
        if (sa.isEmpty() || sb.isEmpty()) return 0f
        val intersection = sa.intersect(sb).size.toFloat()
        return intersection / abs(minOf(sa.size, sb.size)).coerceAtLeast(1)
    }
}
