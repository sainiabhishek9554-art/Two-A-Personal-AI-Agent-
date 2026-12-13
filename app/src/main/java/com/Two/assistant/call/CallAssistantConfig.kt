package com.Two.assistant.call

import android.content.Context
import android.content.SharedPreferences
import com.Two.assistant.BuildStamp
import com.Two.assistant.data.NovaPreferences
import com.Two.assistant.data.dataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

/**
 * Remote Config keys reserved for Part 2 (Cloud Voice Bridge) and Part 3 (Conversation Brain).
 */
object CallRemoteConfigKeys {
    const val BRIDGE_NUMBER = "call_bridge_number"
    const val BRIDGE_WS_URL = "call_bridge_ws_url"
    const val SPAM_PREFIX_RULES_JSON = "call_spam_prefix_rules_json"
    const val CALL_ASSISTANT_PLAY_SAFE = "call_assistant_play_safe_mode"
    const val BRIDGE_ENABLED = "call_bridge_enabled"
    const val DEFAULT_RING_DELAY_SEC = "call_default_ring_delay_sec"
}

data class CallAssistantSettings(
    val masterEnabled: Boolean = false,
    val ringDelaySeconds: Int = NovaPreferences.DEFAULT_CALL_RING_DELAY,
    val bossName: String = "Boss",
    val introLine: String = NovaPreferences.DEFAULT_CALL_INTRO_LINE,
    val language: String = NovaPreferences.DEFAULT_CALL_LANGUAGE,
    val confirmBeforeAiCalls: Boolean = true,
    val bridgeNumber: String = "",
    val forwardNoAnswer: Boolean = true,
    val forwardBusy: Boolean = true,
    val forwardUnreachable: Boolean = false,
    val forwardingConfirmed: Boolean = false,
    val blockHiddenNumbers: Boolean = false,
    val repeatWindowMinutes: Int = 10,
    val repeatThreshold: Int = 3,
    val spamRulesJson: String = CallAssistantConfig.DEFAULT_SPAM_PREFIX_RULES_JSON,
    val allowList: List<String> = emptyList(),
    val blockList: List<String> = emptyList(),
    val remotePlaySafeFlag: Boolean = false,
    val autoAnswerMode: String = "BUSY_MODE",
    val autoAnswerDelaySeconds: Int = NovaPreferences.DEFAULT_CALL_AUTO_ANSWER_DELAY,
    val ownerBusyActive: Boolean = false,
    val ownerBusyStatus: String = NovaPreferences.DEFAULT_CALL_BUSY_STATUS,
    val speakerAiEnabled: Boolean = true,
    val screenUnknownWithAi: Boolean = true,
    val bridgeWsUrl: String = "",
    val specialNumbers: List<String> = emptyList(),
    val ignoreUnknownCalls: Boolean = false,
    val autoCutSpam: Boolean = true
)

/**
 * Fast synchronous cache + DataStore sync for TwoCallScreeningService (zero-blocking on incoming calls)
 * and Compose Call Assistant UI.
 */
object CallAssistantConfig {
    private const val FAST_PREFS = "two_call_fast_cache"
    private const val KEY_BRIDGE_SPAM_JSON = "bridge_spam_numbers_json"

    val DEFAULT_SPAM_PREFIX_RULES_JSON = """
        [
          {"prefix":"+91140","score":75,"label":"Registered Telemarketer (140)"},
          {"prefix":"140","score":75,"label":"Registered Telemarketer (140)"},
          {"prefix":"+140","score":75,"label":"Telemarketer Prefix 140"},
          {"prefix":"+91160","score":55,"label":"Service/Promotional Call (160)"},
          {"prefix":"000","score":70,"label":"Suspicious Spoofed Prefix (000)"}
        ]
    """.trimIndent()

    private val _cachedSettings = MutableStateFlow(CallAssistantSettings())
    val cachedSettings: StateFlow<CallAssistantSettings> = _cachedSettings.asStateFlow()

    private val _bridgeSpamNumbers = MutableStateFlow<Set<String>>(emptySet())
    val bridgeSpamNumbers: StateFlow<Set<String>> = _bridgeSpamNumbers.asStateFlow()

