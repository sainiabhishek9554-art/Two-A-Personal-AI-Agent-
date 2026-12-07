package com.Two.assistant.vision

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.Rect
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceLandmark
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

data class FaceMatchResult(
    val profile: FaceProfile,
    val similarity: Float,
    val confidencePercent: Int
)

object FaceEmbeddingUtils {
    const val DEFAULT_MATCH_THRESHOLD = 0.78f
    private const val PATCH_SIZE = 64
    private const val GRID_SIZE = 16 // 16x16 = 256 spatial luminance dims
    private const val GRAD_BINS = 64 // 8x8 block gradient magnitude dims
    private const val GEOM_DIMS = 16 // geometric landmark ratios
    const val DESCRIPTOR_DIM = (GRID_SIZE * GRID_SIZE) + GRAD_BINS + GEOM_DIMS // 336

    fun l2Normalize(vec: FloatArray): FloatArray {
        if (vec.isEmpty()) return vec
        var sumSq = 0.0
        for (v in vec) {
            sumSq += (v * v).toDouble()
        }
        val norm = sqrt(sumSq).toFloat()
        if (norm < 1e-6f) return vec.copyOf()
        val out = FloatArray(vec.size)
        for (i in vec.indices) {
            out[i] = vec[i] / norm
        }
        return out
    }

    fun cosineSimilarity(a: FloatArray, b: FloatArray): Float {
        if (a.isEmpty() || a.size != b.size) return 0f
        var dot = 0.0
        var normA = 0.0
        var normB = 0.0
        for (i in a.indices) {
            val va = a[i].toDouble()
            val vb = b[i].toDouble()
            dot += va * vb
            normA += va * va
            normB += vb * vb
        }
        val denom = sqrt(normA) * sqrt(normB)
        if (denom < 1e-8) return 0f
        return (dot / denom).toFloat().coerceIn(-1f, 1f)
    }

    fun averageAndNormalize(vectors: List<FloatArray>): FloatArray {
        val valid = vectors.filter { it.isNotEmpty() }
        if (valid.isEmpty()) return FloatArray(0)
        val dim = valid.first().size
        val sum = FloatArray(dim)
        var count = 0
        for (v in valid) {
            if (v.size == dim) {
                for (i in 0 until dim) {
                    sum[i] += v[i]
                }
                count++
            }
        }
        if (count == 0) return FloatArray(0)
        for (i in 0 until dim) {
            sum[i] /= count.toFloat()
        }
        return l2Normalize(sum)
    }

    fun findBestMatch(
        probe: FloatArray,
        profiles: List<FaceProfile>,
        threshold: Float = DEFAULT_MATCH_THRESHOLD
    ): FaceMatchResult? {
        if (probe.isEmpty() || profiles.isEmpty()) return null
        val normProbe = l2Normalize(probe)
        var bestProfile: FaceProfile? = null
        var bestScore = -1f

        for (profile in profiles) {
            var score = cosineSimilarity(normProbe, profile.centroid)
            for (sample in profile.embeddings) {
                val sampleScore = cosineSimilarity(normProbe, sample)
                if (sampleScore > score) {
                    // Blend best single sample and centroid to handle slight angle variations
                    score = (score * 0.55f) + (sampleScore * 0.45f)
                }
            }
            if (score > bestScore) {
                bestScore = score
                bestProfile = profile
            }
        }

        val matched = bestProfile ?: return null
        if (bestScore < threshold) return null

        val normalizedPct = (((bestScore - threshold) / (1f - threshold)) * 28f + 72f)
            .toInt()
            .coerceIn(70, 99)
        return FaceMatchResult(
            profile = matched,
            similarity = bestScore,
            confidencePercent = normalizedPct
        )
    }

    fun computeMoodHint(
        smilingProbability: Float?,
        leftEyeOpenProbability: Float?,
        rightEyeOpenProbability: Float?
    ): String {
        val eyesOpen = when {
            leftEyeOpenProbability != null && rightEyeOpenProbability != null ->
                (leftEyeOpenProbability + rightEyeOpenProbability) / 2f
            leftEyeOpenProbability != null -> leftEyeOpenProbability
            rightEyeOpenProbability != null -> rightEyeOpenProbability
            else -> null
        }
        if (eyesOpen != null && eyesOpen < 0.28f) {
            return "eyes closed / sleepy"
        }
        if (smilingProbability != null) {
            if (smilingProbability >= 0.65f) return "smiling happily"
            if (smilingProbability >= 0.35f) return "relaxed / slight smile"
            if (smilingProbability < 0.12f) return "focused / serious"
        }
        return "neutral / attentive"
    }

