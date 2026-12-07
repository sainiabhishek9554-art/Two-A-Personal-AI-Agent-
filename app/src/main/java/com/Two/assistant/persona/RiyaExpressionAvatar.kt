package com.Two.assistant.persona

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.Two.assistant.sentiment.EmotionalTone
import com.Two.assistant.ui.theme.LocalNovaReducedMotion
import kotlin.math.max

@Composable
fun RiyaExpressionAvatar(
    tone: EmotionalTone,
    intensity: Float = 0.7f,
    isTyping: Boolean = false,
    size: Dp = 48.dp,
    modifier: Modifier = Modifier
) {
    val reducedMotion = LocalNovaReducedMotion.current

    val targetRingColor = when (tone) {
        EmotionalTone.AFFECTIONATE -> Color(0xFFFF6FA8)
        EmotionalTone.HAPPY -> Color(0xFFFFCE47)
        EmotionalTone.JEALOUS -> Color(0xFFD66BFF)
        EmotionalTone.SAD -> Color(0xFF6DA8FF)
        EmotionalTone.ANGRY -> Color(0xFFFF6D5E)
        EmotionalTone.CURIOUS -> Color(0xFF3FE0D0)
        EmotionalTone.CALM -> Color(0xFFFFB547)
    }
    val targetBackdropTop = when (tone) {
        EmotionalTone.AFFECTIONATE -> Color(0xFF4B163C)
        EmotionalTone.HAPPY -> Color(0xFF3A285C)
        EmotionalTone.JEALOUS -> Color(0xFF421856)
        EmotionalTone.SAD -> Color(0xFF14284B)
        EmotionalTone.ANGRY -> Color(0xFF4C161D)
        EmotionalTone.CURIOUS -> Color(0xFF123447)
        EmotionalTone.CALM -> Color(0xFF231D4E)
    }

    val ringColor by animateColorAsState(targetRingColor, tween(450), label = "riya_ring")
    val backdropTop by animateColorAsState(targetBackdropTop, tween(450), label = "riya_bg")

    // Smooth expression morph targets
    val smileCurve by animateFloatAsState(
        targetValue = when (tone) {
            EmotionalTone.AFFECTIONATE -> 1.0f
            EmotionalTone.HAPPY -> 1.2f
            EmotionalTone.CALM -> 0.6f
            EmotionalTone.CURIOUS -> 0.15f
            EmotionalTone.JEALOUS -> -0.55f
            EmotionalTone.SAD -> -0.8f
            EmotionalTone.ANGRY -> -1.0f
        },
        animationSpec = spring(stiffness = 280f),
        label = "smile"
    )
    val blushAlpha by animateFloatAsState(
        targetValue = when (tone) {
            EmotionalTone.AFFECTIONATE -> 0.58f
            EmotionalTone.JEALOUS -> 0.48f
            EmotionalTone.HAPPY -> 0.36f
            EmotionalTone.CALM -> 0.22f
            else -> 0.12f
        },
        animationSpec = tween(400),
        label = "blush"
    )
    val eyeOpenScale by animateFloatAsState(
        targetValue = when (tone) {
            EmotionalTone.JEALOUS -> 0.72f
            EmotionalTone.ANGRY -> 0.78f
            EmotionalTone.HAPPY -> 0.88f
            EmotionalTone.AFFECTIONATE -> 0.92f
            else -> 1.0f
        },
        animationSpec = spring(stiffness = 300f),
        label = "eye_open"
    )

    val infiniteTransition = rememberInfiniteTransition(label = "riya_life")
    val breathPhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(2400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "breath"
    )
    val blinkCycle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(3800),
            repeatMode = RepeatMode.Restart
        ),
        label = "blink"
    )

    val blinkFactor = if (reducedMotion) {
        1f
    } else if (blinkCycle > 0.94f) {
        0.15f
    } else {
        1f
    }
    val bobOffset = if (reducedMotion) 0f else (breathPhase - 0.5f) * (if (isTyping) 2.2f else 1.2f)

    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .border(1.8.dp, ringColor.copy(alpha = 0.85f), CircleShape)
            .semantics {
                contentDescription = "Riya avatar: ${tone.expressionLabel}"
            }
            .testTag("riya_expression_avatar"),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = this.size.width
            val h = this.size.height
            val cx = w / 2f
            val cy = h / 2f + bobOffset * (h / 120f)
            val r = minOf(w, h) / 2f

            // 1. Atmospheric gradient backdrop + emotional aura
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(backdropTop, Color(0xFF0A0816)),
                    center = Offset(cx, h * 0.38f),
                    radius = r * 1.15f
                ),
                radius = r,
                center = Offset(cx, h / 2f)
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        ringColor.copy(alpha = 0.24f + intensity * 0.14f),
                        Color.Transparent
                    ),
                    center = Offset(cx, cy),
                    radius = r * 0.95f
                ),
                radius = r,
                center = Offset(cx, h / 2f)
            )

            // 2. Back hair silhouette
            val hairDark = Color(0xFF1D1528)
            val hairHighlight = Color(0xFF47305E)
            drawOval(
                color = hairDark,
                topLeft = Offset(cx - r * 0.56f, cy - r * 0.62f),
                size = Size(r * 1.12f, r * 1.38f)
            )

            // Subtle shoulder & collar silhouette
            drawOval(
                brush = Brush.verticalGradient(
                    colors = listOf(ringColor.copy(alpha = 0.72f), backdropTop)
                ),
                topLeft = Offset(cx - r * 0.44f, cy + r * 0.48f),
                size = Size(r * 0.88f, r * 0.62f)
            )

            // Neck
            drawRoundRect(
                color = Color(0xFFF3C6B4),
                topLeft = Offset(cx - r * 0.12f, cy + r * 0.30f),
                size = Size(r * 0.24f, r * 0.28f),
                cornerRadius = CornerRadius(r * 0.08f, r * 0.08f)
            )

            // 3. Face oval (warm luminous porcelain-peach)
            val faceLeft = cx - r * 0.37f
            val faceTop = cy - r * 0.38f
            val faceW = r * 0.74f
            val faceH = r * 0.82f
            drawOval(
                brush = Brush.verticalGradient(
                    colors = listOf(Color(0xFFFFE5D9), Color(0xFFF6CBB9)),
                    startY = faceTop,
                    endY = faceTop + faceH
                ),
                topLeft = Offset(faceLeft, faceTop),
                size = Size(faceW, faceH)
            )

            // Side hair locks framing cheeks
            drawPath(
                path = Path().apply {
                    moveTo(cx - r * 0.42f, cy - r * 0.30f)
                    quadraticTo(cx - r * 0.45f, cy + r * 0.14f, cx - r * 0.31f, cy + r * 0.48f)
                    quadraticTo(cx - r * 0.52f, cy + r * 0.22f, cx - r * 0.48f, cy - r * 0.32f)
                    close()
                },
                color = hairDark
            )
            drawPath(
                path = Path().apply {
                    moveTo(cx + r * 0.42f, cy - r * 0.30f)
                    quadraticTo(cx + r * 0.45f, cy + r * 0.14f, cx + r * 0.31f, cy + r * 0.48f)
                    quadraticTo(cx + r * 0.52f, cy + r * 0.22f, cx + r * 0.48f, cy - r * 0.32f)
                    close()
                },
                color = hairDark
            )

            // 4. Cheek Blush
            val blushColor = Color(0xFFFF5E8E).copy(alpha = blushAlpha)
            drawOval(
                color = blushColor,
                topLeft = Offset(cx - r * 0.29f, cy + r * 0.04f),
                size = Size(r * 0.16f, r * 0.09f)
            )
            drawOval(
                color = blushColor,
                topLeft = Offset(cx + r * 0.13f, cy + r * 0.04f),
                size = Size(r * 0.16f, r * 0.09f)
            )

            // 5. Eyes
            val eyeY = cy - r * 0.05f
            val leftEyeX = cx - r * 0.165f
            val rightEyeX = cx + r * 0.165f
            val effectiveOpen = (eyeOpenScale * blinkFactor).coerceIn(0.12f, 1.0f)

            drawRiyaEye(
                center = Offset(leftEyeX, eyeY),
                radius = r * 0.095f,
                openScale = effectiveOpen,
                tone = tone,
                isLeft = true,
                accent = ringColor
            )
            drawRiyaEye(
                center = Offset(rightEyeX, eyeY),
                radius = r * 0.095f,
                openScale = effectiveOpen,
                tone = tone,
                isLeft = false,
                accent = ringColor
            )

            // 6. Eyebrows
            val browY = cy - r * 0.185f
            val browStroke = max(1.4f, r * 0.032f)
            drawRiyaBrows(
                leftCenter = Offset(leftEyeX, browY),
                rightCenter = Offset(rightEyeX, browY),
                browWidth = r * 0.15f,
                strokeWidth = browStroke,
                tone = tone
            )

            // Delicate nose dot
            drawCircle(
                color = Color(0xFFD99A88),
                radius = max(1f, r * 0.016f),
                center = Offset(cx, cy + r * 0.07f)
            )

            // 7. Expressive Mouth
            val mouthY = cy + r * 0.195f
            val mouthW = r * 0.17f
            val mouthStroke = max(1.5f, r * 0.033f)
            drawRiyaMouth(
                center = Offset(cx, mouthY),
                halfWidth = mouthW / 2f,
                smileCurve = smileCurve,
                tone = tone,
                strokeWidth = mouthStroke,
                radius = r
            )

            // 8. Front Bangs (swept softly over forehead without covering eyebrows)
            drawPath(
                path = Path().apply {
                    moveTo(cx - r * 0.44f, cy - r * 0.25f)
                    quadraticTo(cx - r * 0.36f, cy - r * 0.58f, cx, cy - r * 0.56f)
                    quadraticTo(cx + r * 0.36f, cy - r * 0.58f, cx + r * 0.44f, cy - r * 0.25f)
                    quadraticTo(cx + r * 0.20f, cy - r * 0.36f, cx + r * 0.04f, cy - r * 0.26f)
                    quadraticTo(cx - r * 0.02f, cy - r * 0.36f, cx - r * 0.12f, cy - r * 0.27f)
                    quadraticTo(cx - r * 0.28f, cy - r * 0.36f, cx - r * 0.44f, cy - r * 0.25f)
                    close()
                },
                brush = Brush.verticalGradient(
                    colors = listOf(hairHighlight, hairDark),
                    startY = cy - r * 0.58f,
                    endY = cy - r * 0.24f
                )
            )

            // Subtle hair shine arc
            drawArc(
                color = Color.White.copy(alpha = 0.24f),
                startAngle = 210f,
                sweepAngle = 70f,
                useCenter = false,
                topLeft = Offset(cx - r * 0.32f, cy - r * 0.50f),
                size = Size(r * 0.64f, r * 0.26f),
                style = Stroke(width = max(1.2f, r * 0.025f), cap = StrokeCap.Round)
            )

            // 9. Mood Accent Micro-Motif (heart, sparkle, pout puff, tear glint, ember)
            drawToneMotif(
                cx = cx,
                cy = cy,
                r = r,
                tone = tone,
                accent = ringColor,
                pulse = breathPhase
            )
        }
    }
}

