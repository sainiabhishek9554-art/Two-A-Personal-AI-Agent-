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
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Cinema-grade real-time 3D Holographic Neural Core Engine.
 * Models:
 *  - Multi-axis precessing curved 3D truss-lattice cages & Vernier horizon rings
 *  - Dense outer spherical shell of stepped PCB circuit pathways, brackets & data nodes
 *  - Twin converging volumetric V-ray laser cones + traveling plasma packets
 *  - Multi-segment jagged glowing neural filaments weaving across depth shells
 *  - Deep obsidian optical torus aperture with directional molten-gold specular crescent
 *  - Real camera Depth-of-Field (DoF) foreground/background golden bokeh + 4-point glints
 */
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
        val bandWidthScale: Float, // > 0 renders curved 3D truss-lattice band
        val hasCrossTruss: Boolean,
        val baseThickness: Float
    )

    private data class VBeamSpec(
        val theta: Float,
        val phi: Float,
        val radiusScale: Float,
        val pulsePhase: Float,
        val speedFactor: Float,
        val spreadScale: Float
    )

    private data class NeuralVeinSpec(
        val theta: Float,
        val phi: Float,
        val innerScale: Float,
        val outerScale: Float,
        val speedFactor: Float,
        val pulsePhase: Float,
        val bends: FloatArray
    )

    private data class CircuitTraceSpec(
        val theta: Float,
        val phi: Float,
        val radiusScale: Float,
        val tangentAngle: Float,
        val lengthScale: Float,
        val turnDir: Float,
        val hasThirdStep: Boolean,
        val hasCornerNode: Boolean,
        val speedFactor: Float,
        val pulsePhase: Float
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
        // Outer equatorial tech ring with caliper ticks & double rail
        RingSpec(1.04f, 0.24f, -0.16f, 0.20f, 12, 0.20f, hasTicks = true, bandWidthScale = 0.042f, hasCrossTruss = false, baseThickness = 1.45f),
        // Sweeping curved 3D wireframe truss cage #1 (prominent curved mesh bridge)
        RingSpec(0.86f, -0.82f, 0.56f, -0.31f, 7, 0.26f, hasTicks = true, bandWidthScale = 0.088f, hasCrossTruss = true, baseThickness = 1.40f),
        // Counter-rotating 3D wireframe truss cage #2
        RingSpec(0.72f, 0.94f, 0.70f, 0.42f, 6, 0.28f, hasTicks = false, bandWidthScale = 0.078f, hasCrossTruss = true, baseThickness = 1.25f),
        // Tilted outer perimeter horizon ring
        RingSpec(0.95f, -0.30f, -0.92f, -0.25f, 9, 0.22f, hasTicks = true, bandWidthScale = 0.036f, hasCrossTruss = false, baseThickness = 1.20f),
        // Mid-inner curved optical telemetry band
        RingSpec(0.50f, 1.12f, -0.44f, 0.58f, 5, 0.25f, hasTicks = true, bandWidthScale = 0.068f, hasCrossTruss = true, baseThickness = 1.15f),
        // Fast inner gyroscopic C-arc cage surrounding central core
        RingSpec(0.35f, -0.52f, 0.34f, -0.92f, 4, 0.32f, hasTicks = true, bandWidthScale = 0.045f, hasCrossTruss = false, baseThickness = 1.10f)
    )

    private val vBeams: List<VBeamSpec> = List(9) { idx ->
        val golden = 2.3999632f * idx + 0.35f
        val zNorm = 1f - (2f * (idx + 0.5f) / 9f)
        val phi = acos(zNorm.coerceIn(-1f, 1f))
        VBeamSpec(
            theta = golden,
            phi = phi,
            radiusScale = if (idx % 3 == 0) 1.07f else 0.96f,
            pulsePhase = idx * 0.89f,
            speedFactor = if (idx % 2 == 0) 0.14f else -0.11f,
            spreadScale = if (idx < 4) 1.15f else 0.88f
        )
    }

    private val neuralVeins: List<NeuralVeinSpec> = List(22) { idx ->
        val golden = 2.3999632f * (idx + 5)
        val zNorm = 1f - (2f * (idx + 0.5f) / 22f)
        val phi = acos(zNorm.coerceIn(-1f, 1f))
        val bends = FloatArray(4) { b ->
            val sign = if ((idx + b) % 2 == 0) 1f else -1f
            sign * (0.045f + ((idx * 7 + b * 13) % 5) * 0.022f)
        }
        NeuralVeinSpec(
            theta = golden,
            phi = phi,
            innerScale = 0.21f + (idx % 3) * 0.04f,
            outerScale = 0.68f + (idx % 5) * 0.07f,
            speedFactor = (0.13f + (idx % 4) * 0.04f) * if (idx % 2 == 0) 1f else -1f,
            pulsePhase = idx * 0.67f,
            bends = bends
        )
    }

    private val circuitTraces: List<CircuitTraceSpec> = List(74) { idx ->
        val golden = 2.3999632f * (idx + 11)
        val zNorm = 1f - (2f * (idx + 0.5f) / 74f)
        val phi = acos(zNorm.coerceIn(-1f, 1f))
        CircuitTraceSpec(
            theta = golden,
            phi = phi,
            radiusScale = 0.82f + ((idx * 19) % 12) * 0.020f,
            tangentAngle = ((idx * 53) % 360) * (PI.toFloat() / 180f),
            lengthScale = 0.055f + (idx % 5) * 0.018f,
            turnDir = if (idx % 2 == 0) 1f else -1f,
            hasThirdStep = idx % 2 == 0,
            hasCornerNode = idx % 3 == 0,
            speedFactor = if (idx % 2 == 0) 0.19f else -0.15f,
            pulsePhase = idx * 0.53f
        )
    }

    private val particles: List<ParticleSpec> = List(96) { idx ->
        val golden = 2.3999632f * (idx + 23)
        val zNorm = 1f - (2f * (idx + 0.5f) / 96f)
        val phi = acos(zNorm.coerceIn(-1f, 1f))
        val isBokeh = idx < 28
        ParticleSpec(
            theta = golden,
            phi = phi,
            radiusScale = if (isBokeh) 0.48f + (idx % 7) * 0.105f else 0.32f + (idx % 10) * 0.075f,
            speed = (0.16f + (idx % 8) * 0.055f) * if (idx % 2 == 0) 1f else -1f,
            sizeFactor = if (isBokeh) 0.028f + (idx % 5) * 0.014f else 0.0055f + (idx % 3) * 0.004f,
            isBokeh = isBokeh,
            isStarGlint = !isBokeh && idx % 8 == 0,
            phase = idx * 0.59f
        )
    }

    private val reusablePath = Path()

    private fun project(
        x: Float,
        y: Float,
        z: Float,
        yaw: Float,
        pitch: Float,
        roll: Float,
        center: Offset,
        focalLength: Float
    ): ProjectedPoint {
        // 1. Rotate Y (yaw)
        val cy = cos(yaw)
        val sy = sin(yaw)
        val x1 = x * cy + z * sy
        val z1 = -x * sy + z * cy

        // 2. Rotate X (pitch)
        val cp = cos(pitch)
        val sp = sin(pitch)
        val y2 = y * cp - z1 * sp
        val z2 = y * sp + z1 * cp

        // 3. Rotate Z (subtle camera roll sway)
        val cr = cos(roll)
        val sr = sin(roll)
        val x3 = x1 * cr - y2 * sr
        val y3 = x1 * sr + y2 * cr

        val denom = (focalLength - z2).coerceAtLeast(focalLength * 0.25f)
        val persp = focalLength / denom
        return ProjectedPoint(
            x = center.x + x3 * persp,
            y = center.y + y3 * persp,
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
            VoiceState.SPEAKING -> 1.55f + amp * 1.15f
            VoiceState.THINKING -> 2.10f
            VoiceState.ACTING -> 1.85f
            VoiceState.LISTENING -> 1.30f
            VoiceState.WAKE -> 1.65f
            VoiceState.MUTED -> 0.45f
            VoiceState.ERROR -> 0.85f
            else -> 1.0f
        }
        val effectiveTime = timeSec * stateSpeed
        val breathe = 1f + 0.028f * sin(timeSec * 2.0f) + amp * 0.13f
        val R = baseRadius * breathe
        val focal = R * 2.85f
        val pxScale = (R / 150f).coerceIn(0.32f, 2.3f)

        // Molten gold / luminous amber HDR palette matching reference
        val (hotWhite, primaryGold, deepAmber, accentRim) = when (state) {
            VoiceState.ERROR -> listOf(Color(0xFFFFECE6), Color(0xFFFF6E40), Color(0xFFA82010), Color(0xFFFF3B30))
            VoiceState.MUTED -> listOf(Color(0xFFE6D4B8), Color(0xFFB38446), Color(0xFF523212), Color(0xFF7D5A2D))
            VoiceState.LISTENING -> listOf(Color(0xFFFFFBE8), Color(0xFFFFCF54), Color(0xFFD96B0C), Color(0xFFFFE594))
            VoiceState.SPEAKING -> listOf(Color(0xFFFFFFFF), Color(0xFFFFD54F), Color(0xFFE66A00), Color(0xFFFFEC9E))
            else -> listOf(Color(0xFFFFFAE6), Color(0xFFFFC13B), Color(0xFFC95506), Color(0xFFFFDF80))
        }
        val globalAlpha = if (state == VoiceState.MUTED) 0.58f else 1f

        // Smooth 3-axis Lissajous living rotation + user inertial drag
        val globalYaw = (dragAngleX * PI.toFloat() / 180f) + effectiveTime * 0.16f
        val globalPitch = (dragAngleY * PI.toFloat() / 180f) + 0.22f * sin(effectiveTime * 0.31f)
        val globalRoll = 0.07f * cos(effectiveTime * 0.23f)

        // =========================================================================
        // LAYER 1: Deep Amber Volumetric Nebula & Anamorphic Cinema Horizon Flare
        // =========================================================================
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    primaryGold.copy(alpha = (0.34f + amp * 0.20f) * globalAlpha),
                    deepAmber.copy(alpha = (0.20f + amp * 0.08f) * globalAlpha),
                    Color(0xFF280E00).copy(alpha = 0.10f * globalAlpha),
                    Color.Transparent
                ),
                center = center,
                radius = R * 1.46f
            ),
            radius = R * 1.46f,
            center = center
        )

        // =========================================================================
        // LAYER 2: Back-Hemisphere Out-of-Focus DoF Bokeh Clouds (z < -0.15R)
        // =========================================================================
        for (p in particles) {
            val curTheta = p.theta + effectiveTime * p.speed + sin(effectiveTime * 0.5f + p.phase) * 0.15f
            val curPhi = p.phi + cos(effectiveTime * 0.35f + p.phase) * 0.08f
            val r3d = R * p.radiusScale
            val rawX = r3d * sin(curPhi) * cos(curTheta)
            val rawY = r3d * cos(curPhi)
            val rawZ = r3d * sin(curPhi) * sin(curTheta)
            val pt = project(rawX, rawY, rawZ, globalYaw, globalPitch, globalRoll, center, focal)
            if (pt.z < -R * 0.12f && p.isBokeh) {
                val depthFactor = ((pt.z + R) / R).coerceIn(0.15f, 1f)
                val bRad = R * p.sizeFactor * pt.scale * 1.75f
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            primaryGold.copy(alpha = 0.22f * depthFactor * globalAlpha),
                            deepAmber.copy(alpha = 0.09f * depthFactor * globalAlpha),
                            Color.Transparent
                        ),
                        center = Offset(pt.x, pt.y),
                        radius = bRad * 1.9f
                    ),
                    radius = bRad * 1.9f,
                    center = Offset(pt.x, pt.y)
                )
            }
        }

        // =========================================================================
        // LAYER 3: Back-Hemisphere (z < 0) 3D Curved Wireframe Truss Cages & Rings
        // =========================================================================
        draw3DRingsHemisphere(
            drawBack = true,
            center = center,
            radius = R,
            focal = focal,
            effectiveTime = effectiveTime,
            globalYaw = globalYaw,
            globalPitch = globalPitch,
            globalRoll = globalRoll,
            pxScale = pxScale,
            hotWhite = hotWhite,
            primaryGold = primaryGold,
            deepAmber = deepAmber,
            globalAlpha = globalAlpha
        )

        // =========================================================================
        // LAYER 4: Outer 3D Stepped Circuit Shell, Corner Brackets & Telemetry Nodes
        // =========================================================================
        for (tr in circuitTraces) {
            val tAngle = tr.theta + effectiveTime * tr.speedFactor
            val r3d = R * tr.radiusScale
            val sinPhi = sin(tr.phi)
            val cosPhi = cos(tr.phi)
            val cosT = cos(tAngle)
            val sinT = sin(tAngle)

            val cx = r3d * sinPhi * cosT
            val cy = r3d * cosPhi
            val cz = r3d * sinPhi * sinT

            // Orthogonal tangent plane basis vectors on the sphere surface
            val t1x = -sinT
            val t1y = 0f
            val t1z = cosT
            val t2x = cosPhi * cosT
            val t2y = -sinPhi
            val t2z = cosPhi * sinT

            val ca = cos(tr.tangentAngle)
            val sa = sin(tr.tangentAngle)
            val segLen = R * tr.lengthScale

            val uX = (t1x * ca + t2x * sa) * segLen
            val uY = (t1y * ca + t2y * sa) * segLen
            val uZ = (t1z * ca + t2z * sa) * segLen

            val vX = (t2x * ca - t1x * sa) * (segLen * 0.62f * tr.turnDir)
            val vY = (t2y * ca - t1y * sa) * (segLen * 0.62f * tr.turnDir)
            val vZ = (t2z * ca - t1z * sa) * (segLen * 0.62f * tr.turnDir)

            val p0 = project(cx - uX, cy - uY, cz - uZ, globalYaw, globalPitch, globalRoll, center, focal)
            val p1 = project(cx + uX * 0.45f, cy + uY * 0.45f, cz + uZ * 0.45f, globalYaw, globalPitch, globalRoll, center, focal)
            val p2 = project(cx + uX * 0.45f + vX, cy + uY * 0.45f + vY, cz + uZ * 0.45f + vZ, globalYaw, globalPitch, globalRoll, center, focal)

            val frontness = (p1.z / R).coerceIn(-1f, 1f)
            val shimmer = 0.72f + 0.28f * sin(effectiveTime * 2.5f + tr.pulsePhase)
            val alpha = if (frontness >= 0f) {
                (0.42f + 0.54f * frontness) * shimmer * globalAlpha
            } else {
                (0.12f + 0.16f * (1f + frontness)) * globalAlpha
            }
            val color = if (frontness > 0.35f) accentRim else if (frontness > 0f) primaryGold else deepAmber
            val width = (if (frontness > 0f) 1.35f else 0.85f) * pxScale

            drawLine(
                color = color.copy(alpha = alpha),
                start = Offset(p0.x, p0.y),
                end = Offset(p1.x, p1.y),
                strokeWidth = width,
                cap = StrokeCap.Round,
                blendMode = BlendMode.Plus
            )
            drawLine(
                color = (if (frontness > 0.2f) hotWhite else color).copy(alpha = alpha * 0.90f),
                start = Offset(p1.x, p1.y),
                end = Offset(p2.x, p2.y),
                strokeWidth = width * 0.9f,
                cap = StrokeCap.Round,
                blendMode = BlendMode.Plus
            )

            if (tr.hasThirdStep && frontness > -0.25f) {
                val p3 = project(
                    cx + uX * 1.15f + vX,
                    cy + uY * 1.15f + vY,
                    cz + uZ * 1.15f + vZ,
                    globalYaw, globalPitch, globalRoll, center, focal
                )
                drawLine(
                    color = hotWhite.copy(alpha = alpha * 0.82f),
                    start = Offset(p2.x, p2.y),
                    end = Offset(p3.x, p3.y),
                    strokeWidth = width * 0.82f,
                    cap = StrokeCap.Round,
                    blendMode = BlendMode.Plus
                )
                if (tr.hasCornerNode && frontness > 0.15f) {
                    drawCircle(
                        color = hotWhite.copy(alpha = alpha),
                        radius = 1.9f * pxScale * p3.scale,
                        center = Offset(p3.x, p3.y),
                        blendMode = BlendMode.Plus
                    )
                }
            }
        }

        // =========================================================================
        // LAYER 5: Volumetric Twin V-Ray Laser Cones & Jagged Neural Filaments
        // =========================================================================
        val coreParallax = project(0f, 0f, R * 0.05f, globalYaw, globalPitch, globalRoll, center, focal)
        val coreCenter = Offset(coreParallax.x, coreParallax.y)
        val coreRingRadius = R * (0.185f + amp * 0.042f)

        // 5A. Organic multi-segment jagged neural filaments weaving across shells
        for (vn in neuralVeins) {
            val tAngle = vn.theta + effectiveTime * vn.speedFactor
            val sinPhi = sin(vn.phi)
            val cosPhi = cos(vn.phi)
            val cosT = cos(tAngle)
            val sinT = sin(tAngle)

            val dirX = sinPhi * cosT
            val dirY = cosPhi
            val dirZ = sinPhi * sinT

            // Orthogonal vector for organic jagged zig-zag
            val perpX = -sinT
            val perpY = 0.35f * sin(vn.pulsePhase)
            val perpZ = cosT

            val startPt = project(
                dirX * R * vn.innerScale,
                dirY * R * vn.innerScale,
                dirZ * R * vn.innerScale,
                globalYaw, globalPitch, globalRoll, center, focal
            )
            reusablePath.reset()
            reusablePath.moveTo(startPt.x, startPt.y)

            var avgZ = startPt.z
            val steps = vn.bends.size
            for (s in 0 until steps) {
                val frac = (s + 1).toFloat() / steps
                val rad = R * (vn.innerScale + (vn.outerScale - vn.innerScale) * frac)
                val jitter = R * vn.bends[s] * (0.75f + 0.35f * sin(effectiveTime * 4.2f + vn.pulsePhase + s))
                val pt = project(
                    dirX * rad + perpX * jitter,
                    dirY * rad + perpY * jitter,
                    dirZ * rad + perpZ * jitter,
                    globalYaw, globalPitch, globalRoll, center, focal
                )
                reusablePath.lineTo(pt.x, pt.y)
                avgZ += pt.z
            }
            avgZ /= (steps + 1)

            val depthWeight = ((avgZ / R) * 0.5f + 0.5f).coerceIn(0.20f, 1f)
            val pulse = 0.65f + 0.35f * sin(effectiveTime * 3.1f + vn.pulsePhase) + amp * 0.3f

            drawPath(
                path = reusablePath,
                color = primaryGold.copy(alpha = 0.34f * pulse * depthWeight * globalAlpha),
                style = Stroke(width = 2.6f * pxScale, cap = StrokeCap.Round, join = StrokeJoin.Round),
                blendMode = BlendMode.Plus
            )
            drawPath(
                path = reusablePath,
                color = hotWhite.copy(alpha = 0.52f * pulse * depthWeight * globalAlpha),
                style = Stroke(width = 0.95f * pxScale, cap = StrokeCap.Round, join = StrokeJoin.Round),
                blendMode = BlendMode.Plus
            )
        }

        // 5B. Primary Twin V-Ray Volumetric Laser Beams
        for (vb in vBeams) {
            val tAngle = vb.theta + effectiveTime * vb.speedFactor
            val rOuter = R * vb.radiusScale
            val ox = rOuter * sin(vb.phi) * cos(tAngle)
            val oy = rOuter * cos(vb.phi)
            val oz = rOuter * sin(vb.phi) * sin(tAngle)
            val outerPt = project(ox, oy, oz, globalYaw, globalPitch, globalRoll, center, focal)

            val dx = outerPt.x - coreCenter.x
            val dy = outerPt.y - coreCenter.y
            val dist = sqrt(dx * dx + dy * dy).coerceAtLeast(1f)
            val ux = dx / dist
            val uy = dy / dist
            val nx = -uy
            val ny = ux

            val startPt = Offset(
                coreCenter.x + ux * (coreRingRadius * 1.04f),
                coreCenter.y + uy * (coreRingRadius * 1.04f)
            )
            val endPt = Offset(outerPt.x, outerPt.y)
            val depthWeight = ((outerPt.z / R) * 0.5f + 0.5f).coerceIn(0.28f, 1f)
            val beamPulse = 0.68f + 0.32f * sin(effectiveTime * 2.6f + vb.pulsePhase) + amp * 0.35f

            val spreadInner = 1.8f * pxScale
            val spreadOuter = 7.2f * pxScale * vb.spreadScale * outerPt.scale

            // Volumetric cone glow between the twin V-rails
            val sLeft = Offset(startPt.x - nx * spreadInner, startPt.y - ny * spreadInner)
            val sRight = Offset(startPt.x + nx * spreadInner, startPt.y + ny * spreadInner)
            val eLeft = Offset(endPt.x - nx * spreadOuter, endPt.y - ny * spreadOuter)
            val eRight = Offset(endPt.x + nx * spreadOuter, endPt.y + ny * spreadOuter)

            reusablePath.reset()
            reusablePath.moveTo(sLeft.x, sLeft.y)
            reusablePath.lineTo(eLeft.x, eLeft.y)
            reusablePath.lineTo(eRight.x, eRight.y)
            reusablePath.lineTo(sRight.x, sRight.y)
            reusablePath.close()

            drawPath(
                path = reusablePath,
                brush = Brush.linearGradient(
                    colors = listOf(
                        primaryGold.copy(alpha = 0.28f * beamPulse * depthWeight * globalAlpha),
                        deepAmber.copy(alpha = 0.12f * depthWeight * globalAlpha),
                        Color.Transparent
                    ),
                    start = startPt,
                    end = endPt
                ),
                blendMode = BlendMode.Plus
            )

            // Twin razor-sharp incandescent laser rails
            for (rail in listOf(sLeft to eLeft, sRight to eRight)) {
                drawLine(
                    brush = Brush.linearGradient(
                        colors = listOf(
                            hotWhite.copy(alpha = 0.92f * depthWeight * globalAlpha),
                            primaryGold.copy(alpha = 0.62f * depthWeight * globalAlpha),
                            deepAmber.copy(alpha = 0.10f * globalAlpha)
                        ),
                        start = rail.first,
                        end = rail.second
                    ),
                    start = rail.first,
                    end = rail.second,
                    strokeWidth = 1.25f * pxScale,
                    cap = StrokeCap.Round,
                    blendMode = BlendMode.Plus
                )
            }

            // Two traveling energy packets racing outward along each beam
            for (pkt in 0..1) {
                val packetT = ((effectiveTime * 0.68f + vb.pulsePhase + pkt * 0.5f) % 1f + 1f) % 1f
                val px = startPt.x + (endPt.x - startPt.x) * packetT
                val py = startPt.y + (endPt.y - startPt.y) * packetT
                drawCircle(
                    color = hotWhite.copy(alpha = (1f - packetT) * 0.95f * depthWeight * globalAlpha),
                    radius = (2.6f - packetT * 0.8f) * pxScale,
                    center = Offset(px, py),
                    blendMode = BlendMode.Plus
                )
            }
        }

        // =========================================================================
        // LAYER 6: Iconic Central Optical Torus Aperture & Concentric HUD Reticles
        // =========================================================================
        // Subtle cinema anamorphic horizontal lens flare streak across core
        drawLine(
            brush = Brush.horizontalGradient(
                colors = listOf(
                    Color.Transparent,
                    primaryGold.copy(alpha = 0.22f * globalAlpha),
                    hotWhite.copy(alpha = 0.34f * globalAlpha),
                    primaryGold.copy(alpha = 0.22f * globalAlpha),
                    Color.Transparent
                ),
                startX = coreCenter.x - R * 0.85f,
                endX = coreCenter.x + R * 0.85f
            ),
            start = Offset(coreCenter.x - R * 0.85f, coreCenter.y),
            end = Offset(coreCenter.x + R * 0.85f, coreCenter.y),
            strokeWidth = 2.4f * pxScale,
            blendMode = BlendMode.Plus
        )

        // Warm molten backlight around central optical lens
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    hotWhite.copy(alpha = (0.42f + amp * 0.24f) * globalAlpha),
                    primaryGold.copy(alpha = (0.50f + amp * 0.22f) * globalAlpha),
                    deepAmber.copy(alpha = 0.24f * globalAlpha),
                    Color.Transparent
                ),
                center = coreCenter,
                radius = coreRingRadius * 2.55f
            ),
            radius = coreRingRadius * 2.55f,
            center = coreCenter,
            blendMode = BlendMode.Plus
        )

        // Deep obsidian optical void inside aperture for high-contrast HDR pop
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color(0xFF050200).copy(alpha = 0.96f),
                    Color(0xFF1A0900).copy(alpha = 0.88f),
                    primaryGold.copy(alpha = 0.24f * globalAlpha)
                ),
                center = coreCenter,
                radius = coreRingRadius * 0.96f
            ),
            radius = coreRingRadius * 0.96f,
            center = coreCenter
        )

        // Concentric etched outer telemetry HUD hairlines around core
        drawCircle(
            color = primaryGold.copy(alpha = 0.42f * globalAlpha),
            radius = coreRingRadius * 1.56f,
            center = coreCenter,
            style = Stroke(width = 1.0f * pxScale),
            blendMode = BlendMode.Plus
        )
        drawCircle(
            color = deepAmber.copy(alpha = (0.72f + amp * 0.25f) * globalAlpha),
            radius = coreRingRadius * 1.24f,
            center = coreCenter,
            style = Stroke(width = 5.2f * pxScale),
            blendMode = BlendMode.Plus
        )

        // Main blazing molten-gold torus with bottom-right specular hotspot
        drawCircle(
            brush = Brush.sweepGradient(
                colors = listOf(hotWhite, primaryGold, deepAmber, primaryGold, hotWhite),
                center = coreCenter
            ),
            radius = coreRingRadius,
            center = coreCenter,
            style = Stroke(width = (3.6f + amp * 1.5f) * pxScale),
            blendMode = BlendMode.Plus
        )

        // Inner incandescent hairline lip
        drawCircle(
            color = hotWhite.copy(alpha = (0.94f + amp * 0.06f) * globalAlpha),
            radius = coreRingRadius * 0.85f,
            center = coreCenter,
            style = Stroke(width = 1.4f * pxScale),
            blendMode = BlendMode.Plus
        )

        // Rotating 24-tick precision Vernier iris dial inside core rim
        val tickCount = 24
        for (k in 0 until tickCount) {
            val a = (k * (2f * PI.toFloat() / tickCount)) - effectiveTime * 0.85f
            val rIn = coreRingRadius * 0.72f
            val rOut = coreRingRadius * (if (k % 6 == 0) 1.44f else if (k % 2 == 0) 1.12f else 0.84f)
            drawLine(
                color = if (k % 6 == 0) hotWhite.copy(alpha = 0.88f * globalAlpha) else primaryGold.copy(alpha = 0.55f * globalAlpha),
                start = Offset(coreCenter.x + cos(a) * rIn, coreCenter.y + sin(a) * rIn),
                end = Offset(coreCenter.x + cos(a) * rOut, coreCenter.y + sin(a) * rOut),
                strokeWidth = (if (k % 6 == 0) 1.45f else 0.85f) * pxScale,
                cap = StrokeCap.Round,
                blendMode = BlendMode.Plus
            )
        }

        // Voice-reactive holographic shockwave ripples
        if (state == VoiceState.SPEAKING || state == VoiceState.WAKE || amp > 0.12f) {
            for (w in 0..1) {
                val waveProg = ((timeSec * 1.35f + w * 0.5f) % 1f)
                val waveRad = coreRingRadius + waveProg * (R * 0.82f)
                val waveAlpha = (1f - waveProg) * (0.38f + amp * 0.36f) * globalAlpha
                drawCircle(
                    color = accentRim.copy(alpha = waveAlpha),
                    radius = waveRad,
                    center = coreCenter,
                    style = Stroke(width = (2.1f * (1f - waveProg) + 0.6f) * pxScale),
                    blendMode = BlendMode.Plus
                )
            }
        }

        // =========================================================================
        // LAYER 7: Front-Hemisphere (z >= 0) Blazing 3D Truss Lattice Cages & Rings
        // =========================================================================
        draw3DRingsHemisphere(
            drawBack = false,
            center = center,
            radius = R,
            focal = focal,
            effectiveTime = effectiveTime,
            globalYaw = globalYaw,
            globalPitch = globalPitch,
            globalRoll = globalRoll,
            pxScale = pxScale,
            hotWhite = hotWhite,
            primaryGold = primaryGold,
            deepAmber = deepAmber,
            globalAlpha = globalAlpha
        )

        // =========================================================================
        // LAYER 8: Foreground Real-Lens DoF Bokeh, Crisp Nodes & 4-Point Glints
        // =========================================================================
        for (p in particles) {
            val curTheta = p.theta + effectiveTime * p.speed + sin(effectiveTime * 0.5f + p.phase) * 0.15f
            val curPhi = p.phi + cos(effectiveTime * 0.35f + p.phase) * 0.08f
            val r3d = R * p.radiusScale
            val rawX = r3d * sin(curPhi) * cos(curTheta)
            val rawY = r3d * cos(curPhi)
            val rawZ = r3d * sin(curPhi) * sin(curTheta)
            val pt = project(rawX, rawY, rawZ, globalYaw, globalPitch, globalRoll, center, focal)
            val pos = Offset(pt.x, pt.y)

            if (p.isBokeh) {
                // Near-camera particles bloom into creamy out-of-focus macro bokeh circles
                if (pt.z >= -R * 0.12f) {
                    val depth = ((pt.z + R * 0.12f) / (R * 1.12f)).coerceIn(0f, 1f)
                    val dofScale = 1.0f + depth * 0.85f
                    val bRad = R * p.sizeFactor * pt.scale * 1.55f * dofScale
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                hotWhite.copy(alpha = (0.34f + depth * 0.26f) * globalAlpha),
                                primaryGold.copy(alpha = (0.24f + depth * 0.18f) * globalAlpha),
                                deepAmber.copy(alpha = 0.08f * globalAlpha),
                                Color.Transparent
                            ),
                            center = pos,
                            radius = bRad * 1.65f
                        ),
                        radius = bRad * 1.65f,
                        center = pos,
                        blendMode = BlendMode.Plus
                    )
                }
            } else {
                val depth = ((pt.z + R) / (2f * R)).coerceIn(0.18f, 1f)
                val twinkle = 0.62f + 0.38f * sin(effectiveTime * 3.5f + p.phase)
                val dotRad = (R * p.sizeFactor * pt.scale).coerceAtLeast(0.85f)
                val dotAlpha = depth * twinkle * (0.48f + amp * 0.42f) * globalAlpha

                drawCircle(
                    color = if (depth > 0.65f) hotWhite.copy(alpha = dotAlpha) else primaryGold.copy(alpha = dotAlpha),
                    radius = dotRad,
                    center = pos,
                    blendMode = BlendMode.Plus
                )

                if (p.isStarGlint && pt.z > R * 0.15f && twinkle > 0.70f) {
                    val arm = dotRad * 4.2f
                    drawLine(
                        color = hotWhite.copy(alpha = dotAlpha * 0.95f),
                        start = Offset(pos.x - arm, pos.y),
                        end = Offset(pos.x + arm, pos.y),
                        strokeWidth = 0.95f * pxScale,
                        blendMode = BlendMode.Plus
                    )
                    drawLine(
                        color = hotWhite.copy(alpha = dotAlpha * 0.95f),
                        start = Offset(pos.x, pos.y - arm),
                        end = Offset(pos.x, pos.y + arm),
                        strokeWidth = 0.95f * pxScale,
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
        globalRoll: Float,
        pxScale: Float,
        hotWhite: Color,
        primaryGold: Color,
        deepAmber: Color,
        globalAlpha: Float
    ) {
        val sampleCount = 72
        for (ring in ringSpecs) {
            val r3d = radius * ring.radiusScale
            val rOut = r3d * (1f + ring.bandWidthScale)
            val spin = effectiveTime * ring.speed
            val segPeriod = sampleCount / ring.segments.coerceAtLeast(1)

            var prevPt: ProjectedPoint? = null
            var prevOuterPt: ProjectedPoint? = null

            for (i in 0..sampleCount) {
                val idx = i % sampleCount
                val inGap = ring.gapRatio > 0f && (idx % segPeriod) >= (segPeriod * (1f - ring.gapRatio)).toInt()
                val angle = (i.toFloat() / sampleCount) * 2f * PI.toFloat() + spin

                val cosA = cos(angle)
                val sinA = sin(angle)

                val (tx, ty, tz) = rotateTilt(r3d * cosA, r3d * sinA, 0f, ring.tiltX, ring.tiltY)
                val pt = project(tx, ty, tz, globalYaw, globalPitch, globalRoll, center, focal)

                val (otx, oty, otz) = rotateTilt(rOut * cosA, rOut * sinA, 0f, ring.tiltX, ring.tiltY)
                val outerPt = project(otx, oty, otz, globalYaw, globalPitch, globalRoll, center, focal)

                val pPrev = prevPt
                val oPrev = prevOuterPt
                if (!inGap && pPrev != null && oPrev != null) {
                    val midZ = (pPrev.z + pt.z) * 0.5f
                    val isBackSeg = midZ < 0f
                    if (isBackSeg == drawBack) {
                        val depthAlpha = if (drawBack) {
                            (0.14f + 0.22f * ((midZ + radius) / radius).coerceIn(0f, 1f)) * globalAlpha
                        } else {
                            (0.48f + 0.50f * (midZ / radius).coerceIn(0f, 1f)) * globalAlpha
                        }

                        val strokeW = ring.baseThickness * pxScale * ((pPrev.scale + pt.scale) * 0.5f)
                        val pStart = Offset(pPrev.x, pPrev.y)
                        val pEnd = Offset(pt.x, pt.y)
                        val opStart = Offset(oPrev.x, oPrev.y)
                        val opEnd = Offset(outerPt.x, outerPt.y)

                        if (!drawBack) {
                            // Additive bloom halo behind front rail
                            drawLine(
                                color = deepAmber.copy(alpha = depthAlpha * 0.45f),
                                start = pStart,
                                end = pEnd,
                                strokeWidth = strokeW * 3.1f,
                                cap = StrokeCap.Round,
                                blendMode = BlendMode.Plus
                            )
                            drawLine(
                                color = hotWhite.copy(alpha = depthAlpha * 0.88f),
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

                        // Parallel outer rail
                        drawLine(
                            color = (if (drawBack) deepAmber else primaryGold).copy(alpha = depthAlpha * 0.78f),
                            start = opStart,
                            end = opEnd,
                            strokeWidth = strokeW * 0.72f,
                            cap = StrokeCap.Round,
                            blendMode = BlendMode.Plus
                        )

                        // Curved 3D wireframe truss cross-hatch struts (bridges between rails)
                        if (ring.hasCrossTruss) {
                            if (i % 2 == 0) {
                                // Radial rung
                                drawLine(
                                    color = (if (drawBack) deepAmber else hotWhite).copy(alpha = depthAlpha * 0.62f),
                                    start = pEnd,
                                    end = opEnd,
                                    strokeWidth = strokeW * 0.52f,
                                    cap = StrokeCap.Round,
                                    blendMode = BlendMode.Plus
                                )
                            }
                            // Diagonal X-brace across lattice cell
                            drawLine(
                                color = primaryGold.copy(alpha = depthAlpha * 0.44f),
                                start = pStart,
                                end = opEnd,
                                strokeWidth = strokeW * 0.42f,
                                cap = StrokeCap.Round,
                                blendMode = BlendMode.Plus
                            )
                        } else if (ring.hasTicks && i % 3 == 0) {
                            drawLine(
                                color = (if (drawBack) deepAmber else hotWhite).copy(alpha = depthAlpha * 0.76f),
                                start = pEnd,
                                end = opEnd,
                                strokeWidth = strokeW * 0.62f,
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
