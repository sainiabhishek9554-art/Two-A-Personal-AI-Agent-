package com.Two.assistant.voice

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt

class LiveAudioIO(
    private val context: Context,
    val echoGuard: EchoGuard = EchoGuard(),
    private val loudMode: Boolean = false,
    private val loudnessGainMb: Int = 800,
    private val onChunkRecorded: (ByteArray, Float) -> Unit = { _, _ -> }
) {
    companion object {
        const val SAMPLE_RATE_IN = 16000
        const val SAMPLE_RATE_OUT = 24000
        const val CHUNK_SIZE = 1024 // 32ms of 16kHz mono PCM16 (recommended 20-40ms for Gemini Live)
    }

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private var previousAudioMode: Int = AudioManager.MODE_NORMAL
    private var previousSpeakerOn: Boolean = false
    private var audioFocusRequest: AudioFocusRequest? = null

    private var audioRecord: AudioRecord? = null
    private var audioTrack: AudioTrack? = null
    private var loudnessEnhancer: LoudnessEnhancer? = null
    private var recordingJob: Job? = null
    private var playbackJob: Job? = null
    private val playbackChannel = Channel<ByteArray>(Channel.UNLIMITED)
    private val isRunning = AtomicBoolean(false)

    private var aec: AcousticEchoCanceler? = null
    private var agc: AutomaticGainControl? = null
    private var ns: NoiseSuppressor? = null
    private val queuedPlaybackBytes = java.util.concurrent.atomic.AtomicLong(0L)
    @Volatile
    private var playbackDrainCallback: (() -> Unit)? = null
    @Volatile
    private var turnAudioCompleteFlag = false

    val isUsingHardwareAec: Boolean
        get() = try {
            aec?.enabled == true
        } catch (_: Exception) {
            false
        }

    private fun isHeadsetOrBluetoothConnected(): Boolean {
        val am = audioManager ?: return false
        val devices = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        return devices.any {
            it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                it.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && it.type == AudioDeviceInfo.TYPE_BLE_HEADSET)
        }
    }

    private fun configureAudioRoutingAndFocus() {
        val am = audioManager ?: return
        try {
            previousAudioMode = am.mode
            @Suppress("DEPRECATION")
            previousSpeakerOn = am.isSpeakerphoneOn

            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()

            val focusReq = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
                .setAudioAttributes(attrs)
                .setAcceptsDelayedFocusGain(false)
                .build()
            audioFocusRequest = focusReq
            am.requestAudioFocus(focusReq)

            am.mode = AudioManager.MODE_IN_COMMUNICATION
            val hasExternalHeadset = isHeadsetOrBluetoothConnected()

            if (!hasExternalHeadset) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val speaker = am.availableCommunicationDevices.firstOrNull {
                        it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                    }
                    if (speaker != null) {
                        am.setCommunicationDevice(speaker)
                    }
                } else {
                    @Suppress("DEPRECATION")
                    am.isSpeakerphoneOn = true
                }
            }
        } catch (_: Exception) {}
    }

    private fun restoreAudioRoutingAndFocus() {
        val am = audioManager ?: return
        try {
            val callOngoing = com.Two.assistant.call.TwoCallStateManager.hasOngoingCall() ||
                am.mode == AudioManager.MODE_IN_CALL
            if (!callOngoing) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    am.clearCommunicationDevice()
                } else {
                    @Suppress("DEPRECATION")
                    am.isSpeakerphoneOn = previousSpeakerOn
                }
                am.mode = previousAudioMode
            }
            audioFocusRequest?.let { am.abandonAudioFocusRequest(it) }
            audioFocusRequest = null
        } catch (_: Exception) {}
    }

    @SuppressLint("MissingPermission")
    private fun createAudioRecord(source: Int, bufferSize: Int): AudioRecord {
        return AudioRecord(
            source,
            SAMPLE_RATE_IN,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            bufferSize
        )
    }

    @SuppressLint("MissingPermission")
    private fun attachAudioEffects(sessionId: Int) {
        releaseAudioEffects()
        if (sessionId == 0) return
        try {
            if (AcousticEchoCanceler.isAvailable()) {
                aec = AcousticEchoCanceler.create(sessionId)?.apply { enabled = true }
            }
            if (NoiseSuppressor.isAvailable()) {
                ns = NoiseSuppressor.create(sessionId)?.apply { enabled = true }
            }
            if (AutomaticGainControl.isAvailable()) {
                agc = AutomaticGainControl.create(sessionId)?.apply { enabled = true }
            }
        } catch (_: Exception) {}
    }

    private fun releaseAudioEffects() {
        try { aec?.release() } catch (_: Exception) {}
        try { ns?.release() } catch (_: Exception) {}
        try { agc?.release() } catch (_: Exception) {}
        aec = null
        ns = null
        agc = null
    }

    @SuppressLint("MissingPermission")
    fun startRecording(existingRecord: AudioRecord? = null) {
        if (isRunning.getAndSet(true)) return

        configureAudioRoutingAndFocus()

        val bufferSize = maxOf(
            AudioRecord.getMinBufferSize(
                SAMPLE_RATE_IN,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ) * 2,
            4096
        )

        var usingVoiceComm = existingRecord == null
        var recorder = existingRecord ?: createAudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, bufferSize)
        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            try { recorder.release() } catch (_: Exception) {}
            usingVoiceComm = false
            recorder = createAudioRecord(MediaRecorder.AudioSource.MIC, bufferSize)
        }
        audioRecord = recorder
        attachAudioEffects(recorder.audioSessionId)

        try {
            if (audioRecord?.state == AudioRecord.STATE_INITIALIZED) {
                audioRecord?.startRecording()
            }
        } catch (_: Exception) {}

        initPlayback()
        startPlaybackConsumer()

        recordingJob = CoroutineScope(Dispatchers.IO).launch {
            val buffer = ByteArray(CHUNK_SIZE)
            var zeroFrameStreak = 0

            while (isActive && isRunning.get()) {
                val read = try {
                    audioRecord?.read(buffer, 0, buffer.size) ?: -1
                } catch (_: Exception) {
                    -1
                }

                if (read > 0) {
                    val rms = calculateRms(buffer, read)
                    if (rms == 0f && usingVoiceComm) {
                        zeroFrameStreak++
                        // On devices/emulators where VOICE_COMMUNICATION delivers dead zero frames,
                        // seamlessly switch to AudioSource.MIC so user speech is captured.
                        if (zeroFrameStreak >= 45) {
                            usingVoiceComm = false
                            zeroFrameStreak = 0
                            try {
                                audioRecord?.stop()
                                audioRecord?.release()
                            } catch (_: Exception) {}
                            val micRec = createAudioRecord(MediaRecorder.AudioSource.MIC, bufferSize)
                            audioRecord = micRec
                            attachAudioEffects(micRec.audioSessionId)
                            try {
                                if (micRec.state == AudioRecord.STATE_INITIALIZED) {
                                    micRec.startRecording()
                                }
                            } catch (_: Exception) {}
                            continue
                        }
                    } else {
                        zeroFrameStreak = 0
                    }

                    val isMuted = echoGuard.processMicRms(rms)
                    if (!isMuted) {
                        onChunkRecorded(buffer.copyOf(read), rms)
                    }
                } else {
                    delay(25L)
                }
            }
        }
    }

    @Synchronized
    private fun initPlayback() {
        if (audioTrack != null) return

        val minBuf = AudioTrack.getMinBufferSize(
            SAMPLE_RATE_OUT,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        val trackBuf = maxOf(minBuf * 4, 16384)

        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANT)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()

        val format = AudioFormat.Builder()
            .setSampleRate(SAMPLE_RATE_OUT)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .build()

        val sessionId = AudioManager.AUDIO_SESSION_ID_GENERATE
        audioTrack = AudioTrack(
            attributes,
            format,
            trackBuf,
            AudioTrack.MODE_STREAM,
            sessionId
        ).apply {
            try {
                setVolume(1.0f)
                play()
            } catch (_: Exception) {}
        }

        if (loudMode) {
            try {
                val trackSession = audioTrack?.audioSessionId ?: 0
                if (trackSession != 0) {
                    loudnessEnhancer = LoudnessEnhancer(trackSession).apply {
                        setTargetGain(loudnessGainMb.coerceIn(0, 1500))
                        enabled = true
                    }
                }
            } catch (_: Exception) {}
        }
    }

    private fun startPlaybackConsumer() {
        if (playbackJob?.isActive == true) return
        playbackJob = CoroutineScope(Dispatchers.IO).launch {
            while (isActive && isRunning.get()) {
                val chunk = playbackChannel.receiveCatching().getOrNull() ?: break
                initPlayback()
                val track = audioTrack ?: continue
                try {
                    if (track.playState != AudioTrack.PLAYSTATE_PLAYING) {
                        track.play()
                    }
                    echoGuard.onPlaybackChunkPlayed()
                    track.write(chunk, 0, chunk.size)
                    echoGuard.onPlaybackChunkPlayed()
                } catch (_: Exception) {
                } finally {
                    val remaining = queuedPlaybackBytes.addAndGet(-chunk.size.toLong())
                    if (remaining <= 0L) {
                        queuedPlaybackBytes.set(0L)
                        if (turnAudioCompleteFlag) {
                            turnAudioCompleteFlag = false
                            // Allow brief AudioTrack DMA buffer tail to finish playing out speaker
                            delay(220L)
                            if (queuedPlaybackBytes.get() == 0L && isRunning.get()) {
                                echoGuard.onPlaybackFinished()
                                val cb = playbackDrainCallback
                                playbackDrainCallback = null
                                cb?.invoke()
                            }
                        }
                    }
                }
            }
        }
    }

    fun playAudioChunk(pcmData: ByteArray): Float {
        if (!isRunning.get() || pcmData.isEmpty()) return 0f
        turnAudioCompleteFlag = false
        playbackDrainCallback = null
        queuedPlaybackBytes.addAndGet(pcmData.size.toLong())
        echoGuard.onPlaybackStart()
        playbackChannel.trySend(pcmData)
        return calculateRms(pcmData, pcmData.size)
    }

    /**
     * Marks the current spoken turn's server stream as complete.
     * Waits until all queued audio chunks finish playing through the speaker before
     * releasing EchoGuard and notifying VoiceSessionManager to switch back to LISTENING.
     */
    fun markTurnPlaybackComplete(onDrained: () -> Unit) {
        if (!isRunning.get()) {
            onDrained()
            return
        }
        playbackDrainCallback = onDrained
        if (queuedPlaybackBytes.get() <= 0L) {
            queuedPlaybackBytes.set(0L)
            turnAudioCompleteFlag = false
            CoroutineScope(Dispatchers.IO).launch {
                delay(220L)
                if (queuedPlaybackBytes.get() == 0L && isRunning.get()) {
                    echoGuard.onPlaybackFinished()
                    val cb = playbackDrainCallback
                    playbackDrainCallback = null
                    cb?.invoke()
                }
            }
        } else {
            turnAudioCompleteFlag = true
        }
    }

    suspend fun awaitPlaybackDrain() {
        while (isRunning.get() && queuedPlaybackBytes.get() > 0L) {
            delay(40L)
        }
        delay(220L)
        echoGuard.onPlaybackFinished()
    }

    fun onPlaybackFinished() {
        turnAudioCompleteFlag = false
        playbackDrainCallback = null
        echoGuard.onPlaybackFinished()
    }

    fun flushPlayback() {
        turnAudioCompleteFlag = false
        playbackDrainCallback = null
        queuedPlaybackBytes.set(0L)
        echoGuard.flushPlayback()
        while (playbackChannel.tryReceive().isSuccess) {
            // Drain pending queued audio immediately for fast barge-in
        }
        try {
            audioTrack?.pause()
            audioTrack?.flush()
            audioTrack?.play()
        } catch (_: Exception) {}
    }

    fun stop() {
        isRunning.set(false)
        turnAudioCompleteFlag = false
        playbackDrainCallback = null
        queuedPlaybackBytes.set(0L)
        recordingJob?.cancel()
        recordingJob = null
        playbackJob?.cancel()
        playbackJob = null

        while (playbackChannel.tryReceive().isSuccess) {}

        try {
            audioRecord?.stop()
            audioRecord?.release()
        } catch (_: Exception) {}
        audioRecord = null

        releaseAudioEffects()

        try { loudnessEnhancer?.release() } catch (_: Exception) {}
        loudnessEnhancer = null

        try {
            audioTrack?.stop()
            audioTrack?.release()
        } catch (_: Exception) {}
        audioTrack = null

        restoreAudioRoutingAndFocus()
    }

    private fun calculateRms(buffer: ByteArray, length: Int): Float {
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
}

