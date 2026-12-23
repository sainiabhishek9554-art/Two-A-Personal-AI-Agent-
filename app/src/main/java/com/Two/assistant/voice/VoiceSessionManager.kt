package com.Two.assistant.voice

import android.content.Context
import android.content.Intent
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.util.Base64
import com.Two.assistant.action.ActionExecutor
import com.Two.assistant.context.LiveContext
import com.Two.assistant.data.KeyVault
import com.Two.assistant.data.LanguagePreference
import com.Two.assistant.data.NovaPreferences
import com.Two.assistant.data.dataStore
import com.Two.assistant.engine.ChatRepository
import com.Two.assistant.engine.EngineError
import com.Two.assistant.engine.ModelManager
import com.Two.assistant.engine.ModelNormalizer
import com.Two.assistant.memory.EmotionalMemoryEngine
import com.Two.assistant.memory.MemoryManager
import com.Two.assistant.memory.MessageEntity
import com.Two.assistant.memory.TwoDatabase
import com.Two.assistant.persona.PersonaAssets
import com.Two.assistant.sentiment.EmpathyPacingEngine
import com.Two.assistant.sentiment.SentimentStateManager
import com.Two.assistant.sentiment.StyleAdaptationEngine
import com.Two.assistant.vision.FaceRecognitionEngine
import com.Two.assistant.vision.VisionStateManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

enum class VoiceState {
    IDLE,
    WAKE,
    LISTENING,
    THINKING,
    SPEAKING,
    ACTING,
    CONNECTING,
    ERROR,
    MUTED
}

enum class VoiceActiveMode {
    LIVE,
    PIPELINE
}

object VoiceSessionManager {
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val sessionMutex = Mutex()
    private val toolExecutionMutex = Mutex()
    private val activeSessionToken = AtomicLong(0L)

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    private val _state = MutableStateFlow(VoiceState.IDLE)
    val state: StateFlow<VoiceState> = _state.asStateFlow()

    private val _liveRms = MutableStateFlow(0f)
    val liveRms: StateFlow<Float> = _liveRms.asStateFlow()

    val amplitude: StateFlow<Float> = _liveRms.asStateFlow()

    private val _statusText = MutableStateFlow("Tap orb to talk")
    val statusText: StateFlow<String> = _statusText.asStateFlow()

    private val _userCaption = MutableStateFlow("")
    val userCaption: StateFlow<String> = _userCaption.asStateFlow()

    private val _assistantCaption = MutableStateFlow("")
    val assistantCaption: StateFlow<String> = _assistantCaption.asStateFlow()

    private val _isActive = MutableStateFlow(false)
    val isActive: StateFlow<Boolean> = _isActive.asStateFlow()

    private val _isMuted = MutableStateFlow(false)
    val isMuted: StateFlow<Boolean> = _isMuted.asStateFlow()

    private val _activeMode = MutableStateFlow(VoiceActiveMode.LIVE)
    val activeMode: StateFlow<VoiceActiveMode> = _activeMode.asStateFlow()

    private val _enginesInUse = MutableStateFlow("Voice: Ready")
    val enginesInUse: StateFlow<String> = _enginesInUse.asStateFlow()

    private var appContextRef: Context? = null
    private var audioIO: LiveAudioIO? = null
    private var liveClient: GeminiLiveClient? = null
    private var setupTimeoutJob: Job? = null
    private var resumptionHandle: String? = null
    val shortTermMemory = ConversationMemory(12)

    private val currentUserTranscriptBuf = StringBuilder()
    private val currentAssistantTranscriptBuf = StringBuilder()

    @Volatile
    private var consecutiveLiveFailures = 0

    // VAD & Pipeline Audio Buffering
    private val pipelineAudioBuffer = ByteArrayOutputStream()
    private var isUserSpeaking = false
    private var silenceStartTime = 0L
    private var speechStartTime = 0L
    @Volatile
    private var isPipelineProcessing = false

    @Volatile
    private var lastUserSpeechHint: Pair<String, Long>? = null

    fun getRecentUserSpeechHint(maxAgeMs: Long = 20_000L): String? {
        val entry = lastUserSpeechHint ?: return null
        return if (System.currentTimeMillis() - entry.second <= maxAgeMs) entry.first else null
    }

    private data class VoiceConfig(
        val personality: Personality,
        val language: LanguagePreference,
        val assistantName: String,
        val voiceName: String,
        val personaName: String,
        val voiceBrainMode: String,
        val sttEngine: String,
        val loudMode: Boolean,
        val loudnessGainMb: Int,
        val memoryEnabled: Boolean,
        val emotionalMemoryEnabled: Boolean,
        val incognito: Boolean,
        val speechSpeed: Float
    )

    private data class LiveAttempt(
        val model: String,
        val apiVersion: String,
        val useFlatSetupLayout: Boolean,
        val includeTools: Boolean,
        val includeSpeechConfig: Boolean,
        val includeTranscriptions: Boolean
    )

    fun resetLiveFailures() {
        consecutiveLiveFailures = 0
    }

    fun setMuted(muted: Boolean) {
        _isMuted.value = muted
        if (_isActive.value) {
            if (muted) {
                _liveRms.value = 0f
                if (_state.value == VoiceState.LISTENING || _state.value == VoiceState.CONNECTING) {
                    _state.value = VoiceState.MUTED
                    _statusText.value = "Microphone muted"
                }
            } else {
                if (_state.value == VoiceState.MUTED) {
                    _state.value = VoiceState.LISTENING
                    _statusText.value = if (_activeMode.value == VoiceActiveMode.LIVE) {
                        "Listening..."
                    } else {
                        "Listening (Pipeline Mode)..."
                    }
                }
            }
        }
    }

    fun toggleMute() {
        setMuted(!_isMuted.value)
    }