    /**
     * Extracts an eye-aligned, illumination-normalized 336-D face descriptor combining
     * canonical spatial luminance, local gradient texture, and facial landmark proportions.
     */
    fun extractFaceDescriptor(source: Bitmap, face: Face): FloatArray? {
        val patch = cropAlignedFace(source, face) ?: return null
        return try {
            val pixels = IntArray(PATCH_SIZE * PATCH_SIZE)
            patch.getPixels(pixels, 0, PATCH_SIZE, 0, 0, PATCH_SIZE, PATCH_SIZE)

            // Convert to grayscale luminance [0..1]
            val lum = FloatArray(PATCH_SIZE * PATCH_SIZE)
            var mean = 0.0
            for (i in pixels.indices) {
                val c = pixels[i]
                val r = Color.red(c)
                val g = Color.green(c)
                val b = Color.blue(c)
                val y = (0.299f * r + 0.587f * g + 0.114f * b) / 255f
                lum[i] = y
                mean += y
            }
            mean /= lum.size

            // Zero-mean unit-variance illumination normalization
            var variance = 0.0
            for (y in lum) {
                val d = y - mean
                variance += d * d
            }
            val std = sqrt(variance / lum.size).toFloat().coerceAtLeast(0.05f)
            for (i in lum.indices) {
                lum[i] = ((lum[i] - mean.toFloat()) / std).coerceIn(-3f, 3f)
            }

            val descriptor = FloatArray(DESCRIPTOR_DIM)
            var idx = 0

            // 1. 16x16 mean-pooled normalized luminance grid (256 dims)
            val cellSize = PATCH_SIZE / GRID_SIZE // 4x4 px per cell
            for (gy in 0 until GRID_SIZE) {
                for (gx in 0 until GRID_SIZE) {
                    var sum = 0f
                    val startY = gy * cellSize
                    val startX = gx * cellSize
                    for (dy in 0 until cellSize) {
                        val rowOffset = (startY + dy) * PATCH_SIZE + startX
                        for (dx in 0 until cellSize) {
                            sum += lum[rowOffset + dx]
                        }
                    }
                    descriptor[idx++] = sum / (cellSize * cellSize)
                }
            }

            // 2. 8x8 local Sobel-like gradient energy texture map (64 dims)
            val gradBlockSize = PATCH_SIZE / 8 // 8x8 px per block
            for (by in 0 until 8) {
                for (bx in 0 until 8) {
                    var energy = 0f
                    val sy = by * gradBlockSize
                    val sx = bx * gradBlockSize
                    for (dy in 0 until gradBlockSize) {
                        val y = (sy + dy).coerceIn(1, PATCH_SIZE - 2)
                        for (dx in 0 until gradBlockSize) {
                            val x = (sx + dx).coerceIn(1, PATCH_SIZE - 2)
                            val gxVal = lum[y * PATCH_SIZE + (x + 1)] - lum[y * PATCH_SIZE + (x - 1)]
                            val gyVal = lum[(y + 1) * PATCH_SIZE + x] - lum[(y - 1) * PATCH_SIZE + x]
                            energy += hypot(gxVal.toDouble(), gyVal.toDouble()).toFloat()
                        }
                    }
                    descriptor[idx++] = (energy / (gradBlockSize * gradBlockSize)) * 0.7f
                }
            }

            // 3. Geometric landmark ratio features (16 dims)
            val geom = extractGeometricFeatures(face)
            for (g in geom) {
                descriptor[idx++] = g * 0.85f
            }

            l2Normalize(descriptor)
        } finally {
            if (!patch.isRecycled) patch.recycle()
        }
    }

