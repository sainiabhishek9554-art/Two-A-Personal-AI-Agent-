package com.Two.assistant.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "two_assistant_prefs")

object NovaPreferences {
    val KEY_THEME_MODE = stringPreferencesKey("theme_mode") // DARK, LIGHT, SYSTEM
    val KEY_REDUCED_MOTION = booleanPreferencesKey("reduced_motion")
    val KEY_ORB_STYLE = stringPreferencesKey("orb_style") // PEARL, ARCHER, ENERGY, MINIMAL, GLASS, AURORA, PLASMA
    val KEY_PERSONALITY = stringPreferencesKey("personality") // NORMAL, FRIENDLY, etc.
    val KEY_PERSONA_ID = stringPreferencesKey("persona_id")
    val KEY_USER_NAME = stringPreferencesKey("user_name")
    val KEY_ASSISTANT_NAME = stringPreferencesKey("assistant_name")
    val KEY_LANGUAGE = stringPreferencesKey("language")
    val KEY_VOICE_NAME = stringPreferencesKey("voice_name")
    val KEY_VOICE_STYLE_MODE = stringPreferencesKey("voice_style_mode") // AUTO, HAPPY, CALM, etc.
    val KEY_SPEECH_SPEED = floatPreferencesKey("speech_speed")
    val KEY_VOICE_VOLUME = floatPreferencesKey("voice_volume")
    val KEY_LOUD_MODE = booleanPreferencesKey("loud_mode")
    val KEY_LOUDNESS_GAIN = floatPreferencesKey("loudness_gain")
    val KEY_WAKE_WORD_ENABLED = booleanPreferencesKey("wake_word_enabled")
    val KEY_WAKE_PHRASE = stringPreferencesKey("wake_phrase")
    val KEY_WAKE_SENSITIVITY = floatPreferencesKey("wake_sensitivity")
    val KEY_VOICE_BRAIN_MODE = stringPreferencesKey("voice_brain_mode") // AUTO, LIVE_ONLY, PIPELINE_ONLY
    val KEY_STT_ENGINE = stringPreferencesKey("stt_engine") // AUTO, GEMINI, GROQ_WHISPER
    val KEY_CHAT_MODEL_CHOICE = stringPreferencesKey("chat_model_choice")
    val KEY_VOICE_MODEL_CHOICE = stringPreferencesKey("voice_model_choice")
    val KEY_MEMORY_ENABLED = booleanPreferencesKey("memory_enabled")
    val KEY_MEMORY_AUTOSAVE = booleanPreferencesKey("memory_autosave")
    val KEY_EMOTIONAL_MEMORY_ENABLED = booleanPreferencesKey("emotional_memory_enabled")
    val KEY_STYLE_PROFILE_JSON = stringPreferencesKey("style_adaptation_profile_json")
    val KEY_INCOGNITO = booleanPreferencesKey("incognito")
    val KEY_RETENTION = stringPreferencesKey("retention") // FOREVER, ONE_YEAR, 90_DAYS, 30_DAYS
    val KEY_BIOMETRIC_FOR_HIGH_RISK = booleanPreferencesKey("biometric_for_high_risk")
    val KEY_FAST_CONFIRM_MODE = booleanPreferencesKey("fast_confirm_mode")
    val KEY_HAS_ONBOARDED = booleanPreferencesKey("has_onboarded")
    val KEY_ADULT_CONFIRMED = booleanPreferencesKey("adult_confirmed")
    val KEY_MY_SITES = stringPreferencesKey("my_sites") // name to url json
    val KEY_UPDATE_CHECK_URL = stringPreferencesKey("update_check_url")
    val KEY_LIVE_INTERNET_ENABLED = booleanPreferencesKey("live_internet_enabled")