    fun sendLiveVideoFrame(jpegBytes: ByteArray) {
        if (!_isActive.value) return
        if (_activeMode.value == VoiceActiveMode.LIVE) {
            liveClient?.sendVideoFrame(jpegBytes)
        }
    }

    private suspend fun loadConfigAndPrompt(context: Context): Pair<VoiceConfig, String> {
        val prefs = context.dataStore.data.first()
        val personalityName = prefs[NovaPreferences.KEY_PERSONALITY] ?: NovaPreferences.DEFAULT_PERSONALITY
        val personality = Personality.fromString(personalityName)

        val langName = prefs[NovaPreferences.KEY_LANGUAGE] ?: NovaPreferences.DEFAULT_LANGUAGE
        val language = LanguagePreference.entries.firstOrNull { it.name.equals(langName, ignoreCase = true) } ?: LanguagePreference.AUTO

        val assistantName = prefs[NovaPreferences.KEY_ASSISTANT_NAME] ?: NovaPreferences.DEFAULT_ASSISTANT_NAME
        val userName = prefs[NovaPreferences.KEY_USER_NAME] ?: ""
        val liveInternetEnabled = prefs[NovaPreferences.KEY_LIVE_INTERNET_ENABLED] ?: true
        val voiceName = prefs[NovaPreferences.KEY_VOICE_NAME] ?: NovaPreferences.DEFAULT_VOICE
        val personaId = prefs[NovaPreferences.KEY_PERSONA_ID] ?: NovaPreferences.DEFAULT_PERSONA_ID
        val personaName = PersonaAssets.getPersona(personaId).name
        val voiceBrainMode = prefs[NovaPreferences.KEY_VOICE_BRAIN_MODE] ?: "AUTO"
        val sttEngine = prefs[NovaPreferences.KEY_STT_ENGINE] ?: "AUTO"
        val loudMode = prefs[NovaPreferences.KEY_LOUD_MODE] ?: false
        val loudnessGainMb = ((prefs[NovaPreferences.KEY_LOUDNESS_GAIN] ?: 0.5f) * 1200f).toInt()
        val memoryEnabled = prefs[NovaPreferences.KEY_MEMORY_ENABLED] ?: true
        val emotionalMemoryEnabled = prefs[NovaPreferences.KEY_EMOTIONAL_MEMORY_ENABLED] ?: true
        val incognito = prefs[NovaPreferences.KEY_INCOGNITO] ?: false
        val speechSpeed = prefs[NovaPreferences.KEY_SPEECH_SPEED] ?: 1.0f

        val cfg = VoiceConfig(
            personality = personality,
            language = language,
            assistantName = assistantName,
            voiceName = voiceName,
            personaName = personaName,
            voiceBrainMode = voiceBrainMode,
            sttEngine = sttEngine,
            loudMode = loudMode,
            loudnessGainMb = loudnessGainMb,
            memoryEnabled = memoryEnabled,
            emotionalMemoryEnabled = emotionalMemoryEnabled,
            incognito = incognito,
            speechSpeed = speechSpeed
        )

        val liveCtx = LiveContext.buildContextBlock(
            context = context,
            personaName = personaName,
            userName = userName,
            liveInternetEnabled = liveInternetEnabled
        )
        val memories = if (memoryEnabled && !incognito) {
            try {
                MemoryManager.getFormattedMemorySnippets(context)
            } catch (_: Exception) {
                ""
            }
        } else {
            ""
        }
        val emotionalMemory = if (memoryEnabled && emotionalMemoryEnabled && !incognito) {
            try {
                EmotionalMemoryEngine.buildPromptBlock(context)
            } catch (_: Exception) {
                ""
            }
        } else {
            ""
        }
        val styleProfile = if (!incognito) {
            try {
                StyleAdaptationEngine.loadProfile(context).also {
                    SentimentStateManager.updateStyleProfile(it)
                }
            } catch (_: Exception) {
                SentimentStateManager.styleProfile.value
            }
        } else {
            SentimentStateManager.styleProfile.value
        }
        val styleDirective = StyleAdaptationEngine.buildPromptDirective(styleProfile)
        val empathyDirective = EmpathyPacingEngine.buildDirective(
            snapshot = SentimentStateManager.snapshot.value,
            latestUserText = lastUserSpeechHint?.first.orEmpty(),
            styleProfile = styleProfile
        ).promptGuidance

        val prompt = PersonalityPromptBuilder.build(
            personality = personality,
            languagePreference = language,
            recap = shortTermMemory.recap(),
            assistantName = assistantName,
            liveContext = liveCtx,
            memorySnippets = memories,
            userName = userName,
            liveInternetEnabled = liveInternetEnabled,
            empathyDirective = empathyDirective,
            styleDirective = styleDirective,
            emotionalMemory = emotionalMemory
        )

        return cfg to prompt
    }

