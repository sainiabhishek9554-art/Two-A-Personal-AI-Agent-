package com.Two.assistant.wake

interface WakeWordEngine {
    fun start(onDetected: () -> Unit)
    fun stop()
    fun setSensitivity(sensitivity: Float)
    val isListening: Boolean
}

class SimpleOnDeviceWakeEngine : WakeWordEngine {
    private var isRunning = false
    private var callback: (() -> Unit)? = null
    private var sensitivity: Float = 0.5f

    override fun start(onDetected: () -> Unit) {
        callback = onDetected
        isRunning = true
    }

    override fun stop() {
        isRunning = false
        callback = null
    }

    override fun setSensitivity(sensitivity: Float) {
        this.sensitivity = sensitivity.coerceIn(0.1f, 1.0f)
    }

    override val isListening: Boolean
        get() = isRunning

    private var consecutiveHotFrames = 0
    private var lastTriggerMs = 0L

    // Process chunk for sustained speech energy wake trigger
    fun processPcmChunk(pcmData: ByteArray, rms: Float) {
        if (!isRunning || pcmData.isEmpty()) return
        val now = System.currentTimeMillis()
        if (now - lastTriggerMs < 4000L) return

        // Sensitivity 0.1..1.0 maps threshold from ~0.18 down to ~0.04 RMS
        val threshold = (0.20f - sensitivity * 0.16f).coerceIn(0.035f, 0.25f)
        if (rms >= threshold) {
            consecutiveHotFrames++
            if (consecutiveHotFrames >= 4) {
                consecutiveHotFrames = 0
                lastTriggerMs = now
                triggerDetection()
            }
        } else {
            consecutiveHotFrames = 0
        }
    }

    fun triggerDetection() {
        if (isRunning) {
            callback?.invoke()
        }
    }
}

