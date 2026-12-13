package com.Two.assistant.call

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Base64
import android.util.Log
import androidx.core.content.ContextCompat
import com.Two.assistant.data.KeyVault
import com.Two.assistant.engine.ModelManager
import com.Two.assistant.engine.ModelNormalizer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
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
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt

/**
 * Phase 4 — Smart On-Device Speakerphone AI Voice Loop.
 *
 * Key real-device call reliability fixes:
 * 1. Outputs TTS over USAGE_MEDIA / STREAM_MUSIC (with temporary speaker boost & restore)
 *    instead of STREAM_VOICE_CALL so cellular hardware AEC does not cancel Two's voice from the uplink mic.
 * 2. Listens to caller via Hybrid AudioRecord Adaptive VAD -> Groq Whisper -> Gemini Audio transcription,
 *    with automatic fallback to Android SpeechRecognizer when keys are absent or AudioRecord is muted.
 * 3. Supports waitForCalleeHello mode on fallback non-Default-Dialer outbound calls so Two waits for
 *    the remote party's "Hello" instead of speaking over carrier ringback.
 */
object OnDeviceCallVoiceEngine : LiveCallAiController {
    private const val TAG = "OnDeviceCallVoiceEngine"
    private const val MAX_CONSECUTIVE_SPEECH_ERRORS = 3
    private const val POST_TTS_LISTEN_DELAY_MS = 320L
    private const val TTS_WATCHDOG_TIMEOUT_MS = 18_000L
    private const val SAMPLE_RATE = 16_000
    private const val CHUNK_BYTES = 1024 // 32ms @ 16kHz 16-bit mono

    private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val activeFlag = AtomicBoolean(false)

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var currentSessionId: String? = null

    @Volatile
    private var activeJob: Job? = null

    @Volatile
    private var listenJob: Job? = null

    @Volatile
    private var ttsWatchdogJob: Job? = null

    @Volatile
    private var tts: TextToSpeech? = null

    @Volatile
    private var speechRecognizer: SpeechRecognizer? = null

    @Volatile
    private var ttsReady: Boolean = false

    @Volatile
    private var pendingOpeningLine: String? = null

    @Volatile
    private var turnCount: Int = 0

    @Volatile
    private var silentAttempts: Int = 0

    @Volatile
    private var consecutiveSpeechErrors: Int = 0

    @Volatile
    private var activeUtteranceId: String? = null

    @Volatile
    private var currentDirection: String = CallDirection.IN

    @Volatile
    private var currentIsKnown: Boolean = false

    @Volatile
    private var currentCallerLabel: String = "Caller"

    @Volatile
    private var currentMission: CallMission? = null

    @Volatile
    private var pendingHangupAfterSpeech: Boolean = false

    @Volatile
    private var audioRoutingConfigured: Boolean = false

    @Volatile
    private var savedMusicVolume: Int = -1

    fun isActive(): Boolean = activeFlag.get()

    fun selectPreferredLocale(language: String): Locale {
        val lower = language.lowercase(Locale.ROOT)
        return when {
            lower.contains("english") -> Locale("en", "IN")
            lower.contains("hindi") -> Locale("hi", "IN")
            else -> Locale("hi", "IN")
        }
    }

    fun shouldPromptOnSilence(consecutiveSilentCount: Int): Boolean = consecutiveSilentCount <= 1

    fun shouldRetrySpeechError(errorCode: Int, consecutiveErrorCount: Int): Boolean {
        if (errorCode == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) return false
        return consecutiveErrorCount <= MAX_CONSECUTIVE_SPEECH_ERRORS
    }

    fun calculatePcmRms(buffer: ByteArray, length: Int): Float {
        if (length < 2) return 0f
        var sum = 0.0
        var samples = 0
        var i = 0
        while (i < length - 1) {
            val sample = (buffer[i].toInt() and 0xFF) or (buffer[i + 1].toInt() shl 8)
            val normalized = sample.toShort() / 32768.0
            sum += normalized * normalized
            samples++
            i += 2
        }
        return if (samples > 0) sqrt(sum / samples).toFloat() else 0f
    }