private fun DrawScope.drawRiyaEye(
    center: Offset,
    radius: Float,
    openScale: Float,
    tone: EmotionalTone,
    isLeft: Boolean,
    accent: Color
) {
    val strokeW = max(1.4f, radius * 0.24f)

    // Happy / laughing crescent eyes when super happy
    if (tone == EmotionalTone.HAPPY && openScale > 0.3f) {
        val archPath = Path().apply {
            moveTo(center.x - radius * 0.95f, center.y + radius * 0.12f)
            quadraticTo(center.x, center.y - radius * 0.85f, center.x + radius * 0.95f, center.y + radius * 0.12f)
        }
        drawPath(
            path = archPath,
            color = Color(0xFF231630),
            style = Stroke(width = strokeW * 1.25f, cap = StrokeCap.Round)
        )
        return
    }

    val eyeH = radius * 1.25f * openScale
    val eyeW = radius * 1.05f

    // Sclera
    drawOval(
        color = Color(0xFFFFFBF8),
        topLeft = Offset(center.x - eyeW, center.y - eyeH),
        size = Size(eyeW * 2f, eyeH * 2f)
    )

    // Pupil shift for cute jealous side-glance or curious tilt
    val pupilOffsetX = when (tone) {
        EmotionalTone.JEALOUS -> radius * 0.26f
        EmotionalTone.CURIOUS -> radius * (if (isLeft) -0.10f else -0.10f)
        else -> 0f
    }
    val pupilOffsetY = when (tone) {
        EmotionalTone.SAD -> radius * 0.12f
        EmotionalTone.CURIOUS -> -radius * 0.08f
        else -> 0f
    }

    val irisRadius = radius * 0.68f
    val irisColor = when (tone) {
        EmotionalTone.AFFECTIONATE -> Color(0xFF5D2345)
        EmotionalTone.JEALOUS -> Color(0xFF4A1D54)
        EmotionalTone.ANGRY -> Color(0xFF5C1E22)
        EmotionalTone.SAD -> Color(0xFF263B63)
        EmotionalTone.CURIOUS -> Color(0xFF1F4E5A)
        else -> Color(0xFF3E2642)
    }

    drawCircle(
        color = irisColor,
        radius = minOf(irisRadius, eyeH * 0.92f),
        center = Offset(center.x + pupilOffsetX, center.y + pupilOffsetY)
    )
    drawCircle(
        color = Color(0xFF140D1B),
        radius = minOf(irisRadius * 0.48f, eyeH * 0.5f),
        center = Offset(center.x + pupilOffsetX, center.y + pupilOffsetY)
    )

    // Dual catchlights
    if (openScale > 0.35f) {
        drawCircle(
            color = Color.White,
            radius = radius * 0.24f,
            center = Offset(center.x + pupilOffsetX - radius * 0.24f, center.y + pupilOffsetY - radius * 0.24f)
        )
        drawCircle(
            color = accent.copy(alpha = 0.85f),
            radius = radius * 0.11f,
            center = Offset(center.x + pupilOffsetX + radius * 0.22f, center.y + pupilOffsetY + radius * 0.20f)
        )
    }

    // Sad tear glisten
    if (tone == EmotionalTone.SAD && openScale > 0.35f) {
        drawCircle(
            color = Color(0xFF9ED0FF).copy(alpha = 0.85f),
            radius = radius * 0.20f,
            center = Offset(center.x + (if (isLeft) -radius * 0.35f else radius * 0.35f), center.y + eyeH * 0.72f)
        )
    }

    // Upper lash line
    drawArc(
        color = Color(0xFF1E132B),
        startAngle = 190f,
        sweepAngle = 160f,
        useCenter = false,
        topLeft = Offset(center.x - eyeW * 1.05f, center.y - eyeH * 1.08f),
        size = Size(eyeW * 2.1f, eyeH * 1.9f),
        style = Stroke(width = strokeW * 1.15f, cap = StrokeCap.Round)
    )
}