    private fun extractGeometricFeatures(face: Face): FloatArray {
        val out = FloatArray(GEOM_DIMS)
        val box = face.boundingBox
        val w = box.width().toFloat().coerceAtLeast(1f)
        val h = box.height().toFloat().coerceAtLeast(1f)
        val cx = box.exactCenterX()
        val cy = box.exactCenterY()

        val leftEye = face.getLandmark(FaceLandmark.LEFT_EYE)?.position
        val rightEye = face.getLandmark(FaceLandmark.RIGHT_EYE)?.position
        val nose = face.getLandmark(FaceLandmark.NOSE_BASE)?.position
        val mouthLeft = face.getLandmark(FaceLandmark.MOUTH_LEFT)?.position
        val mouthRight = face.getLandmark(FaceLandmark.MOUTH_RIGHT)?.position
        val mouthBottom = face.getLandmark(FaceLandmark.MOUTH_BOTTOM)?.position

        out[0] = (w / h).coerceIn(0.4f, 1.8f)

        val interEye = if (leftEye != null && rightEye != null) {
            hypot((rightEye.x - leftEye.x).toDouble(), (rightEye.y - leftEye.y).toDouble()).toFloat()
        } else {
            w * 0.42f
        }
        val normScale = interEye.coerceAtLeast(1f)

        out[1] = (interEye / w).coerceIn(0.1f, 0.9f)
        if (leftEye != null && rightEye != null) {
            val eyeMidX = (leftEye.x + rightEye.x) / 2f
            val eyeMidY = (leftEye.y + rightEye.y) / 2f
            out[2] = ((eyeMidX - cx) / w).coerceIn(-0.5f, 0.5f)
            out[3] = ((eyeMidY - cy) / h).coerceIn(-0.5f, 0.5f)

            if (nose != null) {
                out[4] = ((nose.y - eyeMidY) / normScale).coerceIn(0f, 2f)
                out[5] = ((nose.x - eyeMidX) / normScale).coerceIn(-0.5f, 0.5f)
                out[6] = hypot((nose.x - leftEye.x).toDouble(), (nose.y - leftEye.y).toDouble()).toFloat() / normScale
                out[7] = hypot((nose.x - rightEye.x).toDouble(), (nose.y - rightEye.y).toDouble()).toFloat() / normScale
            }
            if (mouthLeft != null && mouthRight != null) {
                val mouthW = hypot((mouthRight.x - mouthLeft.x).toDouble(), (mouthRight.y - mouthLeft.y).toDouble()).toFloat()
                val mouthMidX = (mouthLeft.x + mouthRight.x) / 2f
                val mouthMidY = (mouthLeft.y + mouthRight.y) / 2f
                out[8] = (mouthW / normScale).coerceIn(0.2f, 2f)
                out[9] = ((mouthMidY - eyeMidY) / normScale).coerceIn(0.2f, 2.5f)
                out[10] = ((mouthMidX - eyeMidX) / normScale).coerceIn(-0.5f, 0.5f)
                if (nose != null) {
                    out[11] = ((mouthMidY - nose.y) / normScale).coerceIn(0f, 1.5f)
                }
            }
            if (mouthBottom != null && nose != null) {
                out[12] = ((mouthBottom.y - nose.y) / normScale).coerceIn(0.1f, 2f)
            }
        }

        // Mild head pose normalization features
        out[13] = (face.headEulerAngleY / 45f).coerceIn(-1f, 1f)
        out[14] = (face.headEulerAngleZ / 45f).coerceIn(-1f, 1f)
        out[15] = (face.headEulerAngleX / 45f).coerceIn(-1f, 1f)
        return out
    }

    private fun cropAlignedFace(source: Bitmap, face: Face): Bitmap? {
        if (source.width <= 0 || source.height <= 0) return null
        val box = Rect(face.boundingBox)
        if (box.width() < 20 || box.height() < 20) return null

        val leftEye = face.getLandmark(FaceLandmark.LEFT_EYE)?.position
        val rightEye = face.getLandmark(FaceLandmark.RIGHT_EYE)?.position

        // Slightly tighter crop around eyes-nose-mouth core for background invariance
        val cx: Float
        val cy: Float
        val cropSize: Float
        val angleDeg: Float

        if (leftEye != null && rightEye != null) {
            val dx = rightEye.x - leftEye.x
            val dy = rightEye.y - leftEye.y
            val eyeDist = hypot(dx.toDouble(), dy.toDouble()).toFloat()
            if (eyeDist < 8f) return null
            // Standardize angle so eyes are horizontal
            angleDeg = -Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
            val midX = (leftEye.x + rightEye.x) / 2f
            val midY = (leftEye.y + rightEye.y) / 2f
            // Shift center slightly below eyes toward nose bridge
            val rad = Math.toRadians(-angleDeg.toDouble())
            cx = midX - (sin(rad) * eyeDist * 0.38f).toFloat()
            cy = midY + (cos(rad) * eyeDist * 0.38f).toFloat()
            cropSize = eyeDist * 2.55f
        } else {
            angleDeg = -face.headEulerAngleZ
            cx = box.exactCenterX()
            cy = box.exactCenterY()
            cropSize = max(box.width(), box.height()) * 0.92f
        }

        if (cropSize < 16f) return null

        val output = Bitmap.createBitmap(PATCH_SIZE, PATCH_SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val matrix = Matrix().apply {
            postTranslate(-cx, -cy)
            postRotate(angleDeg)
            val scale = PATCH_SIZE / cropSize
            postScale(scale, scale)
            postTranslate(PATCH_SIZE / 2f, PATCH_SIZE / 2f)
        }
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        canvas.drawColor(Color.GRAY)
        canvas.drawBitmap(source, matrix, paint)
        return output
    }
}
