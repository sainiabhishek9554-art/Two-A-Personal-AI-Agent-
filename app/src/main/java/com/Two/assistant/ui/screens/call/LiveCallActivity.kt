package com.Two.assistant.ui.screens.call

import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.Two.assistant.call.CallDirection
import com.Two.assistant.call.CallSpeaker
import com.Two.assistant.call.CallUrgency
import com.Two.assistant.call.LiveCallPhase
import com.Two.assistant.call.LiveCallTurn
import com.Two.assistant.call.LiveCallUiState
import com.Two.assistant.call.TwoCallStateManager
import com.Two.assistant.data.NovaPreferences
import com.Two.assistant.ui.theme.InstrumentSerif
import com.Two.assistant.ui.theme.LocalNovaColors
import com.Two.assistant.ui.theme.TwoTheme
import kotlinx.coroutines.delay

class LiveCallActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                    WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
            )
        }
        enableEdgeToEdge()

        setContent {
            val themeMode by NovaPreferences.getFlow(
                this,
                NovaPreferences.KEY_THEME_MODE,
                NovaPreferences.DEFAULT_THEME
            ).collectAsState(initial = NovaPreferences.DEFAULT_THEME)

            val reducedMotion by NovaPreferences.getFlow(
                this,
                NovaPreferences.KEY_REDUCED_MOTION,
                false
            ).collectAsState(initial = false)

            val useDarkTheme = when (themeMode) {
                "LIGHT" -> false
                "DARK" -> true
                else -> isSystemInDarkTheme()
            }

            val callState by TwoCallStateManager.liveCall.collectAsState()

            LaunchedEffect(callState) {
                if (callState == null) {
                    delay(400L)
                    if (TwoCallStateManager.liveCall.value == null) {
                        finish()
                    }
                }
            }

            TwoTheme(darkTheme = useDarkTheme, reducedMotion = reducedMotion) {
                LiveCallScreenContent(
                    state = callState,
                    onClose = { finish() }
                )
            }
        }
    }
}