    fun start(context: Context, forcePipeline: Boolean = false) {
        appContextRef = context.applicationContext
        scope.launch {
            sessionMutex.withLock {
                if (_isActive.value && !forcePipeline) return@withLock
                val token = activeSessionToken.incrementAndGet()
                _isActive.value = true
                _isMuted.value = false
                _userCaption.value = ""
                _assistantCaption.value = ""
                currentUserTranscriptBuf.clear()
                currentAssistantTranscriptBuf.clear()
                _state.value = VoiceState.CONNECTING
                _statusText.value = "Connecting..."

                try {
                    val svcIntent = Intent(context, VoiceForegroundService::class.java)
                    context.startForegroundService(svcIntent)
                } catch (_: Exception) {}

                val geminiKey = KeyVault.get(KeyVault.SLOT_GEMINI)
                val groqKey = KeyVault.get(KeyVault.SLOT_GROQ)
                if (geminiKey.isNullOrBlank() && groqKey.isNullOrBlank()) {
                    _state.value = VoiceState.ERROR
                    _statusText.value = "API key missing. Add Gemini or Groq key in Settings."
                    _enginesInUse.value = "Voice: No API key"
                    _isActive.value = false
                    return@withLock
                }

                val (cfg, sysPrompt) = loadConfigAndPrompt(context)

                val usePipelineDirectly = forcePipeline ||
                    cfg.voiceBrainMode == "PIPELINE_ONLY" ||
                    geminiKey.isNullOrBlank() ||
                    (cfg.voiceBrainMode == "AUTO" && consecutiveLiveFailures >= 3)

                if (usePipelineDirectly) {
                    startAudioIo(context, token, cfg)
                    startPipeline(context, token, cfg, sysPrompt)
                } else {
                    val candidates = buildLiveAttemptQueue()
                    _activeMode.value = VoiceActiveMode.LIVE
                    startAudioIo(context, token, cfg)
                    connectNextLiveAttempt(
                        context = context,
                        token = token,
                        geminiKey = geminiKey!!,
                        cfg = cfg,
                        sysPrompt = sysPrompt,
                        attempts = candidates,
                        attemptIndex = 0,
                        lastError = null
                    )
                }
            }
        }
    }

    fun switchToPipeline(context: Context) {
        appContextRef = context.applicationContext
        scope.launch {
            sessionMutex.withLock {
                val token = activeSessionToken.incrementAndGet()
                _isActive.value = true
                setupTimeoutJob?.cancel()
                liveClient?.disconnect()
                liveClient = null
                val (cfg, sysPrompt) = loadConfigAndPrompt(context)
                startAudioIo(context, token, cfg)
                startPipeline(context, token, cfg, sysPrompt)
            }
        }
    }

    fun retryLive(context: Context) {
        consecutiveLiveFailures = 0
        scope.launch {
            stopInternal(null)
            start(context, forcePipeline = false)
        }
    }

    private suspend fun buildLiveAttemptQueue(): List<LiveAttempt> {
        val resolvedPrimary = ModelManager.resolveModel(ModelManager.Role.GEMINI_LIVE)
        val discovered = ModelManager.getLiveCandidates()
        val orderedModels = (listOf(resolvedPrimary) + discovered).distinct()

        val attempts = mutableListOf<LiveAttempt>()
        for (model in orderedModels) {
            val preferredVer = ModelManager.getLiveApiVersion(model)
            val otherVer = if (preferredVer == "v1alpha") "v1beta" else "v1alpha"
            // 1) Standard nested generationConfig setup on preferred API version
            attempts.add(LiveAttempt(model, preferredVer, useFlatSetupLayout = false, includeTools = true, includeSpeechConfig = true, includeTranscriptions = true))
            // 2) Flat setup layout (Part 05A Layout A) on preferred API version
            attempts.add(LiveAttempt(model, preferredVer, useFlatSetupLayout = true, includeTools = true, includeSpeechConfig = true, includeTranscriptions = true))
            // 3) Alternate API version (v1alpha <-> v1beta)
            attempts.add(LiveAttempt(model, otherVer, useFlatSetupLayout = false, includeTools = true, includeSpeechConfig = true, includeTranscriptions = true))
            // 4) Minimal setup (in case transcriptions or tools trigger rejection on preview build)
            attempts.add(LiveAttempt(model, preferredVer, useFlatSetupLayout = false, includeTools = false, includeSpeechConfig = false, includeTranscriptions = false))
        }
        return attempts
    }

