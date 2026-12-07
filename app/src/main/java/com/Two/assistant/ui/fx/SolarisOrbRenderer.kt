package com.Two.assistant.ui.fx

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import com.Two.assistant.voice.VoiceState
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

internal class SolarisOrbEngine {
    data class ProjectedPoint(
        val x: Float,
        val y: Float,
        val z: Float,
        val scale: Float
    )

    private data class RingSpec(
        val radiusScale: Float,
        val tiltX: Float,
        val tiltY: Float,
        val speed: Float,
        val segments: Int,
        val gapRatio: Float,
        val hasTicks: Boolean,
        val hasDoubleRail: Boolean,
        val baseThickness: Float
    )

    private data class SpokeSpec(
        val theta: Float,
        val phi: Float,
        val radiusScale: Float,
        val isPrimaryBeam: Boolean,
        val pulsePhase: Float,
        val speedFactor: Float
    )

    private data class ShardSpec(
        val theta: Float,
        val phi: Float,
        val radiusScale: Float,
        val tangentAngle: Float,
        val lengthScale: Float,
        val hasBracket: Boolean,
        val speedFactor: Float
    )

    private data class ParticleSpec(
        val theta: Float,
        val phi: Float,
        val radiusScale: Float,
        val speed: Float,
        val sizeFactor: Float,
        val isBokeh: Boolean,
        val isStarGlint: Boolean,
        val phase: Float
    )

    private val ringSpecs = listOf(
        // Outer equatorial tech ring with caliper ticks & segmented arcs
        RingSpec(1.03f, 0.28f, -0.18f, 0.24f, 10, 0.22f, hasTicks = true, hasDoubleRail = true, baseThickness = 1.6f),
        // Steep diagonal gyroscope lattice
        RingSpec(0.92f, -0.88f, 0.54f, -0.37f, 8, 0.26f, hasTicks = true, hasDoubleRail = true, baseThickness = 1.45f),
        // Counter-rotating mid wireframe cage
        RingSpec(0.80f, 0.96f, 0.72f, 0.49f, 7, 0.28f, hasTicks = false, hasDoubleRail = true, baseThickness = 1.25f),
        // Tilted telemetry horizon ring
        RingSpec(0.66f, -0.34f, -0.92f, -0.63f, 6, 0.30f, hasTicks = true, hasDoubleRail = false, baseThickness = 1.15f),
        // Fast inner gyro ring surrounding core
        RingSpec(0.46f, 1.18f, -0.42f, 0.95f, 5, 0.24f, hasTicks = false, hasDoubleRail = false, baseThickness = 1.1f)
    )

    private val spokes: List<SpokeSpec> = List(22) { idx ->
        val golden = 2.3999632f * idx
        val zNorm = 1f - (2f * (idx + 0.5f) / 22f)
        val phi = kotlin.math.acos(zNorm.coerceIn(-1f, 1f))
        SpokeSpec(
            theta = golden,
            phi = phi,
            radiusScale = if (idx < 9) 1.06f else 0.78f + (idx % 4) * 0.08f,
            isPrimaryBeam = idx < 9,
            pulsePhase = idx * 0.73f,
            speedFactor = if (idx % 2 == 0) 0.16f else -0.12f
        )
    }

    private val shards: List<ShardSpec> = List(54) { idx ->
        val golden = 2.3999632f * (idx + 7)
        val zNorm = 1f - (2f * (idx + 0.5f) / 54f)
        val phi = kotlin.math.acos(zNorm.coerceIn(-1f, 1f))
        ShardSpec(
            theta = golden,
            phi = phi,
            radiusScale = 0.78f + ((idx * 17) % 10) * 0.036f,
            tangentAngle = ((idx * 47) % 360) * (PI.toFloat() / 180f),
            lengthScale = 0.065f + (idx % 5) * 0.022f,
            hasBracket = idx % 3 == 0,
            speedFactor = if (idx % 2 == 0) 0.21f else -0.17f
        )
    }