    /**
     * Flavor gate combining BuildStamp / BuildConfig flavor and remote config flag.
     * Play mode strictly forbids READ_CALL_LOG, SEND_SMS, and Accessibility call automation.
     */
    fun isPlayRestrictedMode(): Boolean {
        return !BuildStamp.isDirect || _cachedSettings.value.remotePlaySafeFlag
    }

    fun canUseDirectCallEnhancements(): Boolean = !isPlayRestrictedMode()

    fun settingsFlow(context: Context): Flow<CallAssistantSettings> {
        return context.dataStore.data.map { prefs ->
            val settings = CallAssistantSettings(
                masterEnabled = prefs[NovaPreferences.KEY_CALL_ASSISTANT_ENABLED] ?: false,
                ringDelaySeconds = (prefs[NovaPreferences.KEY_CALL_RING_DELAY_SEC] ?: NovaPreferences.DEFAULT_CALL_RING_DELAY).coerceIn(5, 30),
                bossName = (prefs[NovaPreferences.KEY_CALL_BOSS_NAME] ?: prefs[NovaPreferences.KEY_USER_NAME] ?: "Boss").ifBlank { "Boss" },
                introLine = (prefs[NovaPreferences.KEY_CALL_INTRO_LINE] ?: NovaPreferences.DEFAULT_CALL_INTRO_LINE).ifBlank { NovaPreferences.DEFAULT_CALL_INTRO_LINE },
                language = (prefs[NovaPreferences.KEY_CALL_LANGUAGE] ?: NovaPreferences.DEFAULT_CALL_LANGUAGE).ifBlank { NovaPreferences.DEFAULT_CALL_LANGUAGE },
                confirmBeforeAiCalls = prefs[NovaPreferences.KEY_CALL_CONFIRM_AI_CALLS] ?: true,
                bridgeNumber = prefs[NovaPreferences.KEY_CALL_BRIDGE_NUMBER] ?: "",
                forwardNoAnswer = prefs[NovaPreferences.KEY_CALL_FWD_NO_ANSWER] ?: true,
                forwardBusy = prefs[NovaPreferences.KEY_CALL_FWD_BUSY] ?: true,
                forwardUnreachable = prefs[NovaPreferences.KEY_CALL_FWD_UNREACHABLE] ?: false,
                forwardingConfirmed = prefs[NovaPreferences.KEY_CALL_FWD_CONFIRMED] ?: false,
                blockHiddenNumbers = prefs[NovaPreferences.KEY_CALL_BLOCK_HIDDEN] ?: false,
                repeatWindowMinutes = (prefs[NovaPreferences.KEY_CALL_REPEAT_WINDOW_MIN] ?: 10).coerceIn(1, 120),
                repeatThreshold = (prefs[NovaPreferences.KEY_CALL_REPEAT_THRESHOLD] ?: 3).coerceIn(2, 20),
                spamRulesJson = prefs[NovaPreferences.KEY_CALL_SPAM_RULES_JSON] ?: DEFAULT_SPAM_PREFIX_RULES_JSON,
                allowList = parseStringList(prefs[NovaPreferences.KEY_CALL_ALLOW_LIST_JSON]),
                blockList = parseStringList(prefs[NovaPreferences.KEY_CALL_BLOCK_LIST_JSON]),
                remotePlaySafeFlag = prefs[NovaPreferences.KEY_CALL_REMOTE_PLAY_SAFE] ?: false,
                autoAnswerMode = prefs[NovaPreferences.KEY_CALL_AUTO_ANSWER_MODE] ?: "BUSY_MODE",
                autoAnswerDelaySeconds = (prefs[NovaPreferences.KEY_CALL_AUTO_ANSWER_DELAY_SEC] ?: NovaPreferences.DEFAULT_CALL_AUTO_ANSWER_DELAY).coerceIn(2, 30),
                ownerBusyActive = prefs[NovaPreferences.KEY_CALL_OWNER_BUSY_ACTIVE] ?: false,
                ownerBusyStatus = (prefs[NovaPreferences.KEY_CALL_OWNER_BUSY_STATUS] ?: NovaPreferences.DEFAULT_CALL_BUSY_STATUS).ifBlank { NovaPreferences.DEFAULT_CALL_BUSY_STATUS },
                speakerAiEnabled = prefs[NovaPreferences.KEY_CALL_SPEAKER_AI_ENABLED] ?: true,
                screenUnknownWithAi = prefs[NovaPreferences.KEY_CALL_SCREEN_UNKNOWN_WITH_AI] ?: true,
                bridgeWsUrl = prefs[NovaPreferences.KEY_CALL_BRIDGE_WS_URL] ?: "",
                specialNumbers = parseStringList(prefs[NovaPreferences.KEY_CALL_SPECIAL_NUMBERS_JSON]),
                ignoreUnknownCalls = prefs[NovaPreferences.KEY_CALL_IGNORE_UNKNOWN] ?: false,
                autoCutSpam = prefs[NovaPreferences.KEY_CALL_AUTO_CUT_SPAM] ?: true
            )
            _cachedSettings.value = settings
            writeFastCache(context, settings)
            settings
        }
    }