    fun buildWavBytes(pcmData: ByteArray, sampleRate: Int = SAMPLE_RATE): ByteArray {
        val header = ByteArray(44)
        val totalDataLen = pcmData.size + 36
        val byteRate = sampleRate * 2 // 16-bit mono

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

    override fun onCallConnectedForAi(context: Context, state: LiveCallUiState) {
        stopInternal()

        val ctx = context.applicationContext
        appContext = ctx
        currentSessionId = state.sessionId
        currentDirection = state.direction
        currentIsKnown = state.isKnownContact
        currentCallerLabel = state.displayTitle
        currentMission = state.mission
        turnCount = 0
        silentAttempts = 0
        consecutiveSpeechErrors = 0
        pendingHangupAfterSpeech = false
        ttsReady = false
        pendingOpeningLine = null

        // Ensure WakeService / Gemini VoiceSessionManager are completely stopped
        TwoCallStateManager.stopConflictingVoiceCapture(ctx)

        val hasMic = ContextCompat.checkSelfPermission(
            ctx,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasMic) {
            TwoCallStateManager.appendTurn(
                speaker = CallSpeaker.SYSTEM,
                text = "Microphone permission missing for Speakerphone AI. Tap Take Over Call or grant Microphone in Setup.",
                intentTag = "MIC_REQUIRED"
            )
            TwoCallStateManager.updateAiActivity(
                speaking = false,
                listening = false,
                intentBadge = "Mic Permission Needed"
            )
            return
        }

        activeFlag.set(true)
        configureSpeakerphoneAudio(ctx)

        val settings = CallAssistantConfig.getFastSnapshot(ctx)
        val openingLine = CallConversationBrain.buildOpeningGreeting(
            mission = state.mission,
            settings = settings,
            callerNameOrNumber = state.displayTitle,
            isKnownContact = state.isKnownContact,
            direction = state.direction
        )

        mainHandler.post {
            if (!activeFlag.get() || currentSessionId != state.sessionId) return@post
            initTtsEngine(
                ctx = ctx,
                sessionId = state.sessionId,
                language = settings.language,
                openingLine = openingLine,
                waitForHelloFirst = state.waitForCalleeHello
            )
        }
    }

    override fun onBossTookOverCall() {
        stopInternal()
    }

    override fun onCallDisconnected(finalState: LiveCallUiState) {
        stopInternal()
    }

    @Suppress("DEPRECATION")
    private fun configureSpeakerphoneAudio(ctx: Context) {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        runCatching {
            // Only override communication device directly when TwoInCallService is NOT managing Telecom audio
            if (!TwoCallStateManager.isInCallServiceAttached()) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val speaker = am.availableCommunicationDevices.firstOrNull {
                        it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                    }
                    if (speaker != null) {
                        am.setCommunicationDevice(speaker)
                    } else {
                        am.isSpeakerphoneOn = true
                    }
                } else {
                    am.isSpeakerphoneOn = true
                }
            }

            // Boost STREAM_MUSIC so Two's USAGE_MEDIA TTS plays loudly out the loudspeaker
            val maxMusic = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            if (maxMusic > 0) {
                val curMusic = am.getStreamVolume(AudioManager.STREAM_MUSIC)
                if (savedMusicVolume < 0) savedMusicVolume = curMusic
                val targetMusic = (maxMusic * 0.90f).toInt().coerceAtLeast(1)
                if (curMusic < targetMusic) {
                    am.setStreamVolume(AudioManager.STREAM_MUSIC, targetMusic, 0)
                }
            }

            // Also ensure cellular call downlink is audible to the local mic & owner
            val maxCall = am.getStreamMaxVolume(AudioManager.STREAM_VOICE_CALL)
            val curCall = am.getStreamVolume(AudioManager.STREAM_VOICE_CALL)
            if (maxCall > 0 && curCall < (maxCall * 0.70f).toInt()) {
                am.setStreamVolume(AudioManager.STREAM_VOICE_CALL, (maxCall * 0.85f).toInt().coerceAtLeast(1), 0)
            }
            audioRoutingConfigured = true
        }.onFailure { err ->
            Log.w(TAG, "Speakerphone routing warning: ${err.message}")
        }
    }

    @Suppress("DEPRECATION")
    private fun restoreAudioRouting(ctx: Context?) {
        val am = ctx?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        if (am != null && savedMusicVolume >= 0) {
            runCatching { am.setStreamVolume(AudioManager.STREAM_MUSIC, savedMusicVolume, 0) }
        }
        savedMusicVolume = -1

        if (!audioRoutingConfigured || am == null) return
        audioRoutingConfigured = false
        if (!TwoCallStateManager.isInCallServiceAttached()) {
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    am.clearCommunicationDevice()
                }
                am.isSpeakerphoneOn = false
            }
        }
    }

    private fun initTtsEngine(
        ctx: Context,
        sessionId: String,
        language: String,
        openingLine: String,
        waitForHelloFirst: Boolean
    ) {
        pendingOpeningLine = openingLine
        var engine: TextToSpeech? = null
        engine = TextToSpeech(ctx) { status ->
            if (!activeFlag.get() || currentSessionId != sessionId) {
                runCatching { engine?.shutdown() }
                return@TextToSpeech
            }
            if (status != TextToSpeech.SUCCESS) {
                Log.w(TAG, "TextToSpeech init failed ($status)")
                TwoCallStateManager.appendTurn(
                    speaker = CallSpeaker.SYSTEM,
                    text = "Voice engine unavailable on device. Please Take Over Call.",
                    intentTag = "TTS_ERROR"
                )
                stopInternal()
                return@TextToSpeech
            }

            // CRITICAL FIX: USAGE_MEDIA bypasses cellular modem AEC suppression on uplink mic!
            runCatching {
                engine?.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
            }
            val preferred = selectPreferredLocale(language)
            var langResult = engine?.setLanguage(preferred) ?: TextToSpeech.LANG_NOT_SUPPORTED
            if (langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) {
                langResult = engine?.setLanguage(Locale("en", "IN")) ?: TextToSpeech.LANG_NOT_SUPPORTED
            }
            if (langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) {
                engine?.setLanguage(Locale.US)
            }
            engine?.setSpeechRate(0.98f)
            engine?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    TwoCallStateManager.updateAiActivity(speaking = true, listening = false)
                }

                override fun onDone(utteranceId: String?) {
                    if (utteranceId == null || utteranceId == activeUtteranceId) {
                        onTtsUtteranceFinished(sessionId)
                    }
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    if (utteranceId == null || utteranceId == activeUtteranceId) {
                        onTtsUtteranceFinished(sessionId)
                    }
                }

                override fun onError(utteranceId: String?, errorCode: Int) {
                    if (utteranceId == null || utteranceId == activeUtteranceId) {
                        onTtsUtteranceFinished(sessionId)
                    }
                }
            })

            ttsReady = true
            if (waitForHelloFirst) {
                TwoCallStateManager.updateAiActivity(speaking = false, listening = true)
                TwoCallStateManager.appendTurn(
                    speaker = CallSpeaker.SYSTEM,
                    text = "Listening for caller to pick up & say Hello (auto-starts in 9s or tap Start AI Speaking Now)...",
                    intentTag = "WAIT_HELLO"
                )
                startListeningLoop(sessionId, waitForHelloMode = true, greetingToSpeak = openingLine)
            } else {
                pendingOpeningLine = null
                speakLine(openingLine, hangUpAfter = false)
            }
        }
        tts = engine
    }

    private fun speakLine(text: String, hangUpAfter: Boolean) {
        if (!activeFlag.get()) return
        val engine = tts ?: return
        val sessionId = currentSessionId
        val ctx = appContext
        if (ctx != null) {
            configureSpeakerphoneAudio(ctx)
        }
        // Cancel any active listener before AI speaks to prevent self-echo capture
        listenJob?.cancel()
        listenJob = null
        mainHandler.post { destroyRecognizerOnMain() }

        pendingHangupAfterSpeech = hangUpAfter
        TwoCallStateManager.appendTurn(
            speaker = CallSpeaker.TWO,
            text = text,
            intentTag = if (currentMission != null) "MISSION" else "SCREENING"
        )
        TwoCallStateManager.updateAiActivity(speaking = true, listening = false)
        val utteranceId = "two_utt_${UUID.randomUUID().toString().take(8)}"
        activeUtteranceId = utteranceId

        ttsWatchdogJob?.cancel()
        ttsWatchdogJob = engineScope.launch {
            delay(TTS_WATCHDOG_TIMEOUT_MS)
            if (activeFlag.get() && currentSessionId == sessionId && activeUtteranceId == utteranceId) {
                Log.w(TAG, "TTS utterance watchdog triggered for $utteranceId")
                onTtsUtteranceFinished(sessionId)
            }
        }

        val params = Bundle().apply {
            putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_MUSIC)
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f)
        }
        runCatching {
            val res = engine.speak(text, TextToSpeech.QUEUE_FLUSH, params, utteranceId)
            if (res == TextToSpeech.ERROR) {
                onTtsUtteranceFinished(sessionId)
            }
        }.onFailure { err ->
            Log.w(TAG, "TTS speak error: ${err.message}")
            onTtsUtteranceFinished(sessionId)
        }
    }

    private fun onTtsUtteranceFinished(sessionId: String?) {
        if (!activeFlag.get() || sessionId != currentSessionId) return
        ttsWatchdogJob?.cancel()
        ttsWatchdogJob = null
        activeUtteranceId = null
        TwoCallStateManager.updateAiActivity(speaking = false)

        if (pendingHangupAfterSpeech) {
            engineScope.launch {
                delay(750L)
                if (activeFlag.get() && currentSessionId == sessionId) {
                    TwoCallStateManager.rejectOrHangupCall(appContext)
                }
            }
            return
        }

        engineScope.launch {
            delay(POST_TTS_LISTEN_DELAY_MS)
            if (activeFlag.get() && currentSessionId == sessionId) {
                startListeningLoop(sessionId, waitForHelloMode = false, greetingToSpeak = null)
            }
        }
    }

    private fun startListeningLoop(
        sessionId: String?,
        waitForHelloMode: Boolean,
        greetingToSpeak: String?
    ) {
        val ctx = appContext ?: return
        if (!activeFlag.get() || sessionId != currentSessionId) return

        listenJob?.cancel()
        listenJob = engineScope.launch {
            val hasCloudStt = !KeyVault.get(KeyVault.SLOT_GROQ).isNullOrBlank() ||
                !KeyVault.get(KeyVault.SLOT_GEMINI).isNullOrBlank()

            if (hasCloudStt) {
                val maxWaitMs = if (waitForHelloMode) 9_000L else 8_500L
                val result = captureCallerSpeechWithVad(ctx, sessionId, maxWaitMs)
                if (!activeFlag.get() || currentSessionId != sessionId) return@launch

                when (result) {
                    is VadListenResult.Captured -> {
                        val settings = CallAssistantConfig.getFastSnapshot(ctx)
                        val transcript = transcribeHybrid(result.wavBytes, settings.language)
                        if (!activeFlag.get() || currentSessionId != sessionId) return@launch

                        if (waitForHelloMode) {
                            val line = greetingToSpeak ?: pendingOpeningLine
                            pendingOpeningLine = null
                            if (!line.isNullOrBlank()) {
                                mainHandler.post {
                                    if (activeFlag.get() && currentSessionId == sessionId) {
                                        if (transcript.isNotBlank() && !isJustGreetingWord(transcript)) {
                                            TwoCallStateManager.appendTurn(speaker = CallSpeaker.CALLER, text = transcript)
                                        }
                                        speakLine(line, hangUpAfter = false)
                                    }
                                }
                                return@launch
                            }
                        }

                        if (transcript.isBlank()) {
                            handleSilenceTimeout(ctx, sessionId)
                        } else {
                            silentAttempts = 0
                            consecutiveSpeechErrors = 0
                            handleCallerTurn(ctx, sessionId, transcript)
                        }
                        return@launch
                    }

                    is VadListenResult.TimedOutSilence -> {
                        if (waitForHelloMode) {
                            val line = greetingToSpeak ?: pendingOpeningLine
                            pendingOpeningLine = null
                            if (!line.isNullOrBlank()) {
                                mainHandler.post {
                                    if (activeFlag.get() && currentSessionId == sessionId) {
                                        speakLine(line, hangUpAfter = false)
                                    }
                                }
                                return@launch
                            }
                        }
                        handleSilenceTimeout(ctx, sessionId)
                        return@launch
                    }

                    is VadListenResult.MicUnavailable -> {
                        // Fall through cleanly to Android SpeechRecognizer fallback
                        Log.w(TAG, "AudioRecord VAD unavailable (${result.reason}), falling back to SpeechRecognizer")
                    }
                }
            }

            // Fallback: Android built-in SpeechRecognizer
            mainHandler.post {
                if (activeFlag.get() && currentSessionId == sessionId) {
                    startSpeechRecognizerInternal(sessionId, waitForHelloMode, greetingToSpeak)
                }
            }
        }
    }

    private sealed class VadListenResult {
        data class Captured(val wavBytes: ByteArray) : VadListenResult()
        object TimedOutSilence : VadListenResult()
        data class MicUnavailable(val reason: String) : VadListenResult()
    }

    @SuppressLint("MissingPermission")
    private suspend fun captureCallerSpeechWithVad(
        ctx: Context,
        sessionId: String?,
        maxWaitMs: Long
    ): VadListenResult = withContext(Dispatchers.IO) {
        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuf <= 0) return@withContext VadListenResult.MicUnavailable("Bad minBufferSize")
        val bufferSize = maxOf(minBuf * 2, 4096)

        // Prefer MIC during active cellular call so OEM noise-gate doesn't suppress speakerphone downlink
        var recorder = createAudioRecord(MediaRecorder.AudioSource.MIC, bufferSize)
        var usingPrimaryMic = true
        if (recorder?.state != AudioRecord.STATE_INITIALIZED) {
            runCatching { recorder?.release() }
            recorder = createAudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, bufferSize)
            usingPrimaryMic = false
        }
        if (recorder == null || recorder.state != AudioRecord.STATE_INITIALIZED) {
            runCatching { recorder?.release() }
            return@withContext VadListenResult.MicUnavailable("AudioRecord init failed")
        }

        val pcmOut = ByteArrayOutputStream()
        val buf = ByteArray(CHUNK_BYTES)
        try {
            recorder.startRecording()
            TwoCallStateManager.updateAiActivity(speaking = false, listening = true)

            val startMs = System.currentTimeMillis()
            var noiseSamples = 0
            var noiseSum = 0.0
            var zeroFrames = 0
            var peakRmsSeen = 0f
            var isSpeechActive = false
            var speechFrames = 0
            var speechStartMs = 0L
            var silenceStartMs = 0L

            while (isActive && activeFlag.get() && currentSessionId == sessionId) {
                val read = recorder?.read(buf, 0, buf.size) ?: -1
                if (read <= 0) {
                    delay(20L)
                    continue
                }
                val rms = calculatePcmRms(buf, read)
                if (rms > peakRmsSeen) peakRmsSeen = rms
                val now = System.currentTimeMillis()

                if (rms == 0f) {
                    zeroFrames++
                    if (zeroFrames >= 20 && usingPrimaryMic) {
                        usingPrimaryMic = false
                        zeroFrames = 0
                        runCatching { recorder?.stop(); recorder?.release() }
                        val altRec = createAudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, bufferSize)
                        recorder = altRec
                        if (altRec == null || altRec.state != AudioRecord.STATE_INITIALIZED) {
                            runCatching { altRec?.release() }
                            return@withContext VadListenResult.MicUnavailable("Fallback AudioSource init failed")
                        }
                        altRec.startRecording()
                        continue
                    } else if (zeroFrames >= 40) {
                        return@withContext VadListenResult.MicUnavailable("Phone OS silenced app microphone during call")
                    }
                } else {
                    zeroFrames = 0
                }

                // If Android blocks app mic capture during cellular call with tiny noise (<0.0004) for >2s, bail cleanly
                if (now - startMs >= 2_000L && peakRmsSeen < 0.0004f && !isSpeechActive) {
                    return@withContext VadListenResult.MicUnavailable("App mic attenuated during cellular call (Hardware AEC)")
                }

                // Calibrate room/call noise over first ~160ms
                if (now - startMs < 160L && !isSpeechActive) {
                    noiseSum += rms
                    noiseSamples++
                    continue
                }

                val rawFloor = if (noiseSamples > 0) (noiseSum / noiseSamples).toFloat() else 0.003f
                val cappedFloor = rawFloor.coerceAtMost(0.014f)
                val threshold = maxOf(0.0045f, cappedFloor * 1.75f)

                if (rms >= threshold) {
                    speechFrames++
                    silenceStartMs = 0L
                    if (!isSpeechActive && speechFrames >= 2) {
                        isSpeechActive = true
                        speechStartMs = now
                    }
                    if (isSpeechActive) {
                        pcmOut.write(buf, 0, read)
                    }
                } else {
                    if (!isSpeechActive) {
                        speechFrames = 0
                        if (noiseSamples > 0) {
                            noiseSum = noiseSum * 0.90 + rms * 0.10
                        }
                        if (now - startMs >= maxWaitMs) {
                            return@withContext VadListenResult.TimedOutSilence
                        }
                    } else {
                        pcmOut.write(buf, 0, read)
                        if (silenceStartMs == 0L) silenceStartMs = now
                        val trailingSilence = now - silenceStartMs
                        val speechDur = now - speechStartMs
                        if (trailingSilence >= 900L && speechDur >= 220L) {
                            break
                        }
                    }
                }

                if (isSpeechActive && now - speechStartMs >= 10_500L) {
                    break
                }
            }

            val captured = pcmOut.toByteArray()
            return@withContext if (captured.size >= 3_200) {
                VadListenResult.Captured(buildWavBytes(captured, SAMPLE_RATE))
            } else {
                VadListenResult.TimedOutSilence
            }
        } catch (t: Throwable) {
            VadListenResult.MicUnavailable(t.message ?: "AudioRecord exception")
        } finally {
            TwoCallStateManager.updateAiActivity(listening = false)
            runCatching {
                recorder?.stop()
                recorder?.release()
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun createAudioRecord(source: Int, bufferSize: Int): AudioRecord? {
        return runCatching {
            AudioRecord(
                source,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferSize
            )
        }.getOrNull()
    }

    private suspend fun transcribeHybrid(wavBytes: ByteArray, language: String): String = withContext(Dispatchers.IO) {
        val groqKey = KeyVault.get(KeyVault.SLOT_GROQ)?.trim().orEmpty()
        if (groqKey.isNotBlank()) {
            val groqText = transcribeWithGroqWhisper(groqKey, wavBytes, language)
            if (groqText.isNotBlank() && !isWhisperHallucination(groqText)) {
                return@withContext groqText
            }
        }
        val geminiKey = KeyVault.get(KeyVault.SLOT_GEMINI)?.trim().orEmpty()
        if (geminiKey.isNotBlank()) {
            val geminiText = transcribeWithGeminiAudio(geminiKey, wavBytes)
            if (geminiText.isNotBlank() && !isWhisperHallucination(geminiText)) {
                return@withContext geminiText
            }
        }
        ""
    }

    private fun transcribeWithGroqWhisper(key: String, wavBytes: ByteArray, language: String): String {
        return runCatching {
            val hintPrompt = "Phone call in ${language.ifBlank { "Hinglish, Hindi and English" }}. Caller speaking naturally."
            val multipart = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("model", "whisper-large-v3")
                .addFormDataPart("prompt", hintPrompt)
                .addFormDataPart("response_format", "json")
                .addFormDataPart("file", "caller.wav", wavBytes.toRequestBody("audio/wav".toMediaType()))
                .build()

            val request = Request.Builder()
                .url("https://api.groq.com/openai/v1/audio/transcriptions")
                .header("Authorization", "Bearer $key")
                .post(multipart)
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return ""
                val body = response.body?.string().orEmpty()
                JSONObject(body).optString("text", "").trim()
            }
        }.getOrDefault("")
    }

    private suspend fun transcribeWithGeminiAudio(key: String, wavBytes: ByteArray): String {
        val model = ModelNormalizer.forGeminiApi(ModelManager.resolveModel(ModelManager.Role.GEMINI_TEXT))
        return runCatching {
            val b64 = Base64.encodeToString(wavBytes, Base64.NO_WRAP)
            val payload = JSONObject().apply {
                put("contents", JSONArray().put(JSONObject().apply {
                    put("parts", JSONArray().apply {
                        put(JSONObject().put("text", "Transcribe exactly what the phone caller said in Hindi/Hinglish/English. Output ONLY the spoken words. If silence or unclear noise, output empty string."))
                        put(JSONObject().put("inlineData", JSONObject().apply {
                            put("mimeType", "audio/wav")
                            put("data", b64)
                        }))
                    })
                }))
            }
            val request = Request.Builder()
                .url("https://generativelanguage.googleapis.com/v1beta/$model:generateContent")
                .header("x-goog-api-key", key)
                .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return ""
                val body = response.body?.string().orEmpty()
                val candidates = JSONObject(body).optJSONArray("candidates") ?: return ""
                if (candidates.length() == 0) return ""
                val parts = candidates.getJSONObject(0).getJSONObject("content").optJSONArray("parts") ?: return ""
                buildString {
                    for (i in 0 until parts.length()) {
                        val p = parts.getJSONObject(i)
                        if (p.has("text") && !p.optBoolean("thought", false)) {
                            append(p.getString("text"))
                        }
                    }
                }.trim()
            }
        }.getOrDefault("")
    }

    private fun isWhisperHallucination(text: String): Boolean {
        val clean = text.trim().lowercase(Locale.ROOT).trimEnd('.', '!', '?')
        return clean in setOf(
            "thank you", "thanks for watching", "you", "bye", "subtitles by",
            "transcribe", "silence", "...", "♪", "music"
        ) || clean.length <= 1
    }

    private fun isJustGreetingWord(text: String): Boolean {
        val clean = text.trim().lowercase(Locale.ROOT).trimEnd('.', '!', '?')
        return clean in setOf("hello", "helo", "haan", "han", "haanji", "hanji", "yes", "ji", "namaste", "hi", "hey")
    }

    private fun handleSilenceTimeout(ctx: Context, sessionId: String?) {
        if (!activeFlag.get() || currentSessionId != sessionId) return
        silentAttempts += 1
        mainHandler.post {
            if (!activeFlag.get() || currentSessionId != sessionId) return@post
            if (shouldPromptOnSilence(silentAttempts)) {
                speakLine("Hello? Kya aap meri aawaz sun pa rahe hain?", hangUpAfter = false)
            } else {
                val boss = CallAssistantConfig.getFastSnapshot(ctx).bossName.ifBlank { "Boss" }
                speakLine("Lagta hai aawaz clear nahi aa rahi hai, main $boss ko bata dunga. Dhanyavaad!", hangUpAfter = true)
            }
        }
    }

    private fun startSpeechRecognizerInternal(
        sessionId: String?,
        waitForHelloMode: Boolean,
        greetingToSpeak: String?
    ) {
        val ctx = appContext ?: return
        if (!activeFlag.get() || sessionId != currentSessionId) return

        destroyRecognizerOnMain()

        if (!SpeechRecognizer.isRecognitionAvailable(ctx)) {
            if (waitForHelloMode) {
                val line = greetingToSpeak ?: pendingOpeningLine
                pendingOpeningLine = null
                if (!line.isNullOrBlank()) {
                    speakLine(line, hangUpAfter = false)
                    return
                }
            }
            TwoCallStateManager.appendTurn(
                speaker = CallSpeaker.SYSTEM,
                text = "Speech recognition unavailable and no AI key configured for Whisper STT. Tap Take Over Call.",
                intentTag = "STT_UNAVAILABLE"
            )
            TwoCallStateManager.updateAiActivity(listening = false)
            return
        }

        val recognizer = SpeechRecognizer.createSpeechRecognizer(ctx)
        speechRecognizer = recognizer

        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                if (activeFlag.get() && currentSessionId == sessionId) {
                    consecutiveSpeechErrors = 0
                    TwoCallStateManager.updateAiActivity(speaking = false, listening = true)
                }
            }

            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}

            override fun onEndOfSpeech() {
                TwoCallStateManager.updateAiActivity(listening = false)
            }

            override fun onError(error: Int) {
                if (!activeFlag.get() || currentSessionId != sessionId) return
                TwoCallStateManager.updateAiActivity(listening = false)

                if (waitForHelloMode) {
                    val line = greetingToSpeak ?: pendingOpeningLine
                    pendingOpeningLine = null
                    if (!line.isNullOrBlank()) {
                        speakLine(line, hangUpAfter = false)
                        return
                    }
                }

                if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                    handleSilenceTimeout(ctx, sessionId)
                    return
                }

                consecutiveSpeechErrors += 1
                if (!shouldRetrySpeechError(error, consecutiveSpeechErrors)) {
                    val reason = if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                        "Microphone permission denied for Speech Recognition."
                    } else {
                        "Phone OS/Hardware AEC blocked in-call audio capture (code=$error). Connect Free Voice Bridge in Call Assistant -> Setup for 100% clear two-way audio, or tap Take Over Call."
                    }
                    TwoCallStateManager.appendTurn(
                        speaker = CallSpeaker.SYSTEM,
                        text = reason,
                        intentTag = "CALL_AUDIO_BLOCKED"
                    )
                    TwoCallStateManager.updateAiActivity(
                        speaking = false,
                        listening = false,
                        intentBadge = "AEC Blocked Local Mic"
                    )
                    return
                }

                val backoffMs = 650L * consecutiveSpeechErrors
                engineScope.launch {
                    delay(backoffMs)
                    if (activeFlag.get() && currentSessionId == sessionId) {
                        mainHandler.post { startSpeechRecognizerInternal(sessionId, false, null) }
                    }
                }
            }

            override fun onResults(results: Bundle?) {
                if (!activeFlag.get() || currentSessionId != sessionId) return
                TwoCallStateManager.updateAiActivity(listening = false)
                val heard = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    ?.trim()
                    .orEmpty()

                if (waitForHelloMode) {
                    val line = greetingToSpeak ?: pendingOpeningLine
                    pendingOpeningLine = null
                    if (!line.isNullOrBlank()) {
                        if (heard.isNotBlank() && !isJustGreetingWord(heard)) {
                            TwoCallStateManager.appendTurn(speaker = CallSpeaker.CALLER, text = heard)
                        }
                        speakLine(line, hangUpAfter = false)
                        return
                    }
                }

                if (heard.isBlank()) {
                    onError(SpeechRecognizer.ERROR_NO_MATCH)
                    return
                }
                silentAttempts = 0
                consecutiveSpeechErrors = 0
                handleCallerTurn(ctx, sessionId, heard)
            }

            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })

        val settings = CallAssistantConfig.getFastSnapshot(ctx)
        val localeTag = selectPreferredLocale(settings.language).toLanguageTag()
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, localeTag)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
        }
        runCatching {
            recognizer.startListening(intent)
        }.onFailure { err ->
            Log.w(TAG, "SpeechRecognizer start error: ${err.message}")
            consecutiveSpeechErrors += 1
        }
    }

    private fun handleCallerTurn(ctx: Context, sessionId: String?, callerSpeech: String) {
        if (!activeFlag.get() || sessionId != currentSessionId) return
        TwoCallStateManager.appendTurn(speaker = CallSpeaker.CALLER, text = callerSpeech)
        turnCount += 1

        activeJob?.cancel()
        activeJob = engineScope.launch {
            val settings = CallAssistantConfig.getSettings(ctx)
            val history = TwoCallStateManager.liveCall.value?.turns.orEmpty()
            val decision = CallConversationBrain.generateNextTurn(
                callerSpeech = callerSpeech,
                history = history,
                mission = currentMission,
                settings = settings,
                callerLabel = currentCallerLabel,
                isKnownContact = currentIsKnown,
                direction = currentDirection,
                turnCount = turnCount
            )
            if (!activeFlag.get() || currentSessionId != sessionId) return@launch

            if (decision.isSpam) {
                TwoCallStateManager.markLiveCallerSpamAndHangup(ctx, decision.callerIntent)
                stopInternal()
                return@launch
            }

            if (decision.urgency == CallUrgency.URGENT) {
                TwoCallStateManager.escalateUrgentCall(ctx, callerSpeech)
            } else {
                TwoCallStateManager.updateAiActivity(
                    intentBadge = decision.callerIntent,
                    urgency = decision.urgency
                )
            }

            if (!decision.extractedOutcome.isNullOrBlank()) {
                TwoCallStateManager.appendTurn(
                    speaker = CallSpeaker.SYSTEM,
                    text = "Captured outcome: ${decision.extractedOutcome}",
                    intentTag = if (decision.missionComplete) "MISSION_DONE" else "NOTE"
                )
            }

            mainHandler.post {
                if (activeFlag.get() && currentSessionId == sessionId) {
                    speakLine(decision.replyText, hangUpAfter = decision.shouldHangUp)
                }
            }
        }
    }

    private fun destroyRecognizerOnMain() {
        runCatching {
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        }
        speechRecognizer = null
    }

    private fun stopInternal() {
        activeFlag.set(false)
        currentSessionId = null
        activeUtteranceId = null
        pendingOpeningLine = null
        ttsReady = false
        pendingHangupAfterSpeech = false
        consecutiveSpeechErrors = 0
        ttsWatchdogJob?.cancel()
        ttsWatchdogJob = null
        listenJob?.cancel()
        listenJob = null
        activeJob?.cancel()
        activeJob = null
        restoreAudioRouting(appContext)
        mainHandler.post {
            destroyRecognizerOnMain()
            runCatching {
                tts?.stop()
                tts?.shutdown()
            }
            tts = null
        }
        TwoCallStateManager.updateAiActivity(speaking = false, listening = false)
    }
}