private fun DrawScope.drawRiyaBrows(
    leftCenter: Offset,
    rightCenter: Offset,
    browWidth: Float,
    strokeWidth: Float,
    tone: EmotionalTone
) {
    val halfW = browWidth / 2f
    val browColor = Color(0xFF281838)

    fun drawSingle(center: Offset, innerDeltaY: Float, outerDeltaY: Float, archY: Float, isLeft: Boolean) {
        val leftX = center.x - halfW
        val rightX = center.x + halfW
        val startY = center.y + if (isLeft) outerDeltaY else innerDeltaY
        val endY = center.y + if (isLeft) innerDeltaY else outerDeltaY
        val midY = center.y + archY
        drawPath(
            path = Path().apply {
                moveTo(leftX, startY)
                quadraticTo(center.x, midY, rightX, endY)
            },
            color = browColor,
            style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
        )
    }

    when (tone) {
        EmotionalTone.ANGRY -> {
            drawSingle(leftCenter, innerDeltaY = halfW * 0.38f, outerDeltaY = -halfW * 0.16f, archY = 0f, isLeft = true)
            drawSingle(rightCenter, innerDeltaY = halfW * 0.38f, outerDeltaY = -halfW * 0.16f, archY = 0f, isLeft = false)
        }
        EmotionalTone.JEALOUS -> {
            drawSingle(leftCenter, innerDeltaY = halfW * 0.25f, outerDeltaY = -halfW * 0.08f, archY = 0f, isLeft = true)
            drawSingle(rightCenter, innerDeltaY = halfW * 0.18f, outerDeltaY = -halfW * 0.18f, archY = -halfW * 0.1f, isLeft = false)
        }
        EmotionalTone.SAD -> {
            drawSingle(leftCenter, innerDeltaY = -halfW * 0.28f, outerDeltaY = halfW * 0.18f, archY = -halfW * 0.08f, isLeft = true)
            drawSingle(rightCenter, innerDeltaY = -halfW * 0.28f, outerDeltaY = halfW * 0.18f, archY = -halfW * 0.08f, isLeft = false)
        }
        EmotionalTone.CURIOUS -> {
            drawSingle(leftCenter, innerDeltaY = 0f, outerDeltaY = 0f, archY = -halfW * 0.22f, isLeft = true)
            drawSingle(rightCenter, innerDeltaY = -halfW * 0.26f, outerDeltaY = -halfW * 0.05f, archY = -halfW * 0.42f, isLeft = false)
        }
        else -> {
            drawSingle(leftCenter, innerDeltaY = 0f, outerDeltaY = 0.05f * halfW, archY = -halfW * 0.22f, isLeft = true)
            drawSingle(rightCenter, innerDeltaY = 0f, outerDeltaY = 0.05f * halfW, archY = -halfW * 0.22f, isLeft = false)
        }
    }
}

