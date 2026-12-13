package com.Two.assistant.ui.screens.call

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.Two.assistant.call.CallUrgency
import com.Two.assistant.call.LiveCallPhase
import com.Two.assistant.call.LiveCallUiState
import com.Two.assistant.ui.fx.OrbStyle
import com.Two.assistant.ui.fx.TwoOrb
import com.Two.assistant.ui.theme.LocalNovaColors
import com.Two.assistant.ui.theme.LocalNovaReducedMotion
import com.Two.assistant.voice.VoiceState
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * 4D Spatial Atmosphere:
 * Renders multi-plane volumetric auroras, vanishing-point 3D perspective floor grid,
 * and drifting depth particles driven by call activity & time.
 */
@Composable
fun LiveCallSpatialBackdrop(
    state: LiveCallUiState?,
    modifier: Modifier = Modifier
) {
    val colors = LocalNovaColors.current
    val reducedMotion = LocalNovaReducedMotion.current
    val infinite = rememberInfiniteTransition(label = "live_call_4d_backdrop")

    val phase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (reducedMotion) 24_000 else 10_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "4d_phase"
    )

    val pulse by infinite.animateFloat(
        initialValue = 0.85f,
        targetValue = 1.15f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (state?.isAiSpeaking == true) 900 else 2_400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "4d_pulse"
    )

    val primaryGlow = when {
        state == null -> colors.accent
        state.urgency == CallUrgency.URGENT -> colors.error
        state.isAiSpeaking -> colors.accent
        state.isAiListening -> colors.lagoon
        state.isAiControlling -> colors.accent
        else -> colors.lotus
    }
    val secondaryGlow = when {
        state?.urgency == CallUrgency.URGENT -> colors.accentSecondary
        state?.isAiListening == true -> colors.accent
        else -> colors.lagoon
    }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        colors.backgroundGradientTop,
                        colors.background,
                        colors.background
                    )
                )
            )
    ) {
        val w = size.width
        val h = size.height

        // 1. Volumetric 4D moving light orbs (multi-depth bokeh)
        val orb1Center = Offset(
            x = w * (0.5f + 0.16f * cos(phase)),
            y = h * (0.20f + 0.04f * sin(phase * 1.4f))
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(primaryGlow.copy(alpha = 0.24f * pulse), Color.Transparent),
                center = orb1Center,
                radius = w * 0.75f
            ),
            radius = w * 0.75f,
            center = orb1Center
        )

        val orb2Center = Offset(
            x = w * (0.25f + 0.20f * sin(phase * 0.8f)),
            y = h * (0.56f + 0.08f * cos(phase))
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(secondaryGlow.copy(alpha = 0.16f), Color.Transparent),
                center = orb2Center,
                radius = w * 0.62f
            ),
            radius = w * 0.62f,
            center = orb2Center
        )

        // 2. 3D Perspective Hologram Floor Grid (vanishing point at center-top behind orb)
        val horizonY = h * 0.44f
        val vanishX = w * 0.5f
        val bottomY = h
        val gridAlpha = if (state?.isAiControlling == true) 0.14f else 0.08f
        val gridColor = primaryGlow.copy(alpha = gridAlpha)

        val rayCount = 12
        for (i in -rayCount / 2..rayCount / 2) {
            val spread = i.toFloat() / (rayCount / 2f)
            val endX = vanishX + spread * w * 1.45f
            drawLine(
                brush = Brush.verticalGradient(
                    colors = listOf(Color.Transparent, gridColor, gridColor.copy(alpha = gridAlpha * 0.35f)),
                    startY = horizonY,
                    endY = bottomY
                ),
                start = Offset(vanishX, horizonY),
                end = Offset(endX, bottomY),
                strokeWidth = 1.dp.toPx()
            )
        }

        val depthRings = 7
        val scrollOffset = (phase / (2f * PI).toFloat())
        for (i in 0 until depthRings) {
            val rawT = ((i.toFloat() / depthRings) + scrollOffset) % 1f
            val expT = rawT * rawT // Perspective foreshortening
            val y = horizonY + (bottomY - horizonY) * expT
            val alpha = (0.04f + 0.14f * expT).coerceIn(0f, 0.20f)
            drawLine(
                color = primaryGlow.copy(alpha = alpha),
                start = Offset(0f, y),
                end = Offset(w, y),
                strokeWidth = (0.8f + expT * 0.9f).dp.toPx()
            )
        }

        // 3. Drifting 3D depth star-shards
        val shardSeeds = listOf(
            Triple(0.14f, 0.11f, 1.0f),
            Triple(0.86f, 0.15f, 1.4f),
            Triple(0.22f, 0.34f, 0.8f),
            Triple(0.79f, 0.29f, 1.2f),
            Triple(0.10f, 0.68f, 1.1f),
            Triple(0.90f, 0.62f, 1.3f),
            Triple(0.38f, 0.84f, 0.9f),
            Triple(0.66f, 0.78f, 1.5f)
        )
        shardSeeds.forEachIndexed { idx, (sx, sy, depth) ->
            val driftX = sin(phase * depth + idx) * 8.dp.toPx()
            val driftY = cos(phase * depth + idx * 0.7f) * 6.dp.toPx()
            val center = Offset(w * sx + driftX, h * sy + driftY)
            drawCircle(
                color = Color.White.copy(alpha = 0.22f + 0.12f * depth),
                radius = (1.2f * depth).dp.toPx(),
                center = center
            )
        }
    }
}

