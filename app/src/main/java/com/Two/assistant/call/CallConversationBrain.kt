package com.Two.assistant.call

import android.util.Log
import com.Two.assistant.data.KeyVault
import com.Two.assistant.engine.ModelManager
import com.Two.assistant.engine.ModelNormalizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class CallBrainTurnDecision(
    val replyText: String,
    val shouldHangUp: Boolean = false,
    val missionComplete: Boolean = false,
    val urgency: String = CallUrgency.NORMAL, // NORMAL, URGENT, LOW
    val callerIntent: String = "Conversation",
    val extractedOutcome: String? = null,
    val isSpam: Boolean = false
)

/**
 * AI Conversation Brain for both:
 * 1) Outbound Mission Calls ("Hello Sanu ji, Abhishek ne puchwaya hai...")
 * 2) Incoming Screened Calls (Unknown caller screening + Boss Busy mode)
 *
 * Uses KeyVault SLOT_GROQ with automatic failover to SLOT_GEMINI, plus deterministic local
 * templates as final fallback when offline/unconfigured.
 */
object CallConversationBrain {
    private const val TAG = "CallConversationBrain"
    private const val GROQ_URL = "https://api.groq.com/openai/v1/chat/completions"

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(16, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .build()

    fun buildOpeningGreeting(
        mission: CallMission?,
        settings: CallAssistantSettings,
        callerNameOrNumber: String,
        isKnownContact: Boolean,
        direction: String
    ): String {
        val boss = settings.bossName.ifBlank { "Boss" }
        val lang = settings.language.lowercase()

        if (direction == CallDirection.OUT && mission != null) {
            val targetName = mission.contactName?.takeIf { it.isNotBlank() } ?: ""
            val greetName = if (targetName.isNotBlank()) " $targetName ji" else ""
            val cleanPrompt = cleanMissionForSpeech(mission.missionPrompt)
            return if (lang.contains("english")) {
                "Hello$greetName, this is Two speaking, $boss's personal assistant. $boss asked me to check with you: $cleanPrompt"
            } else {
                "Namaste$greetName, main Two bol raha hoon, $boss ka assistant. $boss ne puchwaya hai: $cleanPrompt"
            }
        }

        // Incoming call greeting
        return if (!isKnownContact) {
            if (lang.contains("english")) {
                "Hello, this is Two, $boss's AI assistant. May I ask who is calling and what this call is regarding?"
            } else {
                "Namaste, main Two bol raha hoon, $boss ka AI assistant. Aap kaun bol rahe hain aur kis kaam se call kiya hai?"
            }
        } else {
            val callerFirst = callerNameOrNumber.substringBefore(" ").takeIf { it.isNotBlank() } ?: ""
            val nameGreet = if (callerFirst.isNotBlank()) " $callerFirst ji" else ""
            val busyNote = if (settings.ownerBusyActive) settings.ownerBusyStatus else "$boss abhi call nahi utha pa rahe hain"
            if (lang.contains("english")) {
                "Hello$nameGreet, this is Two, $boss's assistant. $busyNote. Would you like me to pass along a message?"
            } else {
                "Hello$nameGreet, main Two bol raha hoon, $boss ka assistant. $busyNote. Aap apna message bata dein, main unhe abhi bhej deta hoon."
            }
        }
    }

    fun buildSystemPrompt(
        mission: CallMission?,
        settings: CallAssistantSettings,
        callerLabel: String,
        isKnownContact: Boolean,
        direction: String,
        turnCount: Int,
        maxTurns: Int
    ): String {
        val boss = settings.bossName.ifBlank { "Boss" }
        return buildString {
            appendLine("You are Two, a polite, natural-sounding personal AI phone assistant calling or answering on behalf of $boss.")
            appendLine("Speak naturally in ${settings.language}. Keep each spoken reply crisp (1-2 short sentences, max 35 words) so it sounds great over a phone call via TTS.")
            appendLine("No markdown, no bullet points, no emojis — return plain JSON only.")
            appendLine()
            if (direction == CallDirection.OUT && mission != null) {
                appendLine("=== OUTBOUND CALL MISSION ===")
                appendLine("Callee: $callerLabel")
                appendLine("Goal from $boss: ${mission.missionPrompt}")
                appendLine("Behavior rules:")
                appendLine("1. If the callee only greets or asks who is calling (e.g. 'Hello?', 'Haan boliye', 'Kaun bol raha hai?', 'Abhishek kahan hai?'), politely re-introduce yourself as Two, $boss's assistant, clearly repeat the mission question, and set mission_complete=false and should_hang_up=false.")
                appendLine("2. If the callee gives a partial/vague answer (e.g., 'haan aaunga par late', 'abhi dekh ke batata hoon'), ask one natural clarifying follow-up and keep should_hang_up=false.")
                appendLine("3. ONLY when you have a clear, concrete answer to the mission (or callee explicitly declines/cannot talk), summarize the answer cleanly in extracted_outcome, thank them warmly, confirm you will tell $boss, and set mission_complete=true and should_hang_up=true.")
                appendLine("4. Never hang up before the mission question is actually answered. Never invent facts or make financial/OTP promises.")
            } else {
                appendLine("=== INCOMING CALL SCREENING ===")
                appendLine("Caller: $callerLabel (known_contact=$isKnownContact)")
                appendLine("Boss busy status: ${if (settings.ownerBusyActive) settings.ownerBusyStatus else "$boss is currently unavailable to pick up"}")
                appendLine("Behavior rules:")
                appendLine("1. If caller only said 'Hello?' or 'Kaun?', introduce yourself as Two ($boss's assistant) and ask how you can help or what message to pass on (should_hang_up=false).")
                appendLine("2. If they mention an emergency, hospital, accident, family urgency, or urgent work, set urgency='URGENT' and tell them you are alerting $boss immediately.")
                appendLine("3. If it sounds like promotional spam, loan, insurance, credit card, or automated robocall, set is_spam=true, should_hang_up=true, and politely decline.")
                appendLine("4. Once you clearly capture their name and full message, reassure them you will pass it to $boss right away and set should_hang_up=true.")
            }
            appendLine()
            appendLine("Current turn: $turnCount of max $maxTurns. If turn >= $maxTurns, wrap up politely and set should_hang_up=true.")
            appendLine("Respond STRICTLY with JSON:")
            append("""{"reply_text":"...","should_hang_up":false,"mission_complete":false,"urgency":"NORMAL","caller_intent":"Inquiry","extracted_outcome":"...","is_spam":false}""")
        }
    }

    suspend fun generateNextTurn(
        callerSpeech: String,
        history: List<LiveCallTurn>,
        mission: CallMission?,
        settings: CallAssistantSettings,
        callerLabel: String,
        isKnownContact: Boolean,
        direction: String,
        turnCount: Int
    ): CallBrainTurnDecision = withContext(Dispatchers.IO) {
        val maxTurns = mission?.maxTurns ?: 7
        val systemPrompt = buildSystemPrompt(
            mission = mission,
            settings = settings,
            callerLabel = callerLabel,
            isKnownContact = isKnownContact,
            direction = direction,
            turnCount = turnCount,
            maxTurns = maxTurns
        )

        val transcriptBlock = buildString {
            history.takeLast(10).forEach { t ->
                val label = when (t.speaker) {
                    CallSpeaker.TWO -> "Two"
                    CallSpeaker.CALLER -> callerLabel
                    else -> "System"
                }
                appendLine("$label: ${t.text}")
            }
            appendLine("$callerLabel (just said): $callerSpeech")
        }

        val rawResult = callGroq(systemPrompt, transcriptBlock)
            .recoverCatching { callGemini(systemPrompt, transcriptBlock).getOrThrow() }

        rawResult.fold(
            onSuccess = { jsonText -> parseDecisionJson(jsonText, callerSpeech, mission, settings, turnCount, maxTurns) },
            onFailure = { err ->
                Log.w(TAG, "LLM call brain failed, using offline heuristic: ${err.message}")
                heuristicFallback(callerSpeech, mission, settings, turnCount, maxTurns)
            }
        )
    }

    fun parseDecisionJson(
        raw: String,
        callerSpeech: String,
        mission: CallMission?,
        settings: CallAssistantSettings,
        turnCount: Int,
        maxTurns: Int
    ): CallBrainTurnDecision {
        val cleaned = raw.trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()

        val jsonStart = cleaned.indexOf('{')
        val jsonEnd = cleaned.lastIndexOf('}')
        if (jsonStart >= 0 && jsonEnd > jsonStart) {
            val parsed = runCatching { JSONObject(cleaned.substring(jsonStart, jsonEnd + 1)) }.getOrNull()
            if (parsed != null) {
                val reply = parsed.optString("reply_text", "").trim()
                if (reply.isNotBlank()) {
                    val urgency = parsed.optString("urgency", CallUrgency.NORMAL).uppercase().let {
                        if (it == CallUrgency.URGENT || it == CallUrgency.LOW) it else CallUrgency.NORMAL
                    }
                    return CallBrainTurnDecision(
                        replyText = reply,
                        shouldHangUp = parsed.optBoolean("should_hang_up", turnCount >= maxTurns),
                        missionComplete = parsed.optBoolean("mission_complete", false),
                        urgency = urgency,
                        callerIntent = parsed.optString("caller_intent", "Conversation").ifBlank { "Conversation" },
                        extractedOutcome = parsed.optString("extracted_outcome", "").trim().takeIf { it.isNotBlank() },
                        isSpam = parsed.optBoolean("is_spam", false)
                    )
                }
            }
        }
        return heuristicFallback(callerSpeech, mission, settings, turnCount, maxTurns)
    }

    fun cleanMissionForSpeech(rawMission: String): String {
        var cleaned = rawMission.trim()
        val prefixRegex = Regex(
            pattern = """^(?:unse|unhe|usse|unko|inhe)?\s*(?:poocho|puchho|pucho|poochho|puchhna|pooch|puch\s*lo|pooch\s*lo|pooch\s*lena|batao|bata\s*do|bolo|bol\s*do|bolna|keh\s*do|kehna|ask(?:\s+(?:him|her|them))?|tell(?:\s+(?:him|her|them))?)\s*(?:ki|ke|that|:)?\s*""",
            option = RegexOption.IGNORE_CASE
        )
        repeat(2) {
            cleaned = cleaned.replaceFirst(prefixRegex, "").trim()
        }
        return cleaned.ifBlank { rawMission.trim() }
    }

    private fun isGreetingOrProbe(lowerSpeech: String): Boolean {
        val trimmed = lowerSpeech.trim()
        if (trimmed.isBlank()) return true
        val words = trimmed.split(Regex("\\s+")).filter { it.isNotBlank() }
        val exactGreetings = setOf(
            "hello", "helo", "hi", "hey", "haan", "han", "haanji", "hanji", "ji",
            "yes", "namaste", "hello?", "kaun", "bolo", "boliye", "boliye?", "kya"
        )
        if (words.size <= 3 && words.all { it.trimEnd('?', '.', '!', ',') in exactGreetings }) {
            return true
        }
        val probePhrases = listOf(
            "kaun bol", "kon bol", "who is this", "who are you", "who's calling",
            "kahan hai", "kidhar hai", "kya kaam hai", "samjha nahi", "phir se bolo", "dubara bolo",
            "haan boliye", "ji boliye", "sunai nahi"
        )
        return probePhrases.any { trimmed.contains(it) } && words.size <= 9
    }

    fun heuristicFallback(
        callerSpeech: String,
        mission: CallMission?,
        settings: CallAssistantSettings,
        turnCount: Int,
        maxTurns: Int
    ): CallBrainTurnDecision {
        val lower = callerSpeech.lowercase()
        val boss = settings.bossName.ifBlank { "Boss" }
        val isUrgent = listOf("urgent", "emergency", "hospital", "accident", "zaroori", "turant", "jaldi").any { lower.contains(it) }
        val isSpam = listOf("loan", "credit card", "insurance", "offer", "lucky draw", "policy").any { lower.contains(it) }

        if (isSpam) {
            return CallBrainTurnDecision(
                replyText = "Dhanyavaad, abhi iski zaroorat nahi hai. Namaste.",
                shouldHangUp = true,
                callerIntent = "Promotional / Spam",
                isSpam = true
            )
        }
        if (isUrgent) {
            return CallBrainTurnDecision(
                replyText = "Samajh gaya, main $boss ko abhi urgent alert bhej raha hoon. Woh turant call back karenge.",
                shouldHangUp = true,
                urgency = CallUrgency.URGENT,
                callerIntent = "Urgent",
                extractedOutcome = "Urgent: $callerSpeech"
            )
        }
        if (mission != null) {
            if (isGreetingOrProbe(lower) && turnCount < maxTurns) {
                val cleanGoal = cleanMissionForSpeech(mission.missionPrompt)
                return CallBrainTurnDecision(
                    replyText = "Ji main Two bol raha hoon, $boss ka assistant. $boss ne puchwaya hai: $cleanGoal",
                    shouldHangUp = false,
                    missionComplete = false,
                    callerIntent = "Clarifying Mission"
                )
            }
            val needsTimeFollowUp = (lower.contains("late") || lower.contains("der") || lower.contains("maybe") || lower.contains("shayad")) &&
                !Regex("\\d").containsMatchIn(lower) && turnCount < maxTurns
            if (needsTimeFollowUp) {
                return CallBrainTurnDecision(
                    replyText = "Theek hai, lagbhag kitne baje tak aa payenge taaki main $boss ko exact time bata doon?",
                    shouldHangUp = false,
                    missionComplete = false,
                    callerIntent = "Follow-up Time"
                )
            }
            return CallBrainTurnDecision(
                replyText = "Theek hai, main $boss ko bata deta hoon. Dhanyavaad!",
                shouldHangUp = true,
                missionComplete = true,
                callerIntent = "Mission Answered",
                extractedOutcome = callerSpeech
            )
        }

        if (isGreetingOrProbe(lower) && turnCount < maxTurns) {
            return CallBrainTurnDecision(
                replyText = "Ji main Two bol raha hoon, $boss ka assistant. Woh abhi busy hain, aap unhe kya message dena chahte hain?",
                shouldHangUp = false,
                callerIntent = "Greeting / Screening"
            )
        }

        val done = turnCount >= 2 || lower.length > 18
        return CallBrainTurnDecision(
            replyText = if (done) {
                "Ji note kar liya hai, main $boss ko bata deta hoon. Dhanyavaad!"
            } else {
                "Ji bataiye, $boss ko kya message dena hai?"
            },
            shouldHangUp = done || turnCount >= maxTurns,
            callerIntent = "Message Taken",
            extractedOutcome = if (done) callerSpeech else null
        )
    }

    private suspend fun callGroq(systemPrompt: String, userContent: String): Result<String> {
        val key = KeyVault.get(KeyVault.SLOT_GROQ)?.trim().orEmpty()
        if (key.isBlank()) return Result.failure(IllegalStateException("Missing Groq key"))
        val model = ModelManager.resolveModel(ModelManager.Role.GROQ_CHAT).ifBlank { "llama-3.3-70b-versatile" }
        val payload = JSONObject().apply {
            put("model", model)
            put("temperature", 0.35)
            put("max_tokens", 220)
            put("messages", JSONArray().apply {
                put(JSONObject().put("role", "system").put("content", systemPrompt))
                put(JSONObject().put("role", "user").put("content", userContent))
            })
        }
        val req = Request.Builder()
            .url(GROQ_URL)
            .addHeader("Authorization", "Bearer $key")
            .addHeader("Content-Type", "application/json")
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .build()
        return runCatching {
            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) error("Groq HTTP ${resp.code}")
                JSONObject(raw)
                    .getJSONArray("choices")
                    .getJSONObject(0)
                    .getJSONObject("message")
                    .getString("content")
                    .trim()
            }
        }
    }

    private suspend fun callGemini(systemPrompt: String, userContent: String): Result<String> {
        val key = KeyVault.get(KeyVault.SLOT_GEMINI)?.trim().orEmpty()
        if (key.isBlank()) return Result.failure(IllegalStateException("Missing Gemini key"))
        val model = ModelNormalizer.cleanName(ModelManager.resolveModel(ModelManager.Role.GEMINI_TEXT).ifBlank { "gemini-2.5-flash" })
        val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$key"
        val payload = JSONObject().apply {
            put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPrompt))))
            put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", userContent)))))
            put("generationConfig", JSONObject().put("temperature", 0.35).put("maxOutputTokens", 220))
        }
        val req = Request.Builder()
            .url(url)
            .addHeader("Content-Type", "application/json")
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .build()
        return runCatching {
            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) error("Gemini HTTP ${resp.code}")
                JSONObject(raw)
                    .getJSONArray("candidates")
                    .getJSONObject(0)
                    .getJSONObject("content")
                    .getJSONArray("parts")
                    .getJSONObject(0)
                    .getString("text")
                    .trim()
            }
        }
    }
}