@Composable
fun LiveCallScreenContent(
    state: LiveCallUiState?,
    onClose: () -> Unit
) {
    val colors = LocalNovaColors.current
    var showKeypad by remember { mutableStateOf(false) }
    var elapsedSec by remember(state?.sessionId, state?.connectedAt) { mutableLongStateOf(0L) }

    LaunchedEffect(state?.phase, state?.connectedAt) {
        while (state != null && state.phase == LiveCallPhase.ACTIVE && state.connectedAt != null) {
            elapsedSec = ((System.currentTimeMillis() - state.connectedAt) / 1000L).coerceAtLeast(0L)
            delay(1_000L)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // 4D Volumetric Aurora + 3D Perspective Floor Grid + Parallax Shards
        LiveCallSpatialBackdrop(state = state)

        Box(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            contentAlignment = Alignment.TopCenter
        ) {
            if (state == null) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 540.dp),
                    contentAlignment = Alignment.Center
                ) {
                    HologramGlassCard(
                        glowColor = colors.accent,
                        cornerRadius = 28.dp,
                        contentPadding = 24.dp,
                        tiltDegreesX = 2f,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(52.dp)
                                    .clip(CircleShape)
                                    .background(colors.accent.copy(alpha = 0.16f))
                                    .border(1.dp, colors.accent.copy(alpha = 0.5f), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Default.CallEnd,
                                    contentDescription = "Call ended",
                                    tint = colors.accent,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                            Spacer(modifier = Modifier.height(14.dp))
                            Text(
                                text = "Call Ended",
                                fontFamily = InstrumentSerif,
                                fontSize = 30.sp,
                                color = colors.textPrimary
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Two call session closed cleanly.",
                                fontSize = 13.sp,
                                color = colors.textSecondary
                            )
                            Spacer(modifier = Modifier.height(18.dp))
                            HologramActionPillButton(
                                text = "Close",
                                icon = Icons.Default.CallEnd,
                                primary = true,
                                onClick = onClose,
                                modifier = Modifier.fillMaxWidth(),
                                testTag = "live_call_close_button"
                            )
                        }
                    }
                }
                return@Box
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 560.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                // 1. Top Telemetry HUD Bar
                val dirLabel = if (state.direction == CallDirection.OUT) "OUTBOUND" else "INCOMING"
                val isTimerLive = state.phase == LiveCallPhase.ACTIVE
                val mins = elapsedSec / 60L
                val secs = elapsedSec % 60L
                val timerStr = if (isTimerLive) "%02d:%02d".format(mins, secs) else state.phase.name

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .shadow(
                                elevation = 8.dp,
                                shape = RoundedCornerShape(16.dp),
                                ambientColor = colors.lagoon.copy(alpha = 0.3f)
                            )
                            .clip(RoundedCornerShape(16.dp))
                            .background(
                                Brush.verticalGradient(
                                    listOf(
                                        colors.surfaceRaised.copy(alpha = 0.85f),
                                        colors.surface.copy(alpha = 0.90f)
                                    )
                                )
                            )
                            .border(
                                width = 1.dp,
                                brush = Brush.linearGradient(
                                    listOf(Color.White.copy(alpha = 0.28f), colors.rimLight.copy(alpha = 0.16f))
                                ),
                                shape = RoundedCornerShape(16.dp)
                            )
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(if (isTimerLive) colors.success else colors.lagoon)
                            )
                            Spacer(modifier = Modifier.width(7.dp))
                            Text(
                                text = "$dirLabel • $timerStr",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = colors.textPrimary,
                                letterSpacing = 0.6.sp
                            )
                        }
                    }

                    val intentColor = when {
                        state.urgency == CallUrgency.URGENT -> colors.error
                        state.callerIntentBadge.contains("Special", ignoreCase = true) -> colors.success
                        state.isAiControlling -> colors.accent
                        else -> colors.lagoon
                    }
                    Box(
                        modifier = Modifier
                            .shadow(
                                elevation = 10.dp,
                                shape = RoundedCornerShape(16.dp),
                                ambientColor = intentColor.copy(alpha = 0.45f),
                                spotColor = intentColor.copy(alpha = 0.55f)
                            )
                            .clip(RoundedCornerShape(16.dp))
                            .background(intentColor.copy(alpha = 0.20f))
                            .border(1.1.dp, intentColor.copy(alpha = 0.65f), RoundedCornerShape(16.dp))
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                            .testTag("live_call_intent_badge")
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(intentColor)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (state.urgency == CallUrgency.URGENT) {
                                    "URGENT • ${state.callerIntentBadge}"
                                } else {
                                    state.callerIntentBadge
                                },
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = intentColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                // 2. Center 3D/4D Holographic Stage + Caller Identity + Telemetry Cards
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Spacer(modifier = Modifier.height(6.dp))

                    HolographicCallCore(state = state)

                    Spacer(modifier = Modifier.height(4.dp))

                    Text(
                        text = state.displayTitle,
                        fontFamily = InstrumentSerif,
                        fontSize = 31.sp,
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )

                    if (state.displayTitle != state.number) {
                        Text(
                            text = state.number,
                            fontSize = 13.sp,
                            color = colors.textTertiary,
                            letterSpacing = 0.4.sp
                        )
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    val statusColor = when {
                        state.urgency == CallUrgency.URGENT -> colors.error
                        state.isAiSpeaking -> colors.accent
                        state.isAiListening -> colors.lagoon
                        else -> colors.textSecondary
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(colors.surfaceGlass)
                            .border(1.dp, statusColor.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                            .padding(horizontal = 12.dp, vertical = 5.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (state.isAiSpeaking || state.isAiListening) {
                                MiniSpectrumWave(
                                    active = true,
                                    color = statusColor
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                            Text(
                                text = state.statusNote,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = statusColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    state.mission?.let { m ->
                        Spacer(modifier = Modifier.height(8.dp))
                        HologramGlassCard(
                            glowColor = colors.accent,
                            cornerRadius = 18.dp,
                            contentPadding = 10.dp,
                            tiltDegreesX = 1.5f,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Default.AutoAwesome,
                                    contentDescription = "Mission",
                                    tint = colors.accent,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Mission: ${m.missionPrompt}",
                                    fontSize = 12.sp,
                                    color = colors.accent,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    if (state.callerIntentBadge.contains("AEC Blocked", ignoreCase = true)) {
                        Spacer(modifier = Modifier.height(8.dp))
                        HologramGlassCard(
                            glowColor = colors.error,
                            cornerRadius = 18.dp,
                            contentPadding = 10.dp,
                            tiltDegreesX = 1.5f,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Default.WarningAmber,
                                    contentDescription = "AEC Warning",
                                    tint = colors.error,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Phone modem AEC blocked local call mic/audio. Tap 'Take Over Call' to talk, or configure Free Voice Bridge for HD 2-way AI calls.",
                                    fontSize = 11.sp,
                                    color = colors.error,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }

                    state.autoAnswerCountdownSec?.let { countdown ->
                        Spacer(modifier = Modifier.height(8.dp))
                        HologramGlassCard(
                            glowColor = colors.accent,
                            cornerRadius = 18.dp,
                            contentPadding = 10.dp,
                            tiltDegreesX = 1.5f,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Two AI will pick up automatically in ${countdown}s...",
                                fontSize = 12.sp,
                                color = colors.accent,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

                // 3. Spatial 3D Glass Live AI Transcript Panel
                val transcriptGlow = when {
                    state.isAiSpeaking -> colors.accent
                    state.isAiListening -> colors.lagoon
                    else -> colors.rimLight
                }
                HologramGlassCard(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(vertical = 10.dp),
                    glowColor = transcriptGlow,
                    cornerRadius = 24.dp,
                    contentPadding = 14.dp,
                    tiltDegreesX = 1.0f
                ) {
                    val listState = rememberLazyListState()
                    LaunchedEffect(state.turns.size) {
                        if (state.turns.isNotEmpty()) {
                            listState.animateScrollToItem(state.turns.lastIndex)
                        }
                    }

                    Column(modifier = Modifier.fillMaxSize()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                MiniSpectrumWave(
                                    active = state.isAiSpeaking || state.isAiListening,
                                    color = if (state.isAiSpeaking) colors.accent else colors.lagoon
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "LIVE TRANSCRIPT",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = colors.textTertiary,
                                    letterSpacing = 0.8.sp
                                )
                            }
                            val liveIndicator = when {
                                state.isAiSpeaking -> "Two Speaking..."
                                state.waitForCalleeHello && state.isAiListening -> "Waiting for Hello..."
                                state.isAiListening -> "Hearing Caller (HD)..."
                                state.isAiControlling -> "AI Ready"
                                else -> "Manual Mode"
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        (if (state.isAiControlling) colors.accent else colors.textSecondary)
                                            .copy(alpha = 0.14f)
                                    )
                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    text = liveIndicator,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (state.isAiControlling) colors.accent else colors.textSecondary
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        if (state.turns.isEmpty()) {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (state.isAiControlling) {
                                        "Two's live 3D conversation with the caller will stream here word-by-word."
                                    } else {
                                        "Tap 'Take Over Call' or 'Let Two Speak' anytime."
                                    },
                                    fontSize = 13.sp,
                                    color = colors.textTertiary,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(horizontal = 16.dp)
                                )
                            }
                        } else {
                            LazyColumn(
                                state = listState,
                                verticalArrangement = Arrangement.spacedBy(9.dp),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                items(state.turns, key = { it.id }) { turn ->
                                    LiveTurnBubble(turn)
                                }
                            }
                        }
                    }
                }

                // 4. Optional 3D Glass DTMF Keypad
                AnimatedVisibility(visible = showKeypad && state.phase == LiveCallPhase.ACTIVE) {
                    DtmfKeypadGrid(onDigit = { TwoCallStateManager.sendDtmf(it) })
                }

                // 5. Bottom Tactile 3D Controls Dock
                val ctx = LocalContext.current
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (state.isAiControlling && state.phase == LiveCallPhase.ACTIVE) {
                        val aiNotStartedYet = !state.isAiSpeaking &&
                            !state.isAiListening &&
                            state.turns.none { it.speaker == CallSpeaker.TWO }
                        if (aiNotStartedYet) {
                            HologramActionPillButton(
                                text = "Start AI Speaking Now",
                                icon = Icons.Default.AutoAwesome,
                                primary = true,
                                onClick = { TwoCallStateManager.startAiOnActiveCall(ctx) },
                                modifier = Modifier.fillMaxWidth(),
                                testTag = "live_call_start_ai_now_button"
                            )
                        }
                        HologramActionPillButton(
                            text = "Take Over Call (Speak Manually)",
                            icon = Icons.Default.RecordVoiceOver,
                            primary = !aiNotStartedYet,
                            onClick = { TwoCallStateManager.takeOverCall(ctx) },
                            modifier = Modifier.fillMaxWidth(),
                            testTag = "live_call_take_over_button"
                        )
                    } else if (!state.isAiControlling && state.phase == LiveCallPhase.ACTIVE) {
                        HologramActionPillButton(
                            text = "Let Two Speak (AI Mode)",
                            icon = Icons.Default.AutoAwesome,
                            primary = false,
                            onClick = { TwoCallStateManager.startAiOnActiveCall(ctx) },
                            modifier = Modifier.fillMaxWidth(),
                            testTag = "live_call_resume_ai_button"
                        )
                    }

                    if (state.phase == LiveCallPhase.RINGING) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            HologramActionPillButton(
                                text = "Answer",
                                icon = Icons.Default.Call,
                                primary = false,
                                onClick = { TwoCallStateManager.answerCall(asAi = false, context = ctx) },
                                modifier = Modifier.weight(1f),
                                testTag = "live_call_answer_manual_button"
                            )
                            HologramActionPillButton(
                                text = "Let Two Answer",
                                icon = Icons.Default.AutoAwesome,
                                primary = true,
                                onClick = { TwoCallStateManager.answerCall(asAi = true, context = ctx) },
                                modifier = Modifier.weight(1f),
                                testTag = "live_call_answer_ai_button"
                            )
                        }
                        HologramActionPillButton(
                            text = "Decline",
                            icon = Icons.Default.CallEnd,
                            primary = false,
                            onClick = { TwoCallStateManager.rejectOrHangupCall(ctx) },
                            modifier = Modifier.fillMaxWidth(),
                            testTag = "live_call_decline_button"
                        )
                    } else if (state.phase != LiveCallPhase.DISCONNECTED) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 2.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            HologramRoundControl(
                                icon = if (state.isMuted) Icons.Default.MicOff else Icons.Default.Mic,
                                label = if (state.isMuted) "Unmute" else "Mute",
                                active = state.isMuted,
                                onClick = { TwoCallStateManager.toggleMute() },
                                testTag = "live_call_mute_button"
                            )
                            HologramRoundControl(
                                icon = Icons.Default.VolumeUp,
                                label = if (state.isSpeakerOn) "Speaker ON" else "Speaker",
                                active = state.isSpeakerOn,
                                onClick = { TwoCallStateManager.toggleSpeaker() },
                                testTag = "live_call_speaker_button"
                            )
                            HologramRoundControl(
                                icon = Icons.Default.Dialpad,
                                label = "Keypad",
                                active = showKeypad,
                                onClick = { showKeypad = !showKeypad },
                                testTag = "live_call_keypad_button"
                            )
                            HologramHangupSphere(
                                onClick = { TwoCallStateManager.rejectOrHangupCall(ctx) },
                                testTag = "live_call_hangup_button"
                            )
                        }
                    } else {
                        HologramActionPillButton(
                            text = "Done",
                            icon = Icons.Default.CallEnd,
                            primary = false,
                            onClick = onClose,
                            modifier = Modifier.fillMaxWidth(),
                            testTag = "live_call_done_button"
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveTurnBubble(turn: LiveCallTurn) {
    val colors = LocalNovaColors.current

    when (turn.speaker) {
        CallSpeaker.TWO -> {
            val shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = 18.dp, bottomEnd = 6.dp)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 28.dp)
                    .shadow(
                        elevation = 8.dp,
                        shape = shape,
                        ambientColor = colors.accent.copy(alpha = 0.25f)
                    )
                    .clip(shape)
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                colors.accent.copy(alpha = 0.22f),
                                colors.accentSecondary.copy(alpha = 0.12f)
                            )
                        )
                    )
                    .border(
                        width = 1.dp,
                        brush = Brush.linearGradient(
                            listOf(Color.White.copy(alpha = 0.28f), colors.accent.copy(alpha = 0.48f))
                        ),
                        shape = shape
                    )
                    .padding(horizontal = 13.dp, vertical = 9.dp)
            ) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.AutoAwesome,
                            contentDescription = null,
                            tint = colors.accent,
                            modifier = Modifier.size(11.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Two AI",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = colors.accent,
                            letterSpacing = 0.4.sp
                        )
                    }
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(turn.text, fontSize = 13.sp, color = colors.textPrimary, lineHeight = 18.sp)
                }
            }
        }

        CallSpeaker.CALLER -> {
            val shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = 6.dp, bottomEnd = 18.dp)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 28.dp)
                    .shadow(
                        elevation = 6.dp,
                        shape = shape,
                        ambientColor = colors.lagoon.copy(alpha = 0.22f)
                    )
                    .clip(shape)
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                colors.surfaceRaised.copy(alpha = 0.92f),
                                colors.surface.copy(alpha = 0.88f)
                            )
                        )
                    )
                    .border(
                        width = 1.dp,
                        brush = Brush.linearGradient(
                            listOf(Color.White.copy(alpha = 0.24f), colors.lagoon.copy(alpha = 0.40f))
                        ),
                        shape = shape
                    )
                    .padding(horizontal = 13.dp, vertical = 9.dp)
            ) {
                Column {
                    Text(
                        text = "Caller",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = colors.lagoon,
                        letterSpacing = 0.4.sp
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(turn.text, fontSize = 13.sp, color = colors.textPrimary, lineHeight = 18.sp)
                }
            }
        }

        else -> {
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.surfaceGlass)
                        .border(0.8.dp, colors.rimLight.copy(alpha = 0.2f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = turn.text,
                        fontSize = 11.sp,
                        color = colors.textTertiary,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

@Composable
private fun DtmfKeypadGrid(onDigit: (Char) -> Unit) {
    val rows = listOf(
        listOf('1' to "", '2' to "ABC", '3' to "DEF"),
        listOf('4' to "GHI", '5' to "JKL", '6' to "MNO"),
        listOf('7' to "PQRS", '8' to "TUV", '9' to "WXYZ"),
        listOf('*' to "", '0' to "+", '#' to "")
    )
    HologramGlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp),
        cornerRadius = 20.dp,
        contentPadding = 10.dp,
        tiltDegreesX = 1.2f
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            rows.forEach { row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    row.forEach { (digit, sub) ->
                        DtmfKeyCell(
                            digit = digit,
                            subLabel = sub,
                            onClick = { onDigit(digit) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DtmfKeyCell(
    digit: Char,
    subLabel: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalNovaColors.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.93f else 1f,
        animationSpec = spring(stiffness = 500f),
        label = "dtmf_scale"
    )
    val shape = RoundedCornerShape(14.dp)

    Box(
        modifier = modifier
            .defaultMinSize(minHeight = 48.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .shadow(
                elevation = if (pressed) 2.dp else 6.dp,
                shape = shape,
                ambientColor = colors.accent.copy(alpha = 0.25f)
            )
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    listOf(colors.surfaceRaised, colors.surface)
                )
            )
            .border(
                width = 1.dp,
                brush = Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = 0.28f), colors.rimLight.copy(alpha = 0.14f))
                ),
                shape = shape
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null
            ) { onClick() }
            .padding(vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = digit.toString(),
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary
            )
            if (subLabel.isNotEmpty()) {
                Text(
                    text = subLabel,
                    fontSize = 8.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.textTertiary,
                    letterSpacing = 0.8.sp
                )
            }
        }
    }
}