/**
 * 3D Beveled Holographic Glass Panel with specular top-left rim light & ambient shadow.
 */
@Composable
fun HologramGlassCard(
    modifier: Modifier = Modifier,
    glowColor: Color = LocalNovaColors.current.accent,
    cornerRadius: Dp = 24.dp,
    contentPadding: Dp = 14.dp,
    tiltDegreesX: Float = 0f,
    content: @Composable BoxScope.() -> Unit
) {
    val colors = LocalNovaColors.current
    val shape = RoundedCornerShape(cornerRadius)

    Box(
        modifier = modifier
            .graphicsLayer {
                cameraDistance = 14f * density
                rotationX = tiltDegreesX
            }
            .shadow(
                elevation = 14.dp,
                shape = shape,
                ambientColor = glowColor.copy(alpha = 0.38f),
                spotColor = glowColor.copy(alpha = 0.45f)
            )
            .clip(shape)
            .background(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        colors.surfaceRaised.copy(alpha = 0.86f),
                        colors.surface.copy(alpha = 0.92f)
                    )
                )
            )
            .border(
                width = 1.2.dp,
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.34f),
                        glowColor.copy(alpha = 0.35f),
                        colors.rimLight.copy(alpha = 0.16f)
                    )
                ),
                shape = shape
            )
            .padding(contentPadding),
        content = content
    )
}

/**
 * 3D/4D Centerpiece Holographic Call Stage:
 * Combines interactive 3D Solaris Orb, tilted gyroscopic radar ellipses,
 * reactive live voice wave arc, and floating status core.
 */