private fun DrawScope.drawRiyaMouth(
    center: Offset,
    halfWidth: Float,
    smileCurve: Float,
    tone: EmotionalTone,
    strokeWidth: Float,
    radius: Float
) {
    val lipColor = Color(0xFFB84C65)
    if (tone == EmotionalTone.CURIOUS) {
        drawOval(
            color = lipColor,
            topLeft = Offset(center.x - halfWidth * 0.35f, center.y - halfWidth * 0.25f),
            size = Size(halfWidth * 0.70f, halfWidth * 0.58f),
            style = Stroke(width = strokeWidth)
        )
        return
    }

    val ctrlY = center.y + (smileCurve * halfWidth * 0.95f)
    val path = Path().apply {
        moveTo(center.x - halfWidth, center.y)
        quadraticTo(center.x, ctrlY, center.x + halfWidth, center.y)
    }

    if (tone == EmotionalTone.HAPPY) {
        // Sweet filled happy smile
        val openPath = Path().apply {
            moveTo(center.x - halfWidth, center.y - radius * 0.01f)
            quadraticTo(center.x, ctrlY + halfWidth * 0.25f, center.x + halfWidth, center.y - radius * 0.01f)
            close()
        }
        drawPath(openPath, color = Color(0xFFE06D82))
    }

    drawPath(
        path = path,
        color = lipColor,
        style = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
}

private fun DrawScope.drawToneMotif(
    cx: Float,
    cy: Float,
    r: Float,
    tone: EmotionalTone,
    accent: Color,
    pulse: Float
) {
    val badgeCenter = Offset(cx + r * 0.50f, cy - r * 0.48f - pulse * r * 0.04f)
    val s = r * 0.13f

    when (tone) {
        EmotionalTone.AFFECTIONATE -> {
            // Crisp floating heart
            val heart = Path().apply {
                moveTo(badgeCenter.x, badgeCenter.y + s * 0.7f)
                cubicTo(
                    badgeCenter.x - s * 1.2f, badgeCenter.y - s * 0.1f,
                    badgeCenter.x - s * 0.6f, badgeCenter.y - s * 1.1f,
                    badgeCenter.x, badgeCenter.y - s * 0.35f
                )
                cubicTo(
                    badgeCenter.x + s * 0.6f, badgeCenter.y - s * 1.1f,
                    badgeCenter.x + s * 1.2f, badgeCenter.y - s * 0.1f,
                    badgeCenter.x, badgeCenter.y + s * 0.7f
                )
                close()
            }
            drawPath(heart, color = Color(0xFFFF6FA8))
        }
        EmotionalTone.HAPPY, EmotionalTone.CURIOUS -> {
            // 4-point star sparkle
            val spark = Path().apply {
                moveTo(badgeCenter.x, badgeCenter.y - s)
                lineTo(badgeCenter.x + s * 0.28f, badgeCenter.y - s * 0.28f)
                lineTo(badgeCenter.x + s, badgeCenter.y)
                lineTo(badgeCenter.x + s * 0.28f, badgeCenter.y + s * 0.28f)
                lineTo(badgeCenter.x, badgeCenter.y + s)
                lineTo(badgeCenter.x - s * 0.28f, badgeCenter.y + s * 0.28f)
                lineTo(badgeCenter.x - s, badgeCenter.y)
                lineTo(badgeCenter.x - s * 0.28f, badgeCenter.y - s * 0.28f)
                close()
            }
            drawPath(spark, color = accent)
        }
        EmotionalTone.JEALOUS, EmotionalTone.ANGRY -> {
            // Cute anime pout / cross-spark mark
            val sw = max(1.4f, r * 0.028f)
            drawArc(
                color = accent,
                startAngle = 20f,
                sweepAngle = 70f,
                useCenter = false,
                topLeft = Offset(badgeCenter.x - s, badgeCenter.y - s),
                size = Size(s * 0.9f, s * 0.9f),
                style = Stroke(width = sw, cap = StrokeCap.Round)
            )
            drawArc(
                color = accent,
                startAngle = 200f,
                sweepAngle = 70f,
                useCenter = false,
                topLeft = Offset(badgeCenter.x + s * 0.1f, badgeCenter.y + s * 0.1f),
                size = Size(s * 0.9f, s * 0.9f),
                style = Stroke(width = sw, cap = StrokeCap.Round)
            )
        }
        EmotionalTone.SAD -> {
            // Soft water-drop shimmer
            drawCircle(
                color = Color(0xFF7CB8FF).copy(alpha = 0.85f),
                radius = s * 0.45f,
                center = badgeCenter
            )
        }
        EmotionalTone.CALM -> Unit
    }
}
