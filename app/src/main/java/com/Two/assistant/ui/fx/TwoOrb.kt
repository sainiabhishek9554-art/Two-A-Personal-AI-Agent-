package com.Two.assistant.ui.fx

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.Two.assistant.ui.theme.LocalNovaColors
import com.Two.assistant.ui.theme.LocalNovaReducedMotion
import com.Two.assistant.voice.VoiceState
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

enum class OrbStyle(val displayName: String, val description: String) {
    SOLARIS("Solaris (Hologram)", "3D golden holographic neural core with nested gyroscopic rings, volumetric spokes, circuit shards, and live voice reactivity"),
    PEARL("Pearl (Default)", "Analytic 3D sphere with rotating interior energy and fresnel halo"),
    ARCHER("Archer", "Iridescent blue-pink sphere with cute visor, expressive eyes and orbit beads"),
    ENERGY("Energy", "Golden-white solar core with glowing corona and flares"),
    MINIMAL("Minimal", "Bronze shell of geometric voxel blocks around purple neon iris"),
    GLASS("Glass", "Translucent wire sphere with flowing luminous ribbons"),
    AURORA("Aurora", "Fibonacci sphere of green-teal glowing aurora dots"),
    PLASMA("Plasma", "Turbulent electric magenta and blue particle lightning sphere")
}

