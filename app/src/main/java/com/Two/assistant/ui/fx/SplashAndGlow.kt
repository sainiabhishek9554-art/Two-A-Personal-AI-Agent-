package com.Two.assistant.ui.fx

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.Two.assistant.ui.theme.InstrumentSerif
import com.Two.assistant.ui.theme.nightSky
import com.Two.assistant.voice.VoiceSessionManager
import com.Two.assistant.voice.VoiceState
import kotlinx.coroutines.delay

object SplashSession {
    var played = false
}

@Composable
fun TwoSplash3D(onFinish: () -> Unit) {
    if (SplashSession.played) {
        onFinish()
        return
    }

    var visible by remember { mutableStateOf(true) }
    val alphaAnim = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        alphaAnim.animateTo(1f, animationSpec = tween(900, easing = FastOutSlowInEasing))
        delay(1100)
        alphaAnim.animateTo(0f, animationSpec = tween(400))
        SplashSession.played = true
        visible = false
        onFinish()
    }

    if (visible) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .nightSky()
                .clickable {
                    SplashSession.played = true
                    visible = false
                    onFinish()
                },
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                TwoOrb(
                    state = VoiceState.WAKE,
                    style = OrbStyle.PEARL,
                    size = 180.dp
                )
                Spacer(modifier = Modifier.height(24.dp))
                Text(
                    text = "Two AI",
                    fontFamily = InstrumentSerif,
                    fontSize = 42.sp,
                    color = Color.White
                )
                Text(
                    text = "A pearl of light in the night",
                    fontSize = 14.sp,
                    color = Color(0xFFA7A0CC)
                )
            }
        }
    }
}

@Composable
fun ListeningEdgeGlow() {
    val voiceState by VoiceSessionManager.state.collectAsState()
    val isActive by VoiceSessionManager.isActive.collectAsState()

    val glowColor = when (voiceState) {
        VoiceState.SPEAKING -> Color(0xFFFF6FAE) // Pink speaking
        VoiceState.ERROR -> Color(0xFFFF7A85)    // Red error
        VoiceState.ACTING -> Color(0xFFFFB547)   // Marigold acting
        else -> Color(0xFF8B5CF6)                // Violet resting
    }

    AnimatedVisibility(
        visible = isActive,
        enter = fadeIn(tween(300)),
        exit = fadeOut(tween(300))
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .border(2.5.dp, glowColor.copy(alpha = 0.7f))
        )
    }
}
