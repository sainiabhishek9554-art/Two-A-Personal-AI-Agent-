package com.Two.assistant.vision

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.camera.core.ImageProxy
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetector
import com.google.mlkit.vision.face.FaceDetectorOptions
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlin.math.max

data class EnrollmentScanResult(
    val faceCount: Int,
    val qualityHint: String,
    val moodHint: String,
    val descriptor: FloatArray?
)

object FaceRecognitionEngine {
    private val detector: FaceDetector by lazy {
        val opts = FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
            .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
            .setMinFaceSize(0.18f)
            .build()
        FaceDetection.getClient(opts)
    }

    private val isBusy = AtomicBoolean(false)
    private val lastJpegEmitMs = AtomicLong(0L)
    private val lastRecognitionEvalMs = AtomicLong(0L)

    // Simple temporal smoothing across consecutive frames to prevent label flicker
    private var lastCandidateName: String? = null
    private var consecutiveHits: Int = 0
    private var missStreak: Int = 0

    fun resetSmoothing() {
        lastCandidateName = null
        consecutiveHits = 0
        missStreak = 0
        lastJpegEmitMs.set(0L)
        lastRecognitionEvalMs.set(0L)
    }

    /**
     * Converts CameraX ImageProxy to upright scaled Bitmap, runs ML Kit detection + on-device
     * face recognition, updates VisionStateManager, and emits throttled JPEG frames (~1500ms)
     * for Gemini Live / Vision. Always closes [imageProxy].
     */
    fun processLiveImageProxy(
        context: Context,
        imageProxy: ImageProxy,
        isFrontCamera: Boolean,
        onThrottledJpegFrame: ((ByteArray) -> Unit)? = null
    ) {
        if (!isBusy.compareAndSet(false, true)) {
            imageProxy.close()
            return
        }

        val uprightBitmap = try {
            imageProxyToUprightBitmap(imageProxy, isFrontCamera = isFrontCamera, maxDimension = 480)
        } catch (_: Throwable) {
            null
        } finally {
            imageProxy.close()
        }

        if (uprightBitmap == null) {
            isBusy.set(false)
            return
        }

        // Throttled JPEG frame storage & Live streaming (~1500ms)
        val now = System.currentTimeMillis()
        if (now - lastJpegEmitMs.get() >= 1500L) {
            lastJpegEmitMs.set(now)
            val jpegBytes = compressBitmapToJpeg(uprightBitmap, quality = 72)
            if (jpegBytes != null) {
                VisionStateManager.updateFrameJpeg(jpegBytes)
                onThrottledJpegFrame?.invoke(jpegBytes)
            }
        }

        // Throttle ML Kit face analysis slightly (~220ms) for cool battery & smooth FPS
        if (now - lastRecognitionEvalMs.get() < 220L) {
            if (!uprightBitmap.isRecycled) uprightBitmap.recycle()
            isBusy.set(false)
            return
        }
        lastRecognitionEvalMs.set(now)

        val profiles = FaceProfileStore.ensureLoaded(context)
        val inputImage = InputImage.fromBitmap(uprightBitmap, 0)
        detector.process(inputImage)
            .addOnSuccessListener { faces ->
                handleLiveFaces(uprightBitmap, faces, profiles)
            }
            .addOnFailureListener {
                VisionStateManager.updateRecognition(
                    faceCount = 0,
                    recognizedName = null,
                    isOwner = false,
                    confidencePercent = 0,
                    moodHint = ""
                )
            }
            .addOnCompleteListener {
                if (!uprightBitmap.isRecycled) uprightBitmap.recycle()
                isBusy.set(false)
            }
    }

    /**
     * Used on the Face Enrollment screen to evaluate the live front camera frame and extract a
     * descriptor for capture. Always closes [imageProxy].
     */
    fun processEnrollmentImageProxy(
        context: Context,
        imageProxy: ImageProxy,
        onResult: (EnrollmentScanResult) -> Unit
    ) {
        if (!isBusy.compareAndSet(false, true)) {
            imageProxy.close()
            return
        }

        val uprightBitmap = try {
            imageProxyToUprightBitmap(imageProxy, isFrontCamera = true, maxDimension = 520)
        } catch (_: Throwable) {
            null
        } finally {
            imageProxy.close()
        }

        if (uprightBitmap == null) {
            isBusy.set(false)
            return
        }

        val profiles = FaceProfileStore.ensureLoaded(context)
        val inputImage = InputImage.fromBitmap(uprightBitmap, 0)
        detector.process(inputImage)
            .addOnSuccessListener { faces ->
                val result = evaluateEnrollmentFaces(uprightBitmap, faces, profiles)
                onResult(result)
            }
            .addOnFailureListener {
                onResult(
                    EnrollmentScanResult(
                        faceCount = 0,
                        qualityHint = "Camera warming up...",
                        moodHint = "",
                        descriptor = null
                    )
                )
            }
            .addOnCompleteListener {
                if (!uprightBitmap.isRecycled) uprightBitmap.recycle()
                isBusy.set(false)
            }
    }

    suspend fun analyzeBitmap(bitmap: Bitmap): EnrollmentScanResult = suspendCoroutine { cont ->
        val inputImage = InputImage.fromBitmap(bitmap, 0)
        detector.process(inputImage)
            .addOnSuccessListener { faces ->
                cont.resume(evaluateEnrollmentFaces(bitmap, faces, emptyList()))
            }
            .addOnFailureListener {
                cont.resume(EnrollmentScanResult(0, "Detection failed", "", null))
            }
    }