    suspend fun getSettings(context: Context): CallAssistantSettings {
        val prefs = context.dataStore.data.first()
        val settings = CallAssistantSettings(
            masterEnabled = prefs[NovaPreferences.KEY_CALL_ASSISTANT_ENABLED] ?: false,
            ringDelaySeconds = (prefs[NovaPreferences.KEY_CALL_RING_DELAY_SEC] ?: NovaPreferences.DEFAULT_CALL_RING_DELAY).coerceIn(5, 30),
            bossName = (prefs[NovaPreferences.KEY_CALL_BOSS_NAME] ?: prefs[NovaPreferences.KEY_USER_NAME] ?: "Boss").ifBlank { "Boss" },
            introLine = (prefs[NovaPreferences.KEY_CALL_INTRO_LINE] ?: NovaPreferences.DEFAULT_CALL_INTRO_LINE).ifBlank { NovaPreferences.DEFAULT_CALL_INTRO_LINE },
            language = (prefs[NovaPreferences.KEY_CALL_LANGUAGE] ?: NovaPreferences.DEFAULT_CALL_LANGUAGE).ifBlank { NovaPreferences.DEFAULT_CALL_LANGUAGE },
            confirmBeforeAiCalls = prefs[NovaPreferences.KEY_CALL_CONFIRM_AI_CALLS] ?: true,
            bridgeNumber = prefs[NovaPreferences.KEY_CALL_BRIDGE_NUMBER] ?: "",
            forwardNoAnswer = prefs[NovaPreferences.KEY_CALL_FWD_NO_ANSWER] ?: true,
            forwardBusy = prefs[NovaPreferences.KEY_CALL_FWD_BUSY] ?: true,
            forwardUnreachable = prefs[NovaPreferences.KEY_CALL_FWD_UNREACHABLE] ?: false,
            forwardingConfirmed = prefs[NovaPreferences.KEY_CALL_FWD_CONFIRMED] ?: false,
            blockHiddenNumbers = prefs[NovaPreferences.KEY_CALL_BLOCK_HIDDEN] ?: false,
            repeatWindowMinutes = (prefs[NovaPreferences.KEY_CALL_REPEAT_WINDOW_MIN] ?: 10).coerceIn(1, 120),
            repeatThreshold = (prefs[NovaPreferences.KEY_CALL_REPEAT_THRESHOLD] ?: 3).coerceIn(2, 20),
            spamRulesJson = prefs[NovaPreferences.KEY_CALL_SPAM_RULES_JSON] ?: DEFAULT_SPAM_PREFIX_RULES_JSON,
            allowList = parseStringList(prefs[NovaPreferences.KEY_CALL_ALLOW_LIST_JSON]),
            blockList = parseStringList(prefs[NovaPreferences.KEY_CALL_BLOCK_LIST_JSON]),
            remotePlaySafeFlag = prefs[NovaPreferences.KEY_CALL_REMOTE_PLAY_SAFE] ?: false,
            autoAnswerMode = prefs[NovaPreferences.KEY_CALL_AUTO_ANSWER_MODE] ?: "BUSY_MODE",
            autoAnswerDelaySeconds = (prefs[NovaPreferences.KEY_CALL_AUTO_ANSWER_DELAY_SEC] ?: NovaPreferences.DEFAULT_CALL_AUTO_ANSWER_DELAY).coerceIn(2, 30),
            ownerBusyActive = prefs[NovaPreferences.KEY_CALL_OWNER_BUSY_ACTIVE] ?: false,
            ownerBusyStatus = (prefs[NovaPreferences.KEY_CALL_OWNER_BUSY_STATUS] ?: NovaPreferences.DEFAULT_CALL_BUSY_STATUS).ifBlank { NovaPreferences.DEFAULT_CALL_BUSY_STATUS },
            speakerAiEnabled = prefs[NovaPreferences.KEY_CALL_SPEAKER_AI_ENABLED] ?: true,
            screenUnknownWithAi = prefs[NovaPreferences.KEY_CALL_SCREEN_UNKNOWN_WITH_AI] ?: true,
            bridgeWsUrl = prefs[NovaPreferences.KEY_CALL_BRIDGE_WS_URL] ?: "",
            specialNumbers = parseStringList(prefs[NovaPreferences.KEY_CALL_SPECIAL_NUMBERS_JSON]),
            ignoreUnknownCalls = prefs[NovaPreferences.KEY_CALL_IGNORE_UNKNOWN] ?: false,
            autoCutSpam = prefs[NovaPreferences.KEY_CALL_AUTO_CUT_SPAM] ?: true
        )
        _cachedSettings.value = settings
        writeFastCache(context, settings)
        return settings
    }