@Composable
fun HolographicCallCore(
    state: LiveCallUiState,
    modifier: Modifier = Modifier
) {
    val colors = LocalNovaColors.current
    val reducedMotion = LocalNovaReducedMotion.current
    val infinite = rememberInfiniteTransition(label = "call_core_4d")

    val orbitAngle by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (reducedMotion) 20_000 else 6_500, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "orbit_angle"
    )

    val waveEnergy by infinite.animateFloat(
        initialValue = 0.15f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 680, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "wave_energy"
    )

    val tiltBreath by infinite.animateFloat(
        initialValue = -2.2f,
        targetValue = 2.2f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3_400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "tilt_breath"
    )

    val orbVoiceState = when {
        state.urgency == CallUrgency.URGENT -> VoiceState.ERROR
        state.phase == LiveCallPhase.DISCONNECTED -> VoiceState.IDLE
        state.isAiSpeaking -> VoiceState.SPEAKING
        state.isAiListening -> VoiceState.LISTENING
        state.phase == LiveCallPhase.RINGING -> VoiceState.WAKE
        state.isAiControlling -> VoiceState.ACTING
        else -> VoiceState.IDLE
    }

    val targetAmp = when {
        state.isAiSpeaking -> 0.85f * waveEnergy
        state.isAiListening -> 0.55f * waveEnergy
        state.phase == LiveCallPhase.RINGING -> 0.45f * waveEnergy
        else -> 0.12f
    }
    val smoothAmp by animateFloatAsState(
        targetValue = targetAmp,
        animationSpec = spring(stiffness = 220f),
        label = "smooth_amp"
    )

    val ringColor = when {
        state.urgency == CallUrgency.URGENT -> colors.error
        state.isAiSpeaking -> colors.accent
        state.isAiListening -> colors.lagoon
        state.callerIntentBadge.contains("Special", ignoreCase = true) -> colors.success
        else -> colors.lotus
    }

    Box(
        modifier = modifier
            .size(168.dp)
            .graphicsLayer {
                cameraDistance = 12f * density
                rotationX = if (reducedMotion) 0f else tiltBreath
            },
        contentAlignment = Alignment.Center
    ) {
        // Outer tilted 3D gyroscopic radar ellipses + pulsing sonar rings
        Canvas(modifier = Modifier.fillMaxSize()) {
            val c = Offset(size.width / 2f, size.height / 2f)
            val r = size.minDimension * 0.46f

            // Sonar pulse aura
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(ringColor.copy(alpha = 0.25f + smoothAmp * 0.15f), Color.Transparent),
                    center = c,
                    radius = r * 1.15f
                ),
                radius = r * 1.15f,
                center = c
            )

            // Tilted 3D Ellipse #1
            rotate(degrees = orbitAngle, pivot = c) {
                drawOval(
                    brush = Brush.sweepGradient(
                        colors = listOf(
                            Color.Transparent,
                            ringColor.copy(alpha = 0.72f),
                            Color.White.copy(alpha = 0.5f),
                            Color.Transparent
                        ),
                        center = c
                    ),
                    topLeft = Offset(c.x - r, c.y - r * 0.42f),
                    size = androidx.compose.ui.geometry.Size(r * 2f, r * 0.84f),
                    style = Stroke(width = 1.6.dp.toPx())
                )
            }

            // Counter-tilted 3D Ellipse #2
            rotate(degrees = -orbitAngle * 0.75f + 60f, pivot = c) {
                drawOval(
                    brush = Brush.sweepGradient(
                        colors = listOf(
                            Color.Transparent,
                            colors.lagoon.copy(alpha = 0.55f),
                            Color.Transparent
                        ),
                        center = c
                    ),
                    topLeft = Offset(c.x - r * 0.92f, c.y - r * 0.34f),
                    size = androidx.compose.ui.geometry.Size(r * 1.84f, r * 0.68f),
                    style = Stroke(width = 1.2.dp.toPx())
                )
            }

            // Orbiting beacon sphere on ring
            val rad = (orbitAngle * PI / 180.0)
            val bx = c.x + (r * 0.94f * cos(rad)).toFloat()
            val by = c.y + (r * 0.40f * sin(rad)).toFloat()
            drawCircle(
                color = Color.White.copy(alpha = 0.95f),
                radius = 3.2.dp.toPx(),
                center = Offset(bx, by)
            )
        }

        // Interactive 3D Solaris Holographic Core
        TwoOrb(
            state = orbVoiceState,
            style = if (state.isAiControlling) OrbStyle.SOLARIS else OrbStyle.PEARL,
            amplitude = smoothAmp,
            size = 132.dp
        )

        // Floating center glass core badge when Manual or Special
        if (!state.isAiControlling) {
            Box(
                modifier = Modifier
                    .size(54.dp)
                    .clip(CircleShape)
                    .background(colors.surface.copy(alpha = 0.72f))
                    .border(1.2.dp, Color.White.copy(alpha = 0.4f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (state.callerIntentBadge.contains("Special", ignoreCase = true)) {
                        Icons.Default.VerifiedUser
                    } else {
                        Icons.Default.Person
                    },
                    contentDescription = "Caller",
                    tint = Color.White,
                    modifier = Modifier.size(28.dp)
                )
            }
        } else {
            // Subtle floating center spark pill at bottom of orb
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 4.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.background.copy(alpha = 0.85f))
                    .border(1.dp, ringColor.copy(alpha = 0.65f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 8.dp, vertical = 2.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Default.AutoAwesome,
                        contentDescription = null,
                        tint = ringColor,
                        modifier = Modifier.size(11.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (state.isAiSpeaking) "SPEAKING" else if (state.isAiListening) "LISTENING" else "TWO 3D AI",
                        fontSize = 9.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = ringColor,
                        letterSpacing = 0.8.sp
                    )
                }
            }
        }
    }
}

/**
 * Animated 5-bar mini hologram spectrum visualizer for Transcript header.
 */
@Composable
fun MiniSpectrumWave(
    active: Boolean,
    color: Color,
    modifier: Modifier = Modifier
) {
    val infinite = rememberInfiniteTransition(label = "spectrum")
    val t by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1_100, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "spec_t"
    )
    Canvas(modifier = modifier.size(width = 24.dp, height = 14.dp)) {
        val barCount = 5
        val spacing = size.width / barCount
        for (i in 0 until barCount) {
            val hRatio = if (active) {
                0.28f + 0.72f * abs(sin(t + i * 0.9f))
            } else {
                0.22f
            }
            val barH = size.height * hRatio
            val x = spacing * i + spacing * 0.5f
            drawLine(
                color = color,
                start = Offset(x, (size.height - barH) / 2f),
                end = Offset(x, (size.height + barH) / 2f),
                strokeWidth = 2.2.dp.toPx(),
                cap = StrokeCap.Round
            )
        }
    }
}