    private fun handleLiveFaces(
        bitmap: Bitmap,
        faces: List<Face>,
        profiles: List<FaceProfile>
    ) {
        if (faces.isEmpty()) {
            missStreak++
            if (missStreak >= 3) {
                lastCandidateName = null
                consecutiveHits = 0
                VisionStateManager.updateRecognition(
                    faceCount = 0,
                    recognizedName = null,
                    isOwner = false,
                    confidencePercent = 0,
                    moodHint = ""
                )
            }
            return
        }

        missStreak = 0
        // Pick largest / primary face in frame
        val primaryFace = faces.maxByOrNull { it.boundingBox.width() * it.boundingBox.height() } ?: faces.first()
        val mood = FaceEmbeddingUtils.computeMoodHint(
            primaryFace.smilingProbability,
            primaryFace.leftEyeOpenProbability,
            primaryFace.rightEyeOpenProbability
        )

        val descriptor = FaceEmbeddingUtils.extractFaceDescriptor(bitmap, primaryFace)
        val match = if (descriptor != null) {
            FaceEmbeddingUtils.findBestMatch(descriptor, profiles)
        } else null

        if (match != null) {
            if (lastCandidateName == match.profile.name) {
                consecutiveHits++
            } else {
                lastCandidateName = match.profile.name
                consecutiveHits = 1
            }

            // Confirm after 2 matching frames (or immediately if very high similarity >= 0.85)
            val confirmed = consecutiveHits >= 2 || match.similarity >= 0.85f
            if (confirmed) {
                VisionStateManager.updateRecognition(
                    faceCount = faces.size,
                    recognizedName = match.profile.name,
                    isOwner = match.profile.isOwner,
                    confidencePercent = match.confidencePercent,
                    moodHint = mood
                )
            } else {
                VisionStateManager.updateRecognition(
                    faceCount = faces.size,
                    recognizedName = null,
                    isOwner = false,
                    confidencePercent = 0,
                    moodHint = mood
                )
            }
        } else {
            lastCandidateName = null
            consecutiveHits = 0
            VisionStateManager.updateRecognition(
                faceCount = faces.size,
                recognizedName = null,
                isOwner = false,
                confidencePercent = 0,
                moodHint = mood
            )
        }
    }

    private fun evaluateEnrollmentFaces(
        bitmap: Bitmap,
        faces: List<Face>,
        profiles: List<FaceProfile>
    ): EnrollmentScanResult {
        if (faces.isEmpty()) {
            return EnrollmentScanResult(
                faceCount = 0,
                qualityHint = "Position your face inside the frame",
                moodHint = "",
                descriptor = null
            )
        }
        if (faces.size > 1) {
            return EnrollmentScanResult(
                faceCount = faces.size,
                qualityHint = "Multiple faces detected — only 1 face at a time for enrollment",
                moodHint = "",
                descriptor = null
            )
        }
        val face = faces.first()
        val box = face.boundingBox
        val minSize = minOf(bitmap.width, bitmap.height)
        val ratio = box.width().toFloat() / max(1, minSize).toFloat()
        val mood = FaceEmbeddingUtils.computeMoodHint(
            face.smilingProbability,
            face.leftEyeOpenProbability,
            face.rightEyeOpenProbability
        )

        if (ratio < 0.22f) {
            return EnrollmentScanResult(
                faceCount = 1,
                qualityHint = "Move a little closer to the camera",
                moodHint = mood,
                descriptor = null
            )
        }
        if (kotlin.math.abs(face.headEulerAngleY) > 25f) {
            return EnrollmentScanResult(
                faceCount = 1,
                qualityHint = "Look straight toward the camera",
                moodHint = mood,
                descriptor = null
            )
        }

        val descriptor = FaceEmbeddingUtils.extractFaceDescriptor(bitmap, face)
        val liveMatch = if (descriptor != null && profiles.isNotEmpty()) {
            FaceEmbeddingUtils.findBestMatch(descriptor, profiles)
        } else null

        val hint = if (liveMatch != null) {
            "Recognized: ${liveMatch.profile.name}${if (liveMatch.profile.isOwner) " (Owner)" else ""} • ${liveMatch.confidencePercent}%"
        } else {
            "Face locked & clear • Ready to capture ($mood)"
        }

        return EnrollmentScanResult(
            faceCount = 1,
            qualityHint = hint,
            moodHint = mood,
            descriptor = descriptor
        )
    }

    private fun imageProxyToUprightBitmap(
        imageProxy: ImageProxy,
        isFrontCamera: Boolean,
        maxDimension: Int
    ): Bitmap? {
        val raw = imageProxy.toBitmap()
        val rotation = imageProxy.imageInfo.rotationDegrees
        val srcW = raw.width
        val srcH = raw.height
        if (srcW <= 0 || srcH <= 0) {
            raw.recycle()
            return null
        }

        val matrix = Matrix()
        if (rotation != 0) {
            matrix.postRotate(rotation.toFloat())
        }
        if (isFrontCamera) {
            matrix.postScale(-1f, 1f)
        }

        val rotatedW = if (rotation == 90 || rotation == 270) srcH else srcW
        val rotatedH = if (rotation == 90 || rotation == 270) srcW else srcH
        val maxSide = max(rotatedW, rotatedH).toFloat()
        if (maxSide > maxDimension.toFloat()) {
            val scale = maxDimension.toFloat() / maxSide
            matrix.postScale(scale, scale)
        }

        val transformed = Bitmap.createBitmap(raw, 0, 0, srcW, srcH, matrix, true)
        if (transformed !== raw && !raw.isRecycled) {
            raw.recycle()
        }
        return transformed
    }

    private fun compressBitmapToJpeg(bitmap: Bitmap, quality: Int): ByteArray? {
        return try {
            val baos = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, baos)
            baos.toByteArray()
        } catch (_: Exception) {
            null
        }
    }
}