    private val particles: List<ParticleSpec> = List(74) { idx ->
        val golden = 2.3999632f * (idx + 19)
        val zNorm = 1f - (2f * (idx + 0.5f) / 74f)
        val phi = kotlin.math.acos(zNorm.coerceIn(-1f, 1f))
        val isBokeh = idx < 18
        ParticleSpec(
            theta = golden,
            phi = phi,
            radiusScale = if (isBokeh) 0.58f + (idx % 6) * 0.12f else 0.36f + (idx % 9) * 0.09f,
            speed = (0.18f + (idx % 7) * 0.065f) * if (idx % 2 == 0) 1f else -1f,
            sizeFactor = if (isBokeh) 0.032f + (idx % 4) * 0.018f else 0.006f + (idx % 3) * 0.0045f,
            isBokeh = isBokeh,
            isStarGlint = !isBokeh && idx % 9 == 0,
            phase = idx * 0.61f
        )
    }

    private val reusablePath = Path()

    private fun project(
        x: Float,
        y: Float,
        z: Float,
        yaw: Float,
        pitch: Float,
        center: Offset,
        focalLength: Float
    ): ProjectedPoint {
        // Rotate Y (yaw)
        val cy = cos(yaw)
        val sy = sin(yaw)
        val x1 = x * cy + z * sy
        val z1 = -x * sy + z * cy

        // Rotate X (pitch)
        val cp = cos(pitch)
        val sp = sin(pitch)
        val y2 = y * cp - z1 * sp
        val z2 = y * sp + z1 * cp

        val denom = (focalLength - z2).coerceAtLeast(focalLength * 0.28f)
        val persp = focalLength / denom
        return ProjectedPoint(
            x = center.x + x1 * persp,
            y = center.y + y2 * persp,
            z = z2,
            scale = persp
        )
    }

    private fun rotateTilt(x: Float, y: Float, z: Float, tiltX: Float, tiltY: Float): Triple<Float, Float, Float> {
        val cx = cos(tiltX)
        val sx = sin(tiltX)
        val y1 = y * cx - z * sx
        val z1 = y * sx + z * cx

        val cy = cos(tiltY)
        val sy = sin(tiltY)
        val x2 = x * cy + z1 * sy
        val z2 = -x * sy + z1 * cy
        return Triple(x2, y1, z2)
    }