/**
 * 3D Tactile Glass Sphere Control Button with press physics & specular bevel.
 */
@Composable
fun HologramRoundControl(
    icon: ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    val colors = LocalNovaColors.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.91f else 1f,
        animationSpec = spring(stiffness = 480f),
        label = "ctrl_scale"
    )
    val glowColor = if (active) colors.accent else colors.rimLight

    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .size(58.dp)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .shadow(
                    elevation = if (active) 14.dp else 6.dp,
                    shape = CircleShape,
                    ambientColor = glowColor.copy(alpha = 0.55f),
                    spotColor = glowColor.copy(alpha = 0.65f)
                )
                .clip(CircleShape)
                .background(
                    brush = if (active) {
                        Brush.verticalGradient(listOf(colors.accent, colors.accentSecondary))
                    } else {
                        Brush.verticalGradient(listOf(colors.surfaceRaised, colors.surface))
                    }
                )
                .border(
                    width = 1.3.dp,
                    brush = Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = if (active) 0.55f else 0.30f),
                            glowColor.copy(alpha = 0.25f)
                        )
                    ),
                    shape = CircleShape
                )
                .clickable(
                    interactionSource = interactionSource,
                    indication = null
                ) { onClick() }
                .testTag(testTag),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                icon,
                contentDescription = label,
                tint = if (active) colors.onAccent else colors.textPrimary,
                modifier = Modifier.size(24.dp)
            )
        }
        Spacer(modifier = Modifier.height(5.dp))
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
            color = if (active) colors.accent else colors.textSecondary
        )
    }
}

/**
 * 3D Glowing Pulsing End-Call Sphere.
 */
@Composable
fun HologramHangupSphere(
    onClick: () -> Unit,
    testTag: String
) {
    val colors = LocalNovaColors.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.90f else 1f,
        animationSpec = spring(stiffness = 500f),
        label = "hangup_scale"
    )
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .shadow(
                    elevation = 16.dp,
                    shape = CircleShape,
                    ambientColor = colors.error.copy(alpha = 0.7f),
                    spotColor = colors.error.copy(alpha = 0.85f)
                )
                .clip(CircleShape)
                .background(
                    Brush.verticalGradient(
                        listOf(
                            colors.error,
                            Color(0xFFC62839)
                        )
                    )
                )
                .border(
                    width = 1.4.dp,
                    brush = Brush.verticalGradient(
                        listOf(Color.White.copy(alpha = 0.5f), Color.Transparent)
                    ),
                    shape = CircleShape
                )
                .clickable(
                    interactionSource = interactionSource,
                    indication = null
                ) { onClick() }
                .testTag(testTag),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Default.CallEnd,
                contentDescription = "End call",
                tint = Color.White,
                modifier = Modifier.size(28.dp)
            )
        }
        Spacer(modifier = Modifier.height(5.dp))
        Text("End", fontSize = 11.sp, color = colors.error, fontWeight = FontWeight.SemiBold)
    }
}

/**
 * 3D Beveled Glass Primary/Secondary Action Bar for Live Call controls.
 */
@Composable
fun HologramActionPillButton(
    text: String,
    icon: ImageVector,
    primary: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    testTag: String
) {
    val colors = LocalNovaColors.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1f,
        animationSpec = spring(stiffness = 460f),
        label = "pill_scale"
    )
    val shape = RoundedCornerShape(22.dp)
    val glow = if (primary) colors.accent else colors.lagoon

    Box(
        modifier = modifier
            .defaultMinSize(minHeight = 50.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .shadow(
                elevation = if (primary) 14.dp else 6.dp,
                shape = shape,
                ambientColor = glow.copy(alpha = 0.45f),
                spotColor = glow.copy(alpha = 0.55f)
            )
            .clip(shape)
            .background(
                brush = if (primary) {
                    Brush.horizontalGradient(listOf(colors.accent, colors.accentSecondary))
                } else {
                    Brush.verticalGradient(listOf(colors.surfaceRaised, colors.surface))
                }
            )
            .border(
                width = 1.2.dp,
                brush = Brush.verticalGradient(
                    listOf(
                        Color.White.copy(alpha = if (primary) 0.5f else 0.28f),
                        glow.copy(alpha = 0.3f)
                    )
                ),
                shape = shape
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null
            ) { onClick() }
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = if (primary) colors.onAccent else colors.textPrimary,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = text,
                color = if (primary) colors.onAccent else colors.textPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}