    // Call Assistant Keys (Part 1)
    val KEY_CALL_ASSISTANT_ENABLED = booleanPreferencesKey("call_assistant_enabled")
    val KEY_CALL_RING_DELAY_SEC = intPreferencesKey("call_ring_delay_sec")
    val KEY_CALL_BOSS_NAME = stringPreferencesKey("call_boss_name")
    val KEY_CALL_INTRO_LINE = stringPreferencesKey("call_intro_line")
    val KEY_CALL_LANGUAGE = stringPreferencesKey("call_language")
    val KEY_CALL_CONFIRM_AI_CALLS = booleanPreferencesKey("call_confirm_ai_calls")
    val KEY_CALL_BRIDGE_NUMBER = stringPreferencesKey("call_bridge_number")
    val KEY_CALL_FWD_NO_ANSWER = booleanPreferencesKey("call_fwd_no_answer")
    val KEY_CALL_FWD_BUSY = booleanPreferencesKey("call_fwd_busy")
    val KEY_CALL_FWD_UNREACHABLE = booleanPreferencesKey("call_fwd_unreachable")
    val KEY_CALL_FWD_CONFIRMED = booleanPreferencesKey("call_fwd_confirmed")
    val KEY_CALL_BLOCK_HIDDEN = booleanPreferencesKey("call_block_hidden")
    val KEY_CALL_REPEAT_WINDOW_MIN = intPreferencesKey("call_repeat_window_min")
    val KEY_CALL_REPEAT_THRESHOLD = intPreferencesKey("call_repeat_threshold")
    val KEY_CALL_SPAM_RULES_JSON = stringPreferencesKey("call_spam_rules_json")
    val KEY_CALL_ALLOW_LIST_JSON = stringPreferencesKey("call_allow_list_json")
    val KEY_CALL_BLOCK_LIST_JSON = stringPreferencesKey("call_block_list_json")
    val KEY_CALL_REMOTE_PLAY_SAFE = booleanPreferencesKey("call_remote_play_safe")
    val KEY_CALL_AUTO_ANSWER_MODE = stringPreferencesKey("call_auto_answer_mode") // OFF, BUSY_MODE, AFTER_DELAY, UNKNOWN_ONLY, ALL
    val KEY_CALL_AUTO_ANSWER_DELAY_SEC = intPreferencesKey("call_auto_answer_delay_sec")
    val KEY_CALL_OWNER_BUSY_ACTIVE = booleanPreferencesKey("call_owner_busy_active")
    val KEY_CALL_OWNER_BUSY_STATUS = stringPreferencesKey("call_owner_busy_status")
    val KEY_CALL_SPEAKER_AI_ENABLED = booleanPreferencesKey("call_speaker_ai_enabled")
    val KEY_CALL_SCREEN_UNKNOWN_WITH_AI = booleanPreferencesKey("call_screen_unknown_with_ai")
    val KEY_CALL_BRIDGE_WS_URL = stringPreferencesKey("call_bridge_ws_url")
    val KEY_CALL_SPECIAL_NUMBERS_JSON = stringPreferencesKey("call_special_numbers_json")
    val KEY_CALL_IGNORE_UNKNOWN = booleanPreferencesKey("call_ignore_unknown")
    val KEY_CALL_AUTO_CUT_SPAM = booleanPreferencesKey("call_auto_cut_spam")

    // Social Auto-Reply Engine Keys (Instagram, Facebook, WhatsApp)
    val KEY_AUTOREPLY_ENABLED = booleanPreferencesKey("autoreply_enabled")
    val KEY_AUTOREPLY_DEFAULT_TONE = stringPreferencesKey("autoreply_default_tone")
    val KEY_AUTOREPLY_DEFAULT_INSTRUCTION = stringPreferencesKey("autoreply_default_instruction")
    val KEY_AUTOREPLY_DEBOUNCE_SEC = intPreferencesKey("autoreply_debounce_sec")
    val KEY_AUTOREPLY_NOTIFY_OWNER = booleanPreferencesKey("autoreply_notify_owner")

    // Defaults
    const val DEFAULT_ASSISTANT_NAME = "Two"
    const val DEFAULT_ORB_STYLE = "SOLARIS"
    const val DEFAULT_PERSONALITY = "NORMAL"
    const val DEFAULT_PERSONA_ID = "two_pearl"
    const val DEFAULT_LANGUAGE = "AUTO"
    const val DEFAULT_VOICE = "Aoede"
    const val DEFAULT_THEME = "DARK"
    const val DEFAULT_WAKE_PHRASE = "Hey Two"
    const val DEFAULT_CALL_RING_DELAY = 10
    const val DEFAULT_CALL_AUTO_ANSWER_DELAY = 12
    const val DEFAULT_CALL_LANGUAGE = "Hinglish"
    const val DEFAULT_CALL_INTRO_LINE = "Namaste, main Two bol raha hoon — unka personal AI assistant."
    const val DEFAULT_CALL_BUSY_STATUS = "Abhi busy hain, aap apna zaroori message bata dein main note kar leta hoon."
    const val DEFAULT_AUTOREPLY_TONE = "NATURAL_HINGLISH"
    const val DEFAULT_AUTOREPLY_INSTRUCTION = "Saamne wale ki baat samajhkar natural, polite aur helpful Hinglish mein jawab do. Koi fake promise ya payment/personal secret share mat karo."
    const val DEFAULT_AUTOREPLY_DEBOUNCE_SEC = 3

    fun <T> getFlow(context: Context, key: Preferences.Key<T>, default: T): Flow<T> {
        return context.dataStore.data.map { preferences ->
            preferences[key] ?: default
        }
    }

    suspend fun <T> set(context: Context, key: Preferences.Key<T>, value: T) {
        context.dataStore.edit { preferences ->
            preferences[key] = value
        }
    }
}