    private fun isHeadsetConnected(context: Context): Boolean {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
        return am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any {
            it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                it.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && it.type == AudioDeviceInfo.TYPE_BLE_HEADSET)
        }
    }

    private fun startAudioIo(context: Context, token: Long, cfg: VoiceConfig) {
        audioIO?.stop()
        val echoGuard = EchoGuard(
            isLiveAecEnabled = { audioIO?.isUsingHardwareAec ?: false },
            isHeadsetActive = { isHeadsetConnected(context) },
            onBargeInTriggered = {
                if (activeSessionToken.get() == token && _isActive.value && !_isMuted.value) {
                    audioIO?.flushPlayback()
                    _liveRms.value = 0f
                    _state.value = VoiceState.LISTENING
                    _statusText.value = "Listening..."
                }
            }
        )
        audioIO = LiveAudioIO(
            context = context,
            echoGuard = echoGuard,
            loudMode = cfg.loudMode,
            loudnessGainMb = cfg.loudnessGainMb,
            onChunkRecorded = { chunk, rms ->
                if (activeSessionToken.get() != token || !_isActive.value) return@LiveAudioIO
                if (_isMuted.value) {
                    _liveRms.value = 0f
                    return@LiveAudioIO
                }
                _liveRms.value = rms

                if (_activeMode.value == VoiceActiveMode.LIVE) {
                    liveClient?.sendAudioChunk(chunk)
                } else {
                    handlePipelineMicChunk(context, token, cfg, chunk, rms)
                }
            }
        )
        audioIO?.startRecording()
    }

    private fun connectNextLiveAttempt(
        context: Context,
        token: Long,
        geminiKey: String,
        cfg: VoiceConfig,
        sysPrompt: String,
        attempts: List<LiveAttempt>,
        attemptIndex: Int,
        lastError: String?
    ) {
        if (activeSessionToken.get() != token || !_isActive.value) return

        if (attemptIndex >= attempts.size) {
            consecutiveLiveFailures++
            val reason = lastError ?: "Live handshake failed"
            if (cfg.voiceBrainMode == "LIVE_ONLY") {
                _state.value = VoiceState.ERROR
                _statusText.value = "Live failed: $reason"
                _enginesInUse.value = "Voice: Live Error"
            } else {
                _statusText.value = "Live notice: $reason. Switching to pipeline..."
                startPipeline(context, token, cfg, sysPrompt)
            }
            return
        }

        val attempt = attempts[attemptIndex]
        var setupCompleted = false

        _enginesInUse.value = "Voice: Live (${attempt.model})"
        _state.value = VoiceState.CONNECTING
        _statusText.value = "Connecting ${attempt.model}..."

        setupTimeoutJob?.cancel()
        liveClient?.disconnect()

        val client = GeminiLiveClient(
            apiKey = geminiKey,
            modelName = attempt.model,
            systemInstructionText = sysPrompt,
            voiceName = cfg.voiceName,
            apiVersion = attempt.apiVersion,
            useFlatSetupLayout = attempt.useFlatSetupLayout,
            includeTools = attempt.includeTools,
            includeSpeechConfig = attempt.includeSpeechConfig,
            includeTranscriptions = attempt.includeTranscriptions,
            resumptionHandle = resumptionHandle,
            onSetupComplete = {
                if (activeSessionToken.get() != token || !_isActive.value) return@GeminiLiveClient
                setupCompleted = true
                setupTimeoutJob?.cancel()
                consecutiveLiveFailures = 0
                ModelManager.setVerifiedModel(ModelManager.Role.GEMINI_LIVE, attempt.model, attempt.apiVersion)
                _activeMode.value = VoiceActiveMode.LIVE
                _enginesInUse.value = "Voice: Live (${attempt.model})"
                _state.value = if (_isMuted.value) VoiceState.MUTED else VoiceState.LISTENING
                _statusText.value = if (_isMuted.value) "Microphone muted" else "Listening..."
            },
            onAudioReceived = { pcm ->
                if (activeSessionToken.get() != token || !_isActive.value) return@GeminiLiveClient
                consecutiveLiveFailures = 0
                _state.value = VoiceState.SPEAKING
                _statusText.value = "${cfg.assistantName} speaking..."
                val rms = audioIO?.playAudioChunk(pcm) ?: 0f
                _liveRms.value = rms
            },
            onInputTranscript = { delta ->
                if (activeSessionToken.get() != token || !_isActive.value) return@GeminiLiveClient
                synchronized(currentUserTranscriptBuf) {
                    currentUserTranscriptBuf.append(delta)
                    val trimmed = currentUserTranscriptBuf.toString().trim()
                    _userCaption.value = trimmed
                    if (trimmed.isNotBlank()) {
                        lastUserSpeechHint = trimmed to System.currentTimeMillis()
                    }
                }
            },
            onOutputTranscript = { delta ->
                if (activeSessionToken.get() != token || !_isActive.value) return@GeminiLiveClient
                synchronized(currentAssistantTranscriptBuf) {
                    currentAssistantTranscriptBuf.append(delta)
                    _assistantCaption.value = currentAssistantTranscriptBuf.toString().trim()
                }
            },
            onTurnComplete = {
                if (activeSessionToken.get() != token || !_isActive.value) return@GeminiLiveClient
                flushLiveTranscriptsToMemory(context, cfg)
                val io = audioIO
                if (io != null) {
                    io.markTurnPlaybackComplete {
                        if (activeSessionToken.get() == token && _isActive.value) {
                            _liveRms.value = 0f
                            if (_state.value != VoiceState.ACTING) {
                                _state.value = if (_isMuted.value) VoiceState.MUTED else VoiceState.LISTENING
                                _statusText.value = if (_isMuted.value) "Microphone muted" else "Listening..."
                            }
                        }
                    }
                } else {
                    _liveRms.value = 0f
                    if (_state.value != VoiceState.ACTING) {
                        _state.value = if (_isMuted.value) VoiceState.MUTED else VoiceState.LISTENING
                        _statusText.value = if (_isMuted.value) "Microphone muted" else "Listening..."
                    }
                }
            },
            onInterrupted = {
                if (activeSessionToken.get() != token || !_isActive.value) return@GeminiLiveClient
                audioIO?.flushPlayback()
                flushLiveTranscriptsToMemory(context, cfg)
                _liveRms.value = 0f
                _state.value = if (_isMuted.value) VoiceState.MUTED else VoiceState.LISTENING
                _statusText.value = if (_isMuted.value) "Microphone muted" else "Listening..."
            },
            onResumptionHandle = { handle ->
                resumptionHandle = handle
            },
            onGoAway = {
                if (activeSessionToken.get() == token && _isActive.value) {
                    refreshInstructions()
                }
            },
            onToolCallBatch = { batch ->
                if (activeSessionToken.get() != token || !_isActive.value) return@GeminiLiveClient
                scope.launch {
                    toolExecutionMutex.withLock {
                        if (activeSessionToken.get() != token || !_isActive.value) return@withLock
                        _state.value = VoiceState.ACTING
                        val responses = mutableListOf<Triple<String, String, JSONObject>>()
                        for ((callId, name, args) in batch) {
                            if (activeSessionToken.get() != token || !_isActive.value) break
                            _statusText.value = "Running $name..."
                            val result = try {
                                ActionExecutor.execute(name, args)
                            } catch (e: Exception) {
                                com.Two.assistant.action.ToolExecutionResult(
                                    status = "error",
                                    detail = e.message ?: "Tool execution failed"
                                )
                            }
                            val respJson = JSONObject().apply {
                                put("status", result.status)
                                put("detail", result.detail)
                                if (result.options.isNotEmpty()) {
                                    put("options", JSONArray(result.options))
                                }
                                result.taskId?.let { put("task_id", it) }
                            }
                            responses.add(Triple(callId, name, respJson))
                        }
                        if (activeSessionToken.get() == token && _isActive.value && responses.isNotEmpty()) {
                            _state.value = VoiceState.THINKING
                            _statusText.value = "${cfg.assistantName} finalizing response..."
                            liveClient?.sendToolResponses(responses)
                        }
                    }
                }
            },
            onError = { error ->
                if (activeSessionToken.get() != token || !_isActive.value) return@GeminiLiveClient
                setupTimeoutJob?.cancel()
                if (!setupCompleted) {
                    connectNextLiveAttempt(
                        context = context,
                        token = token,
                        geminiKey = geminiKey,
                        cfg = cfg,
                        sysPrompt = sysPrompt,
                        attempts = attempts,
                        attemptIndex = attemptIndex + 1,
                        lastError = error
                    )
                } else {
                    // Mid-session disconnect/rejection (e.g. if model closed after audio input):
                    // try next candidate before falling back to REST Pipeline
                    consecutiveLiveFailures++
                    connectNextLiveAttempt(
                        context = context,
                        token = token,
                        geminiKey = geminiKey,
                        cfg = cfg,
                        sysPrompt = sysPrompt,
                        attempts = attempts,
                        attemptIndex = attemptIndex + 1,
                        lastError = error
                    )
                }
            }
        )

        liveClient = client
        client.connect()

        setupTimeoutJob = scope.launch {
            delay(5500L)
            if (!setupCompleted && activeSessionToken.get() == token && _isActive.value && liveClient === client) {
                client.disconnect()
                connectNextLiveAttempt(
                    context = context,
                    token = token,
                    geminiKey = geminiKey,
                    cfg = cfg,
                    sysPrompt = sysPrompt,
                    attempts = attempts,
                    attemptIndex = attemptIndex + 1,
                    lastError = "Handshake timeout on ${attempt.model}"
                )
            }
        }
    }

    private fun flushLiveTranscriptsToMemory(context: Context, cfg: VoiceConfig) {
        val uText = synchronized(currentUserTranscriptBuf) {
            val s = currentUserTranscriptBuf.toString().trim()
            currentUserTranscriptBuf.clear()
            s
        }
        val aText = synchronized(currentAssistantTranscriptBuf) {
            val s = currentAssistantTranscriptBuf.toString().trim()
            currentAssistantTranscriptBuf.clear()
            s
        }

        if (uText.isNotBlank()) {
            shortTermMemory.addTurn("user", uText)
        }
        if (aText.isNotBlank()) {
            shortTermMemory.addTurn("assistant", aText)
        }
        if (uText.isNotBlank() || aText.isNotBlank()) {
            val recent = shortTermMemory.getTurns().map { turn ->
                com.Two.assistant.engine.ChatMessage(
                    role = if (turn.role.equals("user", ignoreCase = true)) "user" else "assistant",
                    content = turn.content
                )
            }
            SentimentStateManager.updateFromMessages(recent)
        }

        if ((uText.isNotBlank() || aText.isNotBlank()) && cfg.memoryEnabled && !cfg.incognito) {
            scope.launch {
                try {
                    val dao = TwoDatabase.getInstance(context).memoryDao()
                    if (uText.isNotBlank() && !MemoryManager.containsProhibitedData(uText)) {
                        dao.insertMessage(MessageEntity(sessionId = "voice_live", role = "user", text = uText, channel = "voice"))
                        val updatedStyle = StyleAdaptationEngine.observeUserMessage(context, uText)
                        SentimentStateManager.updateStyleProfile(updatedStyle)
                        if (cfg.emotionalMemoryEnabled) {
                            EmotionalMemoryEngine.observeTurn(context, uText, channel = "voice", assistantReply = aText)
                        }
                    }
                    if (aText.isNotBlank() && !MemoryManager.containsProhibitedData(aText)) {
                        dao.insertMessage(MessageEntity(sessionId = "voice_live", role = "assistant", text = aText, channel = "voice"))
                    }
                } catch (_: Exception) {}
            }
        }
    }

    private var currentPipelinePrompt: String = ""

    private fun startPipeline(context: Context, token: Long, cfg: VoiceConfig, sysPrompt: String) {
        if (activeSessionToken.get() != token || !_isActive.value) return
        liveClient?.disconnect()
        liveClient = null
        setupTimeoutJob?.cancel()
        currentPipelinePrompt = sysPrompt

        _activeMode.value = VoiceActiveMode.PIPELINE
        _enginesInUse.value = "Voice: REST Pipeline"
        _state.value = if (_isMuted.value) VoiceState.MUTED else VoiceState.LISTENING
        _statusText.value = if (_isMuted.value) "Microphone muted" else "Listening (Pipeline Mode)..."
        resetVadState()
    }

    private fun handlePipelineMicChunk(
        context: Context,
        token: Long,
        cfg: VoiceConfig,
        chunk: ByteArray,
        rms: Float
    ) {
        val currentState = _state.value
        if (currentState != VoiceState.LISTENING || isPipelineProcessing) return

        // Responsive threshold for indoor speech across both VOICE_COMMUNICATION and MIC sources
        val isSpeech = rms >= 0.008f
        val now = System.currentTimeMillis()

        if (isSpeech) {
            if (!isUserSpeaking) {
                isUserSpeaking = true
                speechStartTime = now
                pipelineAudioBuffer.reset()
            }
            silenceStartTime = 0L
            pipelineAudioBuffer.write(chunk)
        } else if (isUserSpeaking) {
            pipelineAudioBuffer.write(chunk)
            if (silenceStartTime == 0L) {
                silenceStartTime = now
            }
            val silenceDuration = now - silenceStartTime
            val speechDuration = now - speechStartTime

            if (silenceDuration >= 900L) {
                if (speechDuration >= 350L) {
                    val pcmData = pipelineAudioBuffer.toByteArray()
                    resetVadState()
                    processPipelineUtterance(context, token, cfg, currentPipelinePrompt, pcmData)
                } else {
                    resetVadState()
                }
            }
        }
    }

    private fun resetVadState() {
        isUserSpeaking = false
        silenceStartTime = 0L
        speechStartTime = 0L
        pipelineAudioBuffer.reset()
    }

    private fun processPipelineUtterance(
        context: Context,
        token: Long,
        cfg: VoiceConfig,
        sysPrompt: String,
        pcmData: ByteArray
    ) {
        if (isPipelineProcessing || activeSessionToken.get() != token) return
        isPipelineProcessing = true

        scope.launch {
            try {
                _state.value = VoiceState.THINKING
                _statusText.value = "Transcribing..."

                val geminiKey = KeyVault.get(KeyVault.SLOT_GEMINI)
                val groqKey = KeyVault.get(KeyVault.SLOT_GROQ)
                val wavBytes = pcmToWav(pcmData, 16000)

                val userText = when (cfg.sttEngine) {
                    "GROQ_WHISPER" -> {
                        if (!groqKey.isNullOrBlank()) performGroqWhisperStt(groqKey, wavBytes)
                        else if (!geminiKey.isNullOrBlank()) performGeminiStt(geminiKey, wavBytes)
                        else ""
                    }
                    else -> {
                        val gText = if (!geminiKey.isNullOrBlank()) performGeminiStt(geminiKey, wavBytes) else ""
                        if (gText.isNotBlank()) gText
                        else if (!groqKey.isNullOrBlank()) performGroqWhisperStt(groqKey, wavBytes)
                        else ""
                    }
                }

                if (userText.isBlank() || activeSessionToken.get() != token) {
                    if (activeSessionToken.get() == token && _isActive.value) {
                        _statusText.value = "Listening (Pipeline Mode)..."
                        _state.value = VoiceState.LISTENING
                    }
                    return@launch
                }

                lastUserSpeechHint = userText to System.currentTimeMillis()
                _userCaption.value = userText
                _statusText.value = "${cfg.assistantName} thinking..."

                var responseText = ""
                val recentHistory = shortTermMemory.getTurns().map { turn ->
                    com.Two.assistant.engine.ChatMessage(
                        role = if (turn.role.equals("user", ignoreCase = true)) "user" else "assistant",
                        content = turn.content
                    )
                }
                val visionSnap = VisionStateManager.snapshot.value
                val attachedFrame = if (visionSnap.isCameraActive) VisionStateManager.latestFrameJpeg else null
                val promptWithLiveVision = if (visionSnap.isCameraActive) {
                    "$sysPrompt\n\nLIVE CAMERA SNAPSHOT RIGHT NOW:\n${VisionStateManager.buildVisionContextSummary(context)}"
                } else {
                    sysPrompt
                }
                val chatResult = ChatRepository.sendChat(
                    systemPrompt = promptWithLiveVision,
                    history = recentHistory,
                    userMessage = userText,
                    imageJpeg = attachedFrame,
                    onUpdate = { partial, isFinished, _, _ ->
                        if (isFinished && partial.isNotBlank()) {
                            responseText = partial
                        }
                    }
                )

                val finalReply = chatResult.getOrDefault(responseText).ifBlank { responseText }
                if (finalReply.isBlank() || activeSessionToken.get() != token) {
                    if (activeSessionToken.get() == token && _isActive.value) {
                        _statusText.value = "Listening (Pipeline Mode)..."
                        _state.value = VoiceState.LISTENING
                    }
                    return@launch
                }

                _assistantCaption.value = finalReply
                shortTermMemory.addTurn("user", userText)
                shortTermMemory.addTurn("assistant", finalReply)
                SentimentStateManager.updateFromMessages(
                    shortTermMemory.getTurns().map { turn ->
                        com.Two.assistant.engine.ChatMessage(
                            role = if (turn.role.equals("user", ignoreCase = true)) "user" else "assistant",
                            content = turn.content
                        )
                    }
                )

                if (cfg.memoryEnabled && !cfg.incognito) {
                    try {
                        val dao = TwoDatabase.getInstance(context).memoryDao()
                        if (!MemoryManager.containsProhibitedData(userText)) {
                            dao.insertMessage(MessageEntity(sessionId = "voice_pipeline", role = "user", text = userText, channel = "voice"))
                            scope.launch {
                                val updatedStyle = StyleAdaptationEngine.observeUserMessage(context, userText)
                                SentimentStateManager.updateStyleProfile(updatedStyle)
                                if (cfg.emotionalMemoryEnabled) {
                                    EmotionalMemoryEngine.observeTurn(context, userText, channel = "voice", assistantReply = finalReply)
                                }
                            }
                        }
                        if (!MemoryManager.containsProhibitedData(finalReply)) {
                            dao.insertMessage(MessageEntity(sessionId = "voice_pipeline", role = "assistant", text = finalReply, channel = "voice"))
                        }
                    } catch (_: Exception) {}
                }

                _state.value = VoiceState.SPEAKING
                _statusText.value = "${cfg.assistantName} speaking..."

                val empathyDirective = SentimentStateManager.empathyDirective.value
                val effectiveRate = EmpathyPacingEngine.computeEffectiveSpeechRate(cfg.speechSpeed, empathyDirective)
                val effectivePitch = EmpathyPacingEngine.computeEffectivePitch(empathyDirective)

                val ttsAudio = if (!geminiKey.isNullOrBlank()) {
                    performGeminiTts(geminiKey, finalReply, cfg.voiceName, empathyDirective.voiceDeliveryNote)
                } else null

                if (ttsAudio != null && ttsAudio.isNotEmpty()) {
                    playPcmInChunks(ttsAudio)
                    audioIO?.awaitPlaybackDrain()
                } else {
                    try {
                        audioIO?.echoGuard?.onPlaybackStart()
                        speakWithAndroidTts(context, finalReply, effectiveRate, effectivePitch)
                    } finally {
                        audioIO?.onPlaybackFinished()
                    }
                }
            } catch (e: Exception) {
                if (activeSessionToken.get() == token) {
                    _statusText.value = "Notice: ${EngineError.sanitize(e.message ?: "Pipeline error")}"
                }
            } finally {
                isPipelineProcessing = false
                resetVadState()
                if (activeSessionToken.get() == token && _isActive.value) {
                    _state.value = if (_isMuted.value) VoiceState.MUTED else VoiceState.LISTENING
                    _statusText.value = if (_isMuted.value) "Microphone muted" else "Listening (Pipeline Mode)..."
                }
            }
        }
    }

    private suspend fun performGeminiStt(key: String, wavBytes: ByteArray): String = withContext(Dispatchers.IO) {
        try {
            val model = ModelManager.resolveModel(ModelManager.Role.GEMINI_TEXT)
            val formattedModel = ModelNormalizer.forGeminiApi(model)
            val b64Audio = Base64.encodeToString(wavBytes, Base64.NO_WRAP)

            val reqJson = JSONObject().apply {
                put("contents", JSONArray().put(JSONObject().apply {
                    put("parts", JSONArray().apply {
                        put(JSONObject().put("text", "Transcribe exactly, in the speaker's language. Return only the transcript. If silence or unintelligible noise, return empty string."))
                        put(JSONObject().put("inlineData", JSONObject().apply {
                            put("mimeType", "audio/wav")
                            put("data", b64Audio)
                        }))
                    })
                }))
            }

            val request = Request.Builder()
                .url("https://generativelanguage.googleapis.com/v1beta/$formattedModel:generateContent")
                .header("x-goog-api-key", key)
                .post(reqJson.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext ""
                val body = response.body?.string() ?: ""
                val respObj = JSONObject(body)
                val candidates = respObj.optJSONArray("candidates") ?: return@withContext ""
                if (candidates.length() == 0) return@withContext ""

                val parts = candidates.getJSONObject(0).getJSONObject("content").optJSONArray("parts") ?: return@withContext ""
                var transcribed = ""
                for (i in 0 until parts.length()) {
                    val part = parts.getJSONObject(i)
                    if (part.has("text") && !part.optBoolean("thought", false)) {
                        transcribed += part.getString("text")
                    }
                }
                return@withContext transcribed.trim()
            }
        } catch (_: Exception) {
            return@withContext ""
        }
    }

    private suspend fun performGroqWhisperStt(key: String, wavBytes: ByteArray): String = withContext(Dispatchers.IO) {
        try {
            val multipart = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("model", "whisper-large-v3")
                .addFormDataPart("response_format", "json")
                .addFormDataPart(
                    "file",
                    "speech.wav",
                    wavBytes.toRequestBody("audio/wav".toMediaType())
                )
                .build()

            val request = Request.Builder()
                .url("https://api.groq.com/openai/v1/audio/transcriptions")
                .header("Authorization", "Bearer $key")
                .post(multipart)
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext ""
                val body = response.body?.string() ?: ""
                JSONObject(body).optString("text", "").trim()
            }
        } catch (_: Exception) {
            ""
        }
    }

    private suspend fun performGeminiTts(
        key: String,
        text: String,
        voiceName: String,
        deliveryNote: String = ""
    ): ByteArray? = withContext(Dispatchers.IO) {
        val styledText = if (deliveryNote.isNotBlank()) {
            "Say the following naturally with a $deliveryNote:\n$text"
        } else {
            text
        }
        val ttsModels = (listOf(ModelManager.getSelectedModel(ModelManager.Role.GEMINI_TTS)) + ModelManager.SEEDS_GEMINI_TTS).distinct()
        for (model in ttsModels) {
            try {
                val formattedModel = ModelNormalizer.forGeminiApi(model)

                val reqJson = JSONObject().apply {
                    put("contents", JSONArray().put(JSONObject().apply {
                        put("parts", JSONArray().put(JSONObject().put("text", styledText)))
                    }))
                    put("generationConfig", JSONObject().apply {
                        put("responseModalities", JSONArray().put("AUDIO"))
                        put("speechConfig", JSONObject().apply {
                            put("voiceConfig", JSONObject().apply {
                                put("prebuiltVoiceConfig", JSONObject().apply {
                                    put("voiceName", voiceName)
                                })
                            })
                        })
                    })
                }

                val request = Request.Builder()
                    .url("https://generativelanguage.googleapis.com/v1beta/$formattedModel:generateContent")
                    .header("x-goog-api-key", key)
                    .post(reqJson.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .build()

                httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) continue
                    val body = response.body?.string() ?: ""
                    val respObj = JSONObject(body)
                    val candidates = respObj.optJSONArray("candidates") ?: continue
                    if (candidates.length() == 0) continue

                    val parts = candidates.getJSONObject(0).getJSONObject("content").optJSONArray("parts") ?: continue
                    for (i in 0 until parts.length()) {
                        val part = parts.getJSONObject(i)
                        if (part.has("inlineData")) {
                            val inline = part.getJSONObject("inlineData")
                            val mime = inline.optString("mimeType", "").lowercase()
                            if (mime.isEmpty() || mime.contains("pcm") || mime.contains("l16") || mime.contains("wav")) {
                                val b64Data = inline.getString("data")
                                ModelManager.setVerifiedModel(ModelManager.Role.GEMINI_TTS, model)
                                return@withContext Base64.decode(b64Data, Base64.NO_WRAP)
                            }
                        }
                    }
                }
            } catch (_: Exception) {
                continue
            }
        }
        return@withContext null
    }

    private suspend fun playPcmInChunks(pcmData: ByteArray) = withContext(Dispatchers.IO) {
        var rawPcm = pcmData
        if (pcmData.size > 44 && pcmData[0] == 'R'.code.toByte() && pcmData[1] == 'I'.code.toByte() && pcmData[2] == 'F'.code.toByte() && pcmData[3] == 'F'.code.toByte()) {
            rawPcm = pcmData.copyOfRange(44, pcmData.size)
        }

        val chunkSize = 4096
        var offset = 0
        while (offset < rawPcm.size && _isActive.value) {
            val len = minOf(chunkSize, rawPcm.size - offset)
            val chunk = rawPcm.copyOfRange(offset, offset + len)
            val rms = audioIO?.playAudioChunk(chunk) ?: 0f
            _liveRms.value = rms
            offset += len
            delay(35L)
        }
    }

    private suspend fun speakWithAndroidTts(
        context: Context,
        text: String,
        speechRate: Float = 1.0f,
        pitch: Float = 1.0f
    ) = withContext(Dispatchers.Main) {
        kotlin.coroutines.suspendCoroutine<Unit> { cont ->
            var ttsRef: android.speech.tts.TextToSpeech? = null
            var completed = false
            fun finishOnce() {
                if (!completed) {
                    completed = true
                    try { ttsRef?.shutdown() } catch (_: Exception) {}
                    cont.resumeWith(Result.success(Unit))
                }
            }
            ttsRef = android.speech.tts.TextToSpeech(context) { status ->
                val engine = ttsRef
                if (status == android.speech.tts.TextToSpeech.SUCCESS && engine != null) {
                    try {
                        engine.language = Locale("hi", "IN")
                    } catch (_: Exception) {
                        engine.language = Locale.getDefault()
                    }
                    try {
                        engine.setSpeechRate(speechRate.coerceIn(0.75f, 1.35f))
                        engine.setPitch(pitch.coerceIn(0.88f, 1.12f))
                    } catch (_: Exception) {}
                    engine.setOnUtteranceProgressListener(object : android.speech.tts.UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {
                            _state.value = VoiceState.SPEAKING
                        }
                        override fun onDone(utteranceId: String?) = finishOnce()
                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) = finishOnce()
                    })
                    val res = engine.speak(text, android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "voice_fallback")
                    if (res == android.speech.tts.TextToSpeech.ERROR) {
                        finishOnce()
                    }
                } else {
                    finishOnce()
                }
            }
        }
    }

    private fun pcmToWav(pcmData: ByteArray, sampleRate: Int = 16000): ByteArray {
        val header = ByteArray(44)
        val totalDataLen = pcmData.size + 36
        val byteRate = sampleRate * 1 * 16 / 8

        header[0] = 'R'.code.toByte()
        header[1] = 'I'.code.toByte()
        header[2] = 'F'.code.toByte()
        header[3] = 'F'.code.toByte()
        header[4] = (totalDataLen and 0xff).toByte()
        header[5] = ((totalDataLen shr 8) and 0xff).toByte()
        header[6] = ((totalDataLen shr 16) and 0xff).toByte()
        header[7] = ((totalDataLen shr 24) and 0xff).toByte()
        header[8] = 'W'.code.toByte()
        header[9] = 'A'.code.toByte()
        header[10] = 'V'.code.toByte()
        header[11] = 'E'.code.toByte()
        header[12] = 'f'.code.toByte()
        header[13] = 'm'.code.toByte()
        header[14] = 't'.code.toByte()
        header[15] = ' '.code.toByte()
        header[16] = 16
        header[17] = 0
        header[18] = 0
        header[19] = 0
        header[20] = 1
        header[21] = 0
        header[22] = 1
        header[23] = 0
        header[24] = (sampleRate and 0xff).toByte()
        header[25] = ((sampleRate shr 8) and 0xff).toByte()
        header[26] = ((sampleRate shr 16) and 0xff).toByte()
        header[27] = ((sampleRate shr 24) and 0xff).toByte()
        header[28] = (byteRate and 0xff).toByte()
        header[29] = ((byteRate shr 8) and 0xff).toByte()
        header[30] = ((byteRate shr 16) and 0xff).toByte()
        header[31] = ((byteRate shr 24) and 0xff).toByte()
        header[32] = 2
        header[33] = 0
        header[34] = 16
        header[35] = 0
        header[36] = 'd'.code.toByte()
        header[37] = 'a'.code.toByte()
        header[38] = 't'.code.toByte()
        header[39] = 'a'.code.toByte()
        header[40] = (pcmData.size and 0xff).toByte()
        header[41] = ((pcmData.size shr 8) and 0xff).toByte()
        header[42] = ((pcmData.size shr 16) and 0xff).toByte()
        header[43] = ((pcmData.size shr 24) and 0xff).toByte()

        return header + pcmData
    }

    private suspend fun stopInternal(context: Context?) {
        activeSessionToken.incrementAndGet()
        setupTimeoutJob?.cancel()
        setupTimeoutJob = null
        sessionMutex.withLock {
            _isActive.value = false
            _isMuted.value = false
            _state.value = VoiceState.IDLE
            _statusText.value = "Tap orb to talk"
            _enginesInUse.value = "Voice: Ready"
            _liveRms.value = 0f
            resumptionHandle = null
            resetVadState()

            audioIO?.stop()
            audioIO = null

            liveClient?.disconnect()
            liveClient = null

            VisionStateManager.clear()
            FaceRecognitionEngine.resetSmoothing()

            context?.let {
                try {
                    val svcIntent = Intent(it, VoiceForegroundService::class.java)
                    it.stopService(svcIntent)
                } catch (_: Exception) {}
            }
        }
    }

    suspend fun stopAndAwait(context: Context? = null) {
        stopInternal(context)
    }

    fun stop(context: Context? = null) {
        scope.launch {
            stopInternal(context)
        }
    }

    fun refreshInstructions() {
        val ctx = appContextRef ?: return
        if (!_isActive.value) return
        scope.launch {
            val wasPipeline = _activeMode.value == VoiceActiveMode.PIPELINE
            stopInternal(null)
            delay(150L)
            start(ctx, forcePipeline = wasPipeline)
        }
    }
}