    fun draw(
        scope: DrawScope,
        center: Offset,
        baseRadius: Float,
        timeSec: Float,
        amplitude: Float,
        dragAngleX: Float,
        dragAngleY: Float,
        state: VoiceState
    ) = with(scope) {
        val amp = amplitude.coerceIn(0f, 1f)
        val stateSpeed = when (state) {
            VoiceState.SPEAKING -> 1.55f + amp * 1.1f
            VoiceState.THINKING -> 2.15f
            VoiceState.ACTING -> 1.85f
            VoiceState.LISTENING -> 1.25f
            VoiceState.WAKE -> 1.6f
            VoiceState.MUTED -> 0.45f
            VoiceState.ERROR -> 0.85f
            else -> 1.0f
        }
        val effectiveTime = timeSec * stateSpeed
        val breathe = 1f + 0.032f * sin(timeSec * 2.1f) + amp * 0.14f
        val R = baseRadius * breathe
        val focal = R * 3.15f
        val pxScale = (R / 150f).coerceIn(0.32f, 2.2f)

        // State-tuned palette anchored around the signature golden holographic amber
        val (hotWhite, primaryGold, deepAmber, accentRim) = when (state) {
            VoiceState.ERROR -> listOf(Color(0xFFFFECE6), Color(0xFFFF6E40), Color(0xFFA82010), Color(0xFFFF3B30))
            VoiceState.MUTED -> listOf(Color(0xFFE6D4B8), Color(0xFFB38446), Color(0xFF523212), Color(0xFF7D5A2D))
            VoiceState.LISTENING -> listOf(Color(0xFFFFFCEB), Color(0xFFFFCC4D), Color(0xFFD96B0C), Color(0xFFFFE082))
            VoiceState.SPEAKING -> listOf(Color(0xFFFFFFFF), Color(0xFFFFD147), Color(0xFFE66A00), Color(0xFFFFEA8A))
            else -> listOf(Color(0xFFFFF8DF), Color(0xFFFFBA33), Color(0xFFC95506), Color(0xFFFFDC75))
        }
        val globalAlpha = if (state == VoiceState.MUTED) 0.58f else 1f

        val globalYaw = (dragAngleX * PI.toFloat() / 180f) + effectiveTime * 0.14f
        val globalPitch = (dragAngleY * PI.toFloat() / 180f) + 0.24f * sin(effectiveTime * 0.29f)

        // =========================================================================
        // LAYER 1: Deep Atmospheric Amber Nebula & Ambient Solar Glow
        // =========================================================================
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    primaryGold.copy(alpha = (0.34f + amp * 0.18f) * globalAlpha),
                    deepAmber.copy(alpha = (0.18f + amp * 0.08f) * globalAlpha),
                    Color(0xFF2B1100).copy(alpha = 0.08f * globalAlpha),
                    Color.Transparent
                ),
                center = center,
                radius = R * 1.48f
            ),
            radius = R * 1.48f,
            center = center
        )

        // =========================================================================
        // LAYER 2: Back-Hemisphere Out-of-Focus Bokeh & Volumetric Depth Clouds
        // =========================================================================
        for (p in particles) {
            val curTheta = p.theta + effectiveTime * p.speed + sin(effectiveTime * 0.5f + p.phase) * 0.15f
            val curPhi = p.phi + cos(effectiveTime * 0.35f + p.phase) * 0.08f
            val r3d = R * p.radiusScale
            val rawX = r3d * sin(curPhi) * cos(curTheta)
            val rawY = r3d * cos(curPhi)
            val rawZ = r3d * sin(curPhi) * sin(curTheta)
            val pt = project(rawX, rawY, rawZ, globalYaw, globalPitch, center, focal)
            if (pt.z < 0f && p.isBokeh) {
                val depthFactor = ((pt.z + R) / R).coerceIn(0.15f, 1f)
                val bRad = R * p.sizeFactor * pt.scale * 1.55f
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            primaryGold.copy(alpha = 0.22f * depthFactor * globalAlpha),
                            deepAmber.copy(alpha = 0.08f * depthFactor * globalAlpha),
                            Color.Transparent
                        ),
                        center = Offset(pt.x, pt.y),
                        radius = bRad * 1.8f
                    ),
                    radius = bRad * 1.8f,
                    center = Offset(pt.x, pt.y)
                )
            }
        }

        // =========================================================================
        // LAYER 3: Back-Hemisphere (z < 0) 3D Gyroscopic Rings & Wireframe Lattice
        // =========================================================================
        draw3DRingsHemisphere(
            drawBack = true,
            center = center,
            radius = R,
            focal = focal,
            effectiveTime = effectiveTime,
            globalYaw = globalYaw,
            globalPitch = globalPitch,
            pxScale = pxScale,
            hotWhite = hotWhite,
            primaryGold = primaryGold,
            deepAmber = deepAmber,
            globalAlpha = globalAlpha
        )

        // =========================================================================
        // LAYER 4: Outer 3D Surface Tech-Shards & Micro-Circuit Brackets
        // =========================================================================
        for (sh in shards) {
            val tAngle = sh.theta + effectiveTime * sh.speedFactor
            val r3d = R * sh.radiusScale
            val cx = r3d * sin(sh.phi) * cos(tAngle)
            val cy = r3d * cos(sh.phi)
            val cz = r3d * sin(sh.phi) * sin(tAngle)

            // Tangent basis vectors on the sphere for local circuit orientation
            val t1x = -sin(tAngle)
            val t1y = 0f
            val t1z = cos(tAngle)
            val t2x = cos(sh.phi) * cos(tAngle)
            val t2y = -sin(sh.phi)
            val t2z = cos(sh.phi) * sin(tAngle)

            val ca = cos(sh.tangentAngle)
            val sa = sin(sh.tangentAngle)
            val segLen = R * sh.lengthScale
            val dx = (t1x * ca + t2x * sa) * segLen
            val dy = (t1y * ca + t2y * sa) * segLen
            val dz = (t1z * ca + t2z * sa) * segLen

            val pA = project(cx - dx, cy - dy, cz - dz, globalYaw, globalPitch, center, focal)
            val pB = project(cx + dx, cy + dy, cz + dz, globalYaw, globalPitch, center, focal)

            val frontness = ((pA.z + pB.z) * 0.5f / R).coerceIn(-1f, 1f)
            val alpha = if (frontness >= 0f) {
                (0.42f + 0.52f * frontness) * globalAlpha
            } else {
                (0.14f + 0.16f * (1f + frontness)) * globalAlpha
            }
            val color = if (frontness > 0.35f) accentRim else if (frontness > 0f) primaryGold else deepAmber
            val width = (if (frontness > 0f) 1.35f else 0.9f) * pxScale

            drawLine(
                color = color.copy(alpha = alpha),
                start = Offset(pA.x, pA.y),
                end = Offset(pB.x, pB.y),
                strokeWidth = width,
                cap = StrokeCap.Round,
                blendMode = BlendMode.Plus
            )

            if (sh.hasBracket && frontness > -0.2f) {
                // Orthogonal micro-circuit elbow hook
                val ex = (t2x * ca - t1x * sa) * (segLen * 0.55f)
                val ey = (t2y * ca - t1y * sa) * (segLen * 0.55f)
                val ez = (t2z * ca - t1z * sa) * (segLen * 0.55f)
                val pC = project(cx + dx + ex, cy + dy + ey, cz + dz + ez, globalYaw, globalPitch, center, focal)
                drawLine(
                    color = hotWhite.copy(alpha = alpha * 0.85f),
                    start = Offset(pB.x, pB.y),
                    end = Offset(pC.x, pC.y),
                    strokeWidth = width * 0.85f,
                    cap = StrokeCap.Round,
                    blendMode = BlendMode.Plus
                )
            }
        }

        // =========================================================================
        // LAYER 5: Volumetric Radial Light Spokes & Traveling Energy Pulses
        // =========================================================================
        val coreParallax = project(0f, 0f, R * 0.04f, globalYaw, globalPitch, center, focal)
        val coreCenter = Offset(coreParallax.x, coreParallax.y)
        val coreRingRadius = R * (0.195f + amp * 0.045f)

        for (sp in spokes) {
            val tAngle = sp.theta + effectiveTime * sp.speedFactor
            val rOuter = R * sp.radiusScale
            val ox = rOuter * sin(sp.phi) * cos(tAngle)
            val oy = rOuter * cos(sp.phi)
            val oz = rOuter * sin(sp.phi) * sin(tAngle)
            val outerPt = project(ox, oy, oz, globalYaw, globalPitch, center, focal)

            val dx = outerPt.x - coreCenter.x
            val dy = outerPt.y - coreCenter.y
            val dist = sqrt(dx * dx + dy * dy).coerceAtLeast(1f)
            val ux = dx / dist
            val uy = dy / dist
            val nx = -uy
            val ny = ux

            val startPt = Offset(
                coreCenter.x + ux * (coreRingRadius * 1.02f),
                coreCenter.y + uy * (coreRingRadius * 1.02f)
            )
            val endPt = Offset(outerPt.x, outerPt.y)

            val depthWeight = ((outerPt.z / R) * 0.5f + 0.5f).coerceIn(0.25f, 1f)
            val beamPulse = 0.65f + 0.35f * sin(effectiveTime * 2.8f + sp.pulsePhase) + amp * 0.35f

            if (sp.isPrimaryBeam) {
                // Wide soft volumetric flare beam
                drawLine(
                    brush = Brush.linearGradient(
                        colors = listOf(
                            primaryGold.copy(alpha = 0.38f * beamPulse * depthWeight * globalAlpha),
                            deepAmber.copy(alpha = 0.14f * depthWeight * globalAlpha),
                            Color.Transparent
                        ),
                        start = startPt,
                        end = endPt
                    ),
                    start = startPt,
                    end = endPt,
                    strokeWidth = 6.5f * pxScale,
                    cap = StrokeCap.Round,
                    blendMode = BlendMode.Plus
                )

                // Twin converging wireframe laser rails (matching V-rays in reference image)
                val spreadOuter = 5.5f * pxScale * outerPt.scale
                val spreadInner = 1.6f * pxScale
                for (sign in listOf(-1f, 1f)) {
                    val railStart = Offset(startPt.x + nx * spreadInner * sign, startPt.y + ny * spreadInner * sign)
                    val railEnd = Offset(endPt.x + nx * spreadOuter * sign, endPt.y + ny * spreadOuter * sign)
                    drawLine(
                        brush = Brush.linearGradient(
                            colors = listOf(
                                hotWhite.copy(alpha = 0.85f * depthWeight * globalAlpha),
                                primaryGold.copy(alpha = 0.55f * depthWeight * globalAlpha),
                                deepAmber.copy(alpha = 0.08f * globalAlpha)
                            ),
                            start = railStart,
                            end = railEnd
                        ),
                        start = railStart,
                        end = railEnd,
                        strokeWidth = 1.15f * pxScale,
                        cap = StrokeCap.Round,
                        blendMode = BlendMode.Plus
                    )
                }

                // Traveling energy packet racing along the spoke
                val packetT = ((effectiveTime * 0.65f + sp.pulsePhase) % 1f + 1f) % 1f
                val px = startPt.x + (endPt.x - startPt.x) * packetT
                val py = startPt.y + (endPt.y - startPt.y) * packetT
                drawCircle(
                    color = hotWhite.copy(alpha = (1f - packetT) * 0.9f * depthWeight * globalAlpha),
                    radius = 2.4f * pxScale,
                    center = Offset(px, py),
                    blendMode = BlendMode.Plus
                )
            } else {
                // Fine jagged neural/lightning filament bridging mid-shell
                val midT = 0.52f
                val jitter = (R * 0.045f) * sin(effectiveTime * 5.2f + sp.pulsePhase)
                val midX = startPt.x + dx * midT + nx * jitter
                val midY = startPt.y + dy * midT + ny * jitter
                reusablePath.reset()
                reusablePath.moveTo(startPt.x, startPt.y)
                reusablePath.lineTo(midX, midY)
                reusablePath.lineTo(endPt.x, endPt.y)
                drawPath(
                    path = reusablePath,
                    color = primaryGold.copy(alpha = 0.36f * beamPulse * depthWeight * globalAlpha),
                    style = Stroke(width = 1.0f * pxScale, cap = StrokeCap.Round, join = StrokeJoin.Round),
                    blendMode = BlendMode.Plus
                )
            }
        }

        // =========================================================================
        // LAYER 6: Iconic Central Glowing Double-Ring Optical Torus Aperture
        // =========================================================================
        // Warm molten backlight around central lens
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    hotWhite.copy(alpha = (0.38f + amp * 0.24f) * globalAlpha),
                    primaryGold.copy(alpha = (0.48f + amp * 0.22f) * globalAlpha),
                    deepAmber.copy(alpha = 0.22f * globalAlpha),
                    Color.Transparent
                ),
                center = coreCenter,
                radius = coreRingRadius * 2.35f
            ),
            radius = coreRingRadius * 2.35f,
            center = coreCenter,
            blendMode = BlendMode.Plus
        )

        // Deep obsidian optical void inside the aperture (makes the golden torus pop like the reference)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color(0xFF0A0400).copy(alpha = 0.94f),
                    Color(0xFF1E0B00).copy(alpha = 0.85f),
                    primaryGold.copy(alpha = 0.22f * globalAlpha)
                ),
                center = coreCenter,
                radius = coreRingRadius * 0.96f
            ),
            radius = coreRingRadius * 0.96f,
            center = coreCenter
        )

        // Outer fiery torus halo ring
        drawCircle(
            color = deepAmber.copy(alpha = (0.68f + amp * 0.25f) * globalAlpha),
            radius = coreRingRadius * 1.24f,
            center = coreCenter,
            style = Stroke(width = 5.5f * pxScale),
            blendMode = BlendMode.Plus
        )

        // Primary blazing molten gold torus ring
        drawCircle(
            brush = Brush.sweepGradient(
                colors = listOf(hotWhite, primaryGold, deepAmber, hotWhite, primaryGold),
                center = coreCenter
            ),
            radius = coreRingRadius,
            center = coreCenter,
            style = Stroke(width = (3.4f + amp * 1.4f) * pxScale),
            blendMode = BlendMode.Plus
        )

        // Inner incandescent hairline lip
        drawCircle(
            color = hotWhite.copy(alpha = (0.90f + amp * 0.1f) * globalAlpha),
            radius = coreRingRadius * 0.86f,
            center = coreCenter,
            style = Stroke(width = 1.35f * pxScale),
            blendMode = BlendMode.Plus
        )

        // Precision rotating iris reticle ticks inside the core rim
        val tickCount = 16
        for (k in 0 until tickCount) {
            val a = (k * (2f * PI.toFloat() / tickCount)) - effectiveTime * 0.85f
            val rIn = coreRingRadius * 0.72f
            val rOut = coreRingRadius * (if (k % 4 == 0) 1.36f else 0.84f)
            drawLine(
                color = if (k % 4 == 0) hotWhite.copy(alpha = 0.8f * globalAlpha) else primaryGold.copy(alpha = 0.55f * globalAlpha),
                start = Offset(coreCenter.x + cos(a) * rIn, coreCenter.y + sin(a) * rIn),
                end = Offset(coreCenter.x + cos(a) * rOut, coreCenter.y + sin(a) * rOut),
                strokeWidth = (if (k % 4 == 0) 1.4f else 0.9f) * pxScale,
                cap = StrokeCap.Round,
                blendMode = BlendMode.Plus
            )
        }

        // Voice shockwave ripples radiating from the core during SPEAKING / WAKE
        if (state == VoiceState.SPEAKING || state == VoiceState.WAKE || amp > 0.15f) {
            for (w in 0..1) {
                val waveProg = ((timeSec * 1.35f + w * 0.5f) % 1f)
                val waveRad = coreRingRadius + waveProg * (R * 0.78f)
                val waveAlpha = (1f - waveProg) * (0.35f + amp * 0.35f) * globalAlpha
                drawCircle(
                    color = accentRim.copy(alpha = waveAlpha),
                    radius = waveRad,
                    center = coreCenter,
                    style = Stroke(width = (2.0f * (1f - waveProg) + 0.5f) * pxScale),
                    blendMode = BlendMode.Plus
                )
            }
        }

        // =========================================================================
        // LAYER 7: Front-Hemisphere (z >= 0) Crisp 3D Gyroscopic Rings & Lattice
        // =========================================================================
        draw3DRingsHemisphere(
            drawBack = false,
            center = center,
            radius = R,
            focal = focal,
            effectiveTime = effectiveTime,
            globalYaw = globalYaw,
            globalPitch = globalPitch,
            pxScale = pxScale,
            hotWhite = hotWhite,
            primaryGold = primaryGold,
            deepAmber = deepAmber,
            globalAlpha = globalAlpha
        )

        // =========================================================================
        // LAYER 8: Foreground Sparks, Soft Macro Bokeh, & 4-Point Lens Star Glints
        // =========================================================================
        for (p in particles) {
            val curTheta = p.theta + effectiveTime * p.speed + sin(effectiveTime * 0.5f + p.phase) * 0.15f
            val curPhi = p.phi + cos(effectiveTime * 0.35f + p.phase) * 0.08f
            val r3d = R * p.radiusScale
            val rawX = r3d * sin(curPhi) * cos(curTheta)
            val rawY = r3d * cos(curPhi)
            val rawZ = r3d * sin(curPhi) * sin(curTheta)
            val pt = project(rawX, rawY, rawZ, globalYaw, globalPitch, center, focal)
            val pos = Offset(pt.x, pt.y)

            if (p.isBokeh) {
                if (pt.z >= 0f) {
                    val depth = (pt.z / R).coerceIn(0f, 1f)
                    val bRad = R * p.sizeFactor * pt.scale * 1.45f
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                hotWhite.copy(alpha = (0.30f + depth * 0.25f) * globalAlpha),
                                primaryGold.copy(alpha = (0.22f + depth * 0.15f) * globalAlpha),
                                Color.Transparent
                            ),
                            center = pos,
                            radius = bRad * 1.55f
                        ),
                        radius = bRad * 1.55f,
                        center = pos,
                        blendMode = BlendMode.Plus
                    )
                }
            } else {
                val depth = ((pt.z + R) / (2f * R)).coerceIn(0.18f, 1f)
                val twinkle = 0.6f + 0.4f * sin(effectiveTime * 3.4f + p.phase)
                val dotRad = (R * p.sizeFactor * pt.scale).coerceAtLeast(0.8f)
                val dotAlpha = depth * twinkle * (0.45f + amp * 0.4f) * globalAlpha

                drawCircle(
                    color = if (depth > 0.65f) hotWhite.copy(alpha = dotAlpha) else primaryGold.copy(alpha = dotAlpha),
                    radius = dotRad,
                    center = pos,
                    blendMode = BlendMode.Plus
                )

                if (p.isStarGlint && pt.z > R * 0.2f && twinkle > 0.72f) {
                    val arm = dotRad * 3.8f
                    drawLine(
                        color = hotWhite.copy(alpha = dotAlpha * 0.9f),
                        start = Offset(pos.x - arm, pos.y),
                        end = Offset(pos.x + arm, pos.y),
                        strokeWidth = 0.9f * pxScale,
                        blendMode = BlendMode.Plus
                    )
                    drawLine(
                        color = hotWhite.copy(alpha = dotAlpha * 0.9f),
                        start = Offset(pos.x, pos.y - arm),
                        end = Offset(pos.x, pos.y + arm),
                        strokeWidth = 0.9f * pxScale,
                        blendMode = BlendMode.Plus
                    )
                }
            }
        }
    }

    private fun DrawScope.draw3DRingsHemisphere(
        drawBack: Boolean,
        center: Offset,
        radius: Float,
        focal: Float,
        effectiveTime: Float,
        globalYaw: Float,
        globalPitch: Float,
        pxScale: Float,
        hotWhite: Color,
        primaryGold: Color,
        deepAmber: Color,
        globalAlpha: Float
    ) {
        val sampleCount = 72
        for (ring in ringSpecs) {
            val r3d = radius * ring.radiusScale
            val spin = effectiveTime * ring.speed
            val segPeriod = sampleCount / ring.segments.coerceAtLeast(1)

            var prevPt: ProjectedPoint? = null
            var prevOuterPt: ProjectedPoint? = null

            for (i in 0..sampleCount) {
                val idx = i % sampleCount
                val inGap = ring.gapRatio > 0f && (idx % segPeriod) >= (segPeriod * (1f - ring.gapRatio)).toInt()
                val angle = (i.toFloat() / sampleCount) * 2f * PI.toFloat() + spin

                val lx = r3d * cos(angle)
                val ly = r3d * sin(angle)
                val (tx, ty, tz) = rotateTilt(lx, ly, 0f, ring.tiltX, ring.tiltY)
                val pt = project(tx, ty, tz, globalYaw, globalPitch, center, focal)

                val outerPt = if (ring.hasDoubleRail) {
                    val rOut = r3d * 1.055f
                    val ox = rOut * cos(angle)
                    val oy = rOut * sin(angle)
                    val (otx, oty, otz) = rotateTilt(ox, oy, 0f, ring.tiltX, ring.tiltY)
                    project(otx, oty, otz, globalYaw, globalPitch, center, focal)
                } else null

                val pPrev = prevPt
                if (!inGap && pPrev != null) {
                    val midZ = (pPrev.z + pt.z) * 0.5f
                    val isBackSeg = midZ < 0f
                    if (isBackSeg == drawBack) {
                        val depthAlpha = if (drawBack) {
                            (0.14f + 0.20f * ((midZ + radius) / radius).coerceIn(0f, 1f)) * globalAlpha
                        } else {
                            (0.45f + 0.50f * (midZ / radius).coerceIn(0f, 1f)) * globalAlpha
                        }

                        val strokeW = ring.baseThickness * pxScale * ((pPrev.scale + pt.scale) * 0.5f)
                        val pStart = Offset(pPrev.x, pPrev.y)
                        val pEnd = Offset(pt.x, pt.y)

                        if (!drawBack) {
                            // Outer glow pass for front hemisphere
                            drawLine(
                                color = deepAmber.copy(alpha = depthAlpha * 0.45f),
                                start = pStart,
                                end = pEnd,
                                strokeWidth = strokeW * 3.0f,
                                cap = StrokeCap.Round,
                                blendMode = BlendMode.Plus
                            )
                            drawLine(
                                color = hotWhite.copy(alpha = depthAlpha * 0.85f),
                                start = pStart,
                                end = pEnd,
                                strokeWidth = strokeW,
                                cap = StrokeCap.Round,
                                blendMode = BlendMode.Plus
                            )
                        } else {
                            drawLine(
                                color = deepAmber.copy(alpha = depthAlpha),
                                start = pStart,
                                end = pEnd,
                                strokeWidth = strokeW * 0.9f,
                                cap = StrokeCap.Round,
                                blendMode = BlendMode.Plus
                            )
                        }

                        // Secondary parallel lattice rail + radial rung ticks
                        if (outerPt != null && prevOuterPt != null) {
                            drawLine(
                                color = (if (drawBack) deepAmber else primaryGold).copy(alpha = depthAlpha * 0.72f),
                                start = Offset(prevOuterPt.x, prevOuterPt.y),
                                end = Offset(outerPt.x, outerPt.y),
                                strokeWidth = strokeW * 0.65f,
                                cap = StrokeCap.Round,
                                blendMode = BlendMode.Plus
                            )
                            if (ring.hasTicks && i % 3 == 0) {
                                drawLine(
                                    color = (if (drawBack) deepAmber else hotWhite).copy(alpha = depthAlpha * 0.78f),
                                    start = pEnd,
                                    end = Offset(outerPt.x, outerPt.y),
                                    strokeWidth = strokeW * 0.6f,
                                    cap = StrokeCap.Round,
                                    blendMode = BlendMode.Plus
                                )
                            }
                        } else if (ring.hasTicks && i % 4 == 0 && !drawBack) {
                            val tickR = r3d * 1.07f
                            val (ttx, tty, ttz) = rotateTilt(tickR * cos(angle), tickR * sin(angle), 0f, ring.tiltX, ring.tiltY)
                            val tickPt = project(ttx, tty, ttz, globalYaw, globalPitch, center, focal)
                            drawLine(
                                color = primaryGold.copy(alpha = depthAlpha * 0.8f),
                                start = pEnd,
                                end = Offset(tickPt.x, tickPt.y),
                                strokeWidth = strokeW * 0.7f,
                                cap = StrokeCap.Round,
                                blendMode = BlendMode.Plus
                            )
                        }
                    }
                }

                prevPt = if (inGap) null else pt
                prevOuterPt = if (inGap) null else outerPt
            }
        }
    }
}
