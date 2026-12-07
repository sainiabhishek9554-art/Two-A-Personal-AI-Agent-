package com.Two.assistant.voice

import android.media.audiofx.AcousticEchoCanceler

class EchoGuard(
    val isAecActive: Boolean = AcousticEchoCanceler.isAvailable(),
    private val isLiveAecEnabled: () -> Boolean = { isAecActive },
    private val isHeadsetActive: () -> Boolean = { false },
    private val onBargeInTriggered: () -> Unit = {}
) {
    @Volatile
    var isPlayingAudio: Boolean = false
        private set

    @Volatile
    var isMicMutedByGuard: Boolean = false
        private set

    private var speechHighEnergyStartTime: Long = 0
    private var lastPlaybackTime: Long = 0
    private val tailMuteMs: Long = 450L
    private val idleReleaseMs: Long = 1500L
    private val watchdogMaxMuteMs: Long = 60_000L
    private var muteStartTime: Long = 0

    fun onPlaybackStart() {
        val now = System.currentTimeMillis()
        isPlayingAudio = true
        lastPlaybackTime = now

        if (!isHeadsetActive()) {
            if (!isMicMutedByGuard) {
                muteStartTime = now
            }
            isMicMutedByGuard = true
        }
    }

    fun onPlaybackChunkPlayed() {
        val now = System.currentTimeMillis()
        isPlayingAudio = true
        lastPlaybackTime = now
    }

    fun onPlaybackFinished() {
        isPlayingAudio = false
        lastPlaybackTime = System.currentTimeMillis()
    }

    fun flushPlayback() {
        isPlayingAudio = false
        isMicMutedByGuard = false
        speechHighEnergyStartTime = 0L
        lastPlaybackTime = 0L
    }

    /**
     * Inspect mic RMS and return true if this frame should be suppressed from AI input.
     * - Headset connected: true full-duplex (never mute; responsive barge-in above 0.14 RMS for 150ms).
     * - Loudspeaker mode: protect against self-echo loops (half-sentence cutoff + repetition)
     *   by suppressing mic during playback + 450ms decay tail, allowing intentional loud
     *   near-field barge-in (>0.32 RMS sustained >=260ms) only when hardware AEC is truly active.
     */
    fun processMicRms(rms: Float, now: Long = System.currentTimeMillis()): Boolean {
        // Watchdog: force-unmute if muted for > 60s
        if (isMicMutedByGuard && muteStartTime > 0L && (now - muteStartTime) > watchdogMaxMuteMs) {
            isPlayingAudio = false
            isMicMutedByGuard = false
            lastPlaybackTime = 0L
        }

        // Auto-release stale playback flag if stream went idle without explicit drain/turnComplete
        if (isPlayingAudio && lastPlaybackTime > 0L && (now - lastPlaybackTime) > idleReleaseMs) {
            isPlayingAudio = false
        }

        if (isHeadsetActive()) {
            isMicMutedByGuard = false
            if (isPlayingAudio) {
                if (rms > 0.14f) {
                    if (speechHighEnergyStartTime == 0L) {
                        speechHighEnergyStartTime = now
                    } else if (now - speechHighEnergyStartTime >= 150L) {
                        onBargeInTriggered()
                        flushPlayback()
                        return false
                    }
                } else {
                    speechHighEnergyStartTime = 0L
                }
            } else {
                speechHighEnergyStartTime = 0L
            }
            return false
        } else {
            val inTail = lastPlaybackTime > 0L && (now - lastPlaybackTime) < tailMuteMs
            if (isPlayingAudio || inTail) {
                if (isPlayingAudio && isLiveAecEnabled()) {
                    if (rms > 0.32f) {
                        if (speechHighEnergyStartTime == 0L) {
                            speechHighEnergyStartTime = now
                        } else if (now - speechHighEnergyStartTime >= 260L) {
                            speechHighEnergyStartTime = 0L
                            onBargeInTriggered()
                            flushPlayback()
                            return false
                        }
                    } else {
                        speechHighEnergyStartTime = 0L
                    }
                } else {
                    speechHighEnergyStartTime = 0L
                }

                if (!isMicMutedByGuard) {
                    muteStartTime = now
                }
                isMicMutedByGuard = true
                return true
            } else {
                speechHighEnergyStartTime = 0L
                isMicMutedByGuard = false
                return false
            }
        }
    }
}