    /**
     * Synchronous zero-blocking read used inside TwoCallScreeningService.onScreenCall().
     */
    fun getFastSnapshot(context: Context): CallAssistantSettings {
        val sp = fastPrefs(context)
        if (!sp.contains("master_enabled")) return _cachedSettings.value
        val snapshot = CallAssistantSettings(
            masterEnabled = sp.getBoolean("master_enabled", false),
            ringDelaySeconds = sp.getInt("ring_delay_sec", NovaPreferences.DEFAULT_CALL_RING_DELAY),
            bossName = sp.getString("boss_name", "Boss") ?: "Boss",
            introLine = sp.getString("intro_line", NovaPreferences.DEFAULT_CALL_INTRO_LINE) ?: NovaPreferences.DEFAULT_CALL_INTRO_LINE,
            language = sp.getString("language", NovaPreferences.DEFAULT_CALL_LANGUAGE) ?: NovaPreferences.DEFAULT_CALL_LANGUAGE,
            confirmBeforeAiCalls = sp.getBoolean("confirm_ai", true),
            bridgeNumber = sp.getString("bridge_number", "") ?: "",
            forwardNoAnswer = sp.getBoolean("fwd_no_answer", true),
            forwardBusy = sp.getBoolean("fwd_busy", true),
            forwardUnreachable = sp.getBoolean("fwd_unreachable", false),
            forwardingConfirmed = sp.getBoolean("fwd_confirmed", false),
            blockHiddenNumbers = sp.getBoolean("block_hidden", false),
            repeatWindowMinutes = sp.getInt("repeat_window_min", 10),
            repeatThreshold = sp.getInt("repeat_threshold", 3),
            spamRulesJson = sp.getString("spam_rules_json", DEFAULT_SPAM_PREFIX_RULES_JSON) ?: DEFAULT_SPAM_PREFIX_RULES_JSON,
            allowList = parseStringList(sp.getString("allow_list_json", "[]")),
            blockList = parseStringList(sp.getString("block_list_json", "[]")),
            remotePlaySafeFlag = sp.getBoolean("remote_play_safe", false),
            autoAnswerMode = sp.getString("auto_answer_mode", "BUSY_MODE") ?: "BUSY_MODE",
            autoAnswerDelaySeconds = sp.getInt("auto_answer_delay_sec", NovaPreferences.DEFAULT_CALL_AUTO_ANSWER_DELAY),
            ownerBusyActive = sp.getBoolean("owner_busy_active", false),
            ownerBusyStatus = sp.getString("owner_busy_status", NovaPreferences.DEFAULT_CALL_BUSY_STATUS) ?: NovaPreferences.DEFAULT_CALL_BUSY_STATUS,
            speakerAiEnabled = sp.getBoolean("speaker_ai_enabled", true),
            screenUnknownWithAi = sp.getBoolean("screen_unknown_with_ai", true),
            bridgeWsUrl = sp.getString("bridge_ws_url", "") ?: "",
            specialNumbers = parseStringList(sp.getString("special_numbers_json", "[]")),
            ignoreUnknownCalls = sp.getBoolean("ignore_unknown_calls", false),
            autoCutSpam = sp.getBoolean("auto_cut_spam", true)
        )
        _cachedSettings.value = snapshot
        _bridgeSpamNumbers.value = parseStringList(sp.getString(KEY_BRIDGE_SPAM_JSON, "[]")).toSet()
        return snapshot
    }