@Composable
fun TwoOrb(
    state: VoiceState = VoiceState.IDLE,
    style: OrbStyle = OrbStyle.PEARL,
    amplitude: Float = 0f,
    size: Dp = 220.dp,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val colors = LocalNovaColors.current
    val reducedMotion = LocalNovaReducedMotion.current

    var dragAngleX by remember { mutableFloatStateOf(0f) }
    var dragAngleY by remember { mutableFloatStateOf(0f) }
    var dragVelX by remember { mutableFloatStateOf(0f) }
    var dragVelY by remember { mutableFloatStateOf(0f) }
    var solarisTimeSec by remember { mutableFloatStateOf(0f) }
    var smoothedAmplitude by remember { mutableFloatStateOf(0f) }
    val solarisEngine = remember { SolarisOrbEngine() }

    LaunchedEffect(style, reducedMotion) {
        if (style == OrbStyle.SOLARIS) {
            var lastNanos = 0L
            val timeScale = if (reducedMotion) 0.25f else 1f
            while (true) {
                withFrameNanos { frameNanos ->
                    val dt = if (lastNanos != 0L) {
                        ((frameNanos - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    } else {
                        0.016f
                    }
                    lastNanos = frameNanos
                    solarisTimeSec += dt * timeScale

                    // Apply smooth inertial momentum from user drag
                    if (kotlin.math.abs(dragVelX) > 0.01f || kotlin.math.abs(dragVelY) > 0.01f) {
                        dragAngleX = (dragAngleX + dragVelX * dt) % 360f
                        dragAngleY = (dragAngleY + dragVelY * dt).coerceIn(-65f, 65f)
                        val damping = exp(-3.4f * dt)
                        dragVelX *= damping
                        dragVelY *= damping
                    }

                    val targetAmp = amplitude.coerceIn(0f, 1f)
                    smoothedAmplitude += (targetAmp - smoothedAmplitude) * 0.20f
                }
            }
        }
    }

    val infiniteTransition = rememberInfiniteTransition(label = "orb_rotation")
    val rotation by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(12000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "rotation"
    )

    val pulse by infiniteTransition.animateFloat(
        initialValue = 0.95f,
        targetValue = 1.05f,
        animationSpec = infiniteRepeatable(
            animation = tween(2400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse"
    )

    // State-driven color palettes
    val stateColors = remember(state, colors) {
        when (state) {
            VoiceState.IDLE -> listOf(colors.lotus, Color(0xFF6B52AE), colors.backgroundGradientTop)
            VoiceState.WAKE -> listOf(colors.accent, colors.lotus, Color(0xFF3FE0D0))
            VoiceState.LISTENING -> listOf(colors.lagoon, Color(0xFF1DB5A8), Color(0xFF15113A))
            VoiceState.THINKING -> listOf(Color(0xFF7C8CFF), colors.lotus, Color(0xFF4C2882))
            VoiceState.SPEAKING -> listOf(colors.accent, colors.lotus, colors.accentSecondary)
            VoiceState.ACTING -> listOf(colors.accent, Color(0xFF7C8CFF), colors.lagoon)
            VoiceState.ERROR -> listOf(colors.error, Color(0xFF7A1C25), Color(0xFF2B0B11))
            VoiceState.MUTED -> listOf(Color(0xFF6B6890), Color(0xFF3D3A55), Color(0xFF1C1A29))
            VoiceState.CONNECTING -> listOf(colors.accentSecondary, Color(0xFF5E459E), Color(0xFF15113A))
        }
    }

    Box(
        modifier = modifier
            .size(size)
            .pointerInput(Unit) {
                detectDragGestures { _, dragAmount ->
                    val dx = dragAmount.x * 0.42f
                    val dy = dragAmount.y * 0.36f
                    dragAngleX = (dragAngleX + dx) % 360f
                    dragAngleY = (dragAngleY + dy).coerceIn(-65f, 65f)
                    dragVelX = (dx * 22f).coerceIn(-420f, 420f)
                    dragVelY = (dy * 18f).coerceIn(-260f, 260f)
                }
            }
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier),
        contentAlignment = Alignment.Center
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (style == OrbStyle.SOLARIS) {
                        Modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    } else {
                        Modifier
                    }
                )
        ) {
            val canvasW = this.size.width
            val canvasH = this.size.height
            val center = Offset(canvasW / 2f, canvasH / 2f)
            val baseRadius = (canvasW / 2f) * 0.72f
            val dynamicRadius = baseRadius * pulse * (1f + amplitude * 0.25f)

            when (style) {
                OrbStyle.SOLARIS -> {
                    solarisEngine.draw(
                        scope = this,
                        center = center,
                        baseRadius = baseRadius,
                        timeSec = solarisTimeSec,
                        amplitude = maxOf(smoothedAmplitude, amplitude),
                        dragAngleX = dragAngleX,
                        dragAngleY = dragAngleY,
                        state = state
                    )
                }

                OrbStyle.PEARL -> {
                    // Soft outer halo
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(stateColors[0].copy(alpha = 0.4f), Color.Transparent),
                            center = center,
                            radius = dynamicRadius * 1.45f
                        ),
                        radius = dynamicRadius * 1.45f,
                        center = center
                    )

                    // 3D sphere with rotating fbm interior
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(Color.White.copy(alpha = 0.9f), stateColors[0], stateColors[1], stateColors[2]),
                            center = Offset(center.x - dynamicRadius * 0.3f, center.y - dynamicRadius * 0.35f),
                            radius = dynamicRadius * 1.1f
                        ),
                        radius = dynamicRadius,
                        center = center
                    )

                    // Fresnel rim light
                    drawCircle(
                        color = Color.White.copy(alpha = 0.45f),
                        radius = dynamicRadius,
                        center = center,
                        style = Stroke(width = 3.5.dp.toPx())
                    )
                }

                OrbStyle.ARCHER -> {
                    // Glossy blue-pink sphere
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(Color(0xFF8ECCFF), Color(0xFF4A5CFF), Color(0xFFE63FD0)),
                            center = Offset(center.x - dynamicRadius * 0.25f, center.y - dynamicRadius * 0.3f),
                            radius = dynamicRadius
                        ),
                        radius = dynamicRadius,
                        center = center
                    )

                    // Visor
                    val visorWidth = dynamicRadius * 1.15f
                    val visorHeight = dynamicRadius * 0.55f
                    val visorRect = androidx.compose.ui.geometry.Rect(
                        center.x - visorWidth / 2,
                        center.y - visorHeight / 2,
                        center.x + visorWidth / 2,
                        center.y + visorHeight / 2
                    )
                    drawRoundRect(
                        color = Color(0xFF121118),
                        topLeft = visorRect.topLeft,
                        size = visorRect.size,
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(visorHeight / 2)
                    )

                    // Expressive eyes
                    val eyeRadius = 7.dp.toPx()
                    val eyeOffset = visorWidth * 0.22f
                    // Left eye
                    drawCircle(Color.White, radius = eyeRadius, center = Offset(center.x - eyeOffset, center.y))
                    // Right eye
                    drawCircle(Color.White, radius = eyeRadius, center = Offset(center.x + eyeOffset, center.y))

                    // Orbital rings
                    rotate(rotation + dragAngleX, center) {
                        drawOval(
                            brush = Brush.linearGradient(listOf(Color(0xFF3FE0D0), Color(0xFFFFB547))),
                            topLeft = Offset(center.x - dynamicRadius * 1.35f, center.y - dynamicRadius * 0.3f),
                            size = androidx.compose.ui.geometry.Size(dynamicRadius * 2.7f, dynamicRadius * 0.6f),
                            style = Stroke(width = 2.5.dp.toPx())
                        )
                    }
                }

                OrbStyle.ENERGY -> {
                    // Solar corona
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(Color(0xFFFFFCF0), Color(0xFFFFB547), Color(0xFFFF6FAE), Color.Transparent),
                            center = center,
                            radius = dynamicRadius * 1.4f
                        ),
                        radius = dynamicRadius * 1.4f,
                        center = center
                    )
                    // Plasma core
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(Color.White, Color(0xFFFFDF7A), Color(0xFFFF8A3D)),
                            center = center,
                            radius = dynamicRadius * 0.75f
                        ),
                        radius = dynamicRadius * 0.75f,
                        center = center
                    )
                }

                OrbStyle.MINIMAL -> {
                    // Concentric purple neon rings and dark iris
                    drawCircle(Color(0xFF0C0917), radius = dynamicRadius, center = center)
                    for (step in 1..4) {
                        drawCircle(
                            color = Color(0xFFC77DFF).copy(alpha = 0.25f * step),
                            radius = dynamicRadius * (0.25f * step),
                            center = center,
                            style = Stroke(width = 2.dp.toPx())
                        )
                    }
                    drawCircle(Color(0xFFC77DFF), radius = 6.dp.toPx(), center = center)
                }

                OrbStyle.GLASS -> {
                    // Translucent sphere with luminous ribbons
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(Color(0x33FFFFFF), Color(0x11FFFFFF), Color.Transparent),
                            center = center,
                            radius = dynamicRadius
                        ),
                        radius = dynamicRadius,
                        center = center
                    )
                    drawCircle(Color.White.copy(alpha = 0.6f), radius = dynamicRadius, center = center, style = Stroke(width = 2.dp.toPx()))

                    rotate(rotation, center) {
                        drawOval(
                            brush = Brush.horizontalGradient(listOf(Color(0xFF3FE0D0), Color(0xFFFF6FAE))),
                            topLeft = Offset(center.x - dynamicRadius * 0.9f, center.y - dynamicRadius * 0.4f),
                            size = androidx.compose.ui.geometry.Size(dynamicRadius * 1.8f, dynamicRadius * 0.8f),
                            style = Stroke(width = 3.dp.toPx())
                        )
                    }
                }

                OrbStyle.AURORA, OrbStyle.PLASMA -> {
                    // Dot constellation sphere
                    val dotColor = if (style == OrbStyle.AURORA) Color(0xFF2EE6A6) else Color(0xFFE63FD0)
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(dotColor.copy(alpha = 0.3f), Color.Transparent),
                            center = center,
                            radius = dynamicRadius * 1.3f
                        ),
                        radius = dynamicRadius * 1.3f,
                        center = center
                    )

                    val dotCount = 28
                    for (i in 0 until dotCount) {
                        val angle = (i * (360f / dotCount) + rotation) * (Math.PI / 180.0)
                        val r = dynamicRadius * (0.5f + (i % 5) * 0.12f)
                        val px = center.x + (r * cos(angle)).toFloat()
                        val py = center.y + (r * sin(angle)).toFloat()
                        drawCircle(
                            color = if (i % 2 == 0) dotColor else Color.White,
                            radius = (2.5f + (i % 3) * 1.5f),
                            center = Offset(px, py)
                        )
                    }
                }
            }
        }
    }
}