    fun getBridgeSpamSetFast(context: Context): Set<String> {
        val sp = fastPrefs(context)
        val set = parseStringList(sp.getString(KEY_BRIDGE_SPAM_JSON, "[]")).toSet()
        _bridgeSpamNumbers.value = set
        return set
    }

    fun markBridgeSpamFast(context: Context, number: String, isSpam: Boolean) {
        val clean = normalizeNumberKey(number)
        if (clean.isBlank()) return
        val sp = fastPrefs(context)
        val current = parseStringList(sp.getString(KEY_BRIDGE_SPAM_JSON, "[]")).toMutableSet()
        if (isSpam) current.add(clean) else current.remove(clean)
        sp.edit().putString(KEY_BRIDGE_SPAM_JSON, serializeStringList(current.toList())).apply()
        _bridgeSpamNumbers.value = current
    }

    suspend fun addAllowListNumber(context: Context, number: String) {
        val clean = number.trim()
        if (clean.isBlank()) return
        val cur = getSettings(context)
        val nextAllow = (cur.allowList + clean).distinctBy { normalizeNumberKey(it) }
        val nextBlock = cur.blockList.filterNot { normalizeNumberKey(it) == normalizeNumberKey(clean) }
        NovaPreferences.set(context, NovaPreferences.KEY_CALL_ALLOW_LIST_JSON, serializeStringList(nextAllow))
        NovaPreferences.set(context, NovaPreferences.KEY_CALL_BLOCK_LIST_JSON, serializeStringList(nextBlock))
        getSettings(context)
    }

    suspend fun addBlockListNumber(context: Context, number: String) {
        val clean = number.trim()
        if (clean.isBlank()) return
        val cur = getSettings(context)
        val nextBlock = (cur.blockList + clean).distinctBy { normalizeNumberKey(it) }
        val nextAllow = cur.allowList.filterNot { normalizeNumberKey(it) == normalizeNumberKey(clean) }
        NovaPreferences.set(context, NovaPreferences.KEY_CALL_BLOCK_LIST_JSON, serializeStringList(nextBlock))
        NovaPreferences.set(context, NovaPreferences.KEY_CALL_ALLOW_LIST_JSON, serializeStringList(nextAllow))
        getSettings(context)
    }

    suspend fun removeAllowListNumber(context: Context, number: String) {
        val cur = getSettings(context)
        val next = cur.allowList.filterNot { normalizeNumberKey(it) == normalizeNumberKey(number) }
        NovaPreferences.set(context, NovaPreferences.KEY_CALL_ALLOW_LIST_JSON, serializeStringList(next))
        getSettings(context)
    }

    suspend fun removeBlockListNumber(context: Context, number: String) {
        val cur = getSettings(context)
        val next = cur.blockList.filterNot { normalizeNumberKey(it) == normalizeNumberKey(number) }
        NovaPreferences.set(context, NovaPreferences.KEY_CALL_BLOCK_LIST_JSON, serializeStringList(next))
        markBridgeSpamFast(context, number, isSpam = false)
        getSettings(context)
    }

    suspend fun addSpecialNumber(context: Context, number: String) {
        val clean = number.trim()
        val key = normalizeNumberKey(clean)
        if (clean.isBlank() || key.isBlank()) return
        val cur = getSettings(context)
        val nextSpecial = (cur.specialNumbers + clean).distinctBy { normalizeNumberKey(it) }
        val nextBlock = cur.blockList.filterNot { normalizeNumberKey(it) == key }
        NovaPreferences.set(context, NovaPreferences.KEY_CALL_SPECIAL_NUMBERS_JSON, serializeStringList(nextSpecial))
        NovaPreferences.set(context, NovaPreferences.KEY_CALL_BLOCK_LIST_JSON, serializeStringList(nextBlock))
        markBridgeSpamFast(context, clean, isSpam = false)
        getSettings(context)
    }

    suspend fun removeSpecialNumber(context: Context, number: String) {
        val cur = getSettings(context)
        val next = cur.specialNumbers.filterNot { normalizeNumberKey(it) == normalizeNumberKey(number) }
        NovaPreferences.set(context, NovaPreferences.KEY_CALL_SPECIAL_NUMBERS_JSON, serializeStringList(next))
        getSettings(context)
    }

    fun isSpecialNumber(number: String, specialNumbers: List<String>): Boolean {
        val key = normalizeNumberKey(number)
        if (key.isBlank()) return false
        return specialNumbers.any { normalizeNumberKey(it) == key }
    }

    suspend fun applyRemoteConfig(context: Context, remoteValues: Map<String, Any?>) {
        (remoteValues[CallRemoteConfigKeys.BRIDGE_NUMBER] as? String)?.let {
            NovaPreferences.set(context, NovaPreferences.KEY_CALL_BRIDGE_NUMBER, it.trim())
        }
        (remoteValues[CallRemoteConfigKeys.SPAM_PREFIX_RULES_JSON] as? String)?.let { jsonStr ->
            // Validate JSON array before saving
            try {
                JSONArray(jsonStr)
                NovaPreferences.set(context, NovaPreferences.KEY_CALL_SPAM_RULES_JSON, jsonStr)
            } catch (_: Exception) {}
        }
        (remoteValues[CallRemoteConfigKeys.CALL_ASSISTANT_PLAY_SAFE] as? Boolean)?.let {
            NovaPreferences.set(context, NovaPreferences.KEY_CALL_REMOTE_PLAY_SAFE, it)
        }
        getSettings(context)
    }

    fun normalizeNumberKey(raw: String): String {
        val digitsOnly = raw.filter { it.isDigit() }
        return if (digitsOnly.length > 10) digitsOnly.takeLast(10) else digitsOnly
    }

    private fun writeFastCache(context: Context, s: CallAssistantSettings) {
        fastPrefs(context).edit()
            .putBoolean("master_enabled", s.masterEnabled)
            .putInt("ring_delay_sec", s.ringDelaySeconds)
            .putString("boss_name", s.bossName)
            .putString("intro_line", s.introLine)
            .putString("language", s.language)
            .putBoolean("confirm_ai", s.confirmBeforeAiCalls)
            .putString("bridge_number", s.bridgeNumber)
            .putBoolean("fwd_no_answer", s.forwardNoAnswer)
            .putBoolean("fwd_busy", s.forwardBusy)
            .putBoolean("fwd_unreachable", s.forwardUnreachable)
            .putBoolean("fwd_confirmed", s.forwardingConfirmed)
            .putBoolean("block_hidden", s.blockHiddenNumbers)
            .putInt("repeat_window_min", s.repeatWindowMinutes)
            .putInt("repeat_threshold", s.repeatThreshold)
            .putString("spam_rules_json", s.spamRulesJson)
            .putString("allow_list_json", serializeStringList(s.allowList))
            .putString("block_list_json", serializeStringList(s.blockList))
            .putBoolean("remote_play_safe", s.remotePlaySafeFlag)
            .putString("auto_answer_mode", s.autoAnswerMode)
            .putInt("auto_answer_delay_sec", s.autoAnswerDelaySeconds)
            .putBoolean("owner_busy_active", s.ownerBusyActive)
            .putString("owner_busy_status", s.ownerBusyStatus)
            .putBoolean("speaker_ai_enabled", s.speakerAiEnabled)
            .putBoolean("screen_unknown_with_ai", s.screenUnknownWithAi)
            .putString("bridge_ws_url", s.bridgeWsUrl)
            .putString("special_numbers_json", serializeStringList(s.specialNumbers))
            .putBoolean("ignore_unknown_calls", s.ignoreUnknownCalls)
            .putBoolean("auto_cut_spam", s.autoCutSpam)
            .apply()
    }

    private fun fastPrefs(context: Context): SharedPreferences {
        return context.applicationContext.getSharedPreferences(FAST_PREFS, Context.MODE_PRIVATE)
    }

    fun parseStringList(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                arr.optString(i, "").trim().takeIf { it.isNotEmpty() }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun serializeStringList(items: List<String>): String {
        val arr = JSONArray()
        items.forEach { arr.put(it) }
        return arr.toString()
    }
}
