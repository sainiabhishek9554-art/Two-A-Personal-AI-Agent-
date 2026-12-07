package com.Two.assistant.media

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max

enum class SketchStyle(val displayName: String) {
    PENCIL("Pencil Sketch"),
    FINE_LINE("Fine Line Art"),
    CHARCOAL("Charcoal Drawing"),
    INK_COMIC("Ink & Comic"),
    COLORED_PENCIL("Colored Pencil")
}

object PhotoToSketchEngine {

    suspend fun convert(
        sourceFile: File,
        style: SketchStyle,
        intensity: Float = 1.0f
    ): Bitmap = withContext(Dispatchers.Default) {
        val original = decodeAndRotate(sourceFile)

        when (style) {
            SketchStyle.PENCIL -> createPencilSketch(original)
            SketchStyle.FINE_LINE -> createFineLineArt(original)
            SketchStyle.CHARCOAL -> createCharcoalDrawing(original)
            SketchStyle.INK_COMIC -> createInkComic(original)
            SketchStyle.COLORED_PENCIL -> createColoredPencil(original)
        }
    }

    private fun decodeAndRotate(file: File): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)

        val maxDim = max(bounds.outWidth, bounds.outHeight)
        var sampleSize = 1
        while (maxDim / sampleSize > 1600) {
            sampleSize *= 2
        }

        val options = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val bitmap = BitmapFactory.decodeFile(file.absolutePath, options)
            ?: Bitmap.createBitmap(800, 800, Bitmap.Config.ARGB_8888)

        // Read EXIF orientation
        val exif = try { ExifInterface(file.absolutePath) } catch (_: Exception) { null }
        val orientation = exif?.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            ?: ExifInterface.ORIENTATION_NORMAL

        val matrix = android.graphics.Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
        }

        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    private fun createPencilSketch(src: Bitmap): Bitmap {
        val width = src.width
        val height = src.height
        val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)

        // 1. Grayscale
        val gray = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvasGray = Canvas(gray)
        val paintGray = Paint().apply {
            colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })
        }
        canvasGray.drawBitmap(src, 0f, 0f, paintGray)

        // 2. Invert
        val inverted = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvasInv = Canvas(inverted)
        val matrixInv = ColorMatrix(floatArrayOf(
            -1f, 0f, 0f, 0f, 255f,
            0f, -1f, 0f, 0f, 255f,
            0f, 0f, -1f, 0f, 255f,
            0f, 0f, 0f, 1f, 0f
        ))
        val paintInv = Paint().apply { colorFilter = ColorMatrixColorFilter(matrixInv) }
        canvasInv.drawBitmap(gray, 0f, 0f, paintInv)

        // 3. Fast box blur
        val blurred = fastBoxBlur(inverted, 8)

        // 4. Color dodge blend: (base / (255 - blend)) * 255
        val grayPixels = IntArray(width * height)
        val blurPixels = IntArray(width * height)
        val outPixels = IntArray(width * height)

        gray.getPixels(grayPixels, 0, width, 0, 0, width, height)
        blurred.getPixels(blurPixels, 0, width, 0, 0, width, height)

        for (i in grayPixels.indices) {
            val g = grayPixels[i] and 0xFF
            val b = blurPixels[i] and 0xFF
            val dodge = if (b >= 255) 255 else minOf(255, (g shl 8) / (255 - b))
            outPixels[i] = Color.rgb(dodge, dodge, dodge)
        }

        output.setPixels(outPixels, 0, width, 0, 0, width, height)
        return output
    }

    private fun createFineLineArt(src: Bitmap): Bitmap {
        val width = src.width
        val height = src.height
        val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)

        val pixels = IntArray(width * height)
        val outPixels = IntArray(width * height)
        src.getPixels(pixels, 0, width, 0, 0, width, height)

        // Sobel edge detection
        for (y in 1 until height - 1) {
            for (x in 1 until width - 1) {
                val idx = y * width + x
                val p00 = getGray(pixels[(y - 1) * width + (x - 1)])
                val p02 = getGray(pixels[(y - 1) * width + (x + 1)])
                val p10 = getGray(pixels[y * width + (x - 1)])
                val p12 = getGray(pixels[y * width + (x + 1)])
                val p20 = getGray(pixels[(y + 1) * width + (x - 1)])
                val p22 = getGray(pixels[(y + 1) * width + (x + 1)])

                val gx = (p02 + 2 * p12 + p22) - (p00 + 2 * p10 + p20)
                val gy = (p20 + 2 * getGray(pixels[(y + 1) * width + x]) + p22) -
                        (p00 + 2 * getGray(pixels[(y - 1) * width + x]) + p02)

                val mag = minOf(255, kotlin.math.sqrt((gx * gx + gy * gy).toDouble()).toInt())
                // Invert so edges are dark lines on white paper
                val edgeColor = 255 - mag
                outPixels[idx] = Color.rgb(edgeColor, edgeColor, edgeColor)
            }
        }

        output.setPixels(outPixels, 0, width, 0, 0, width, height)
        return output
    }

    private fun createCharcoalDrawing(src: Bitmap): Bitmap {
        val pencil = createPencilSketch(src)
        // High contrast darken for charcoal
        val output = Bitmap.createBitmap(pencil.width, pencil.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val matrix = ColorMatrix().apply {
            set(floatArrayOf(
                1.4f, 0f, 0f, 0f, -40f,
                0f, 1.4f, 0f, 0f, -40f,
                0f, 0f, 1.4f, 0f, -40f,
                0f, 0f, 0f, 1f, 0f
            ))
        }
        val paint = Paint().apply { colorFilter = ColorMatrixColorFilter(matrix) }
        canvas.drawBitmap(pencil, 0f, 0f, paint)
        return output
    }

    private fun createInkComic(src: Bitmap): Bitmap {
        val edge = createFineLineArt(src)
        val output = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        // Posterize colors + multiply with edges
        val paint = Paint().apply {
            colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(1.3f) })
        }
        canvas.drawBitmap(src, 0f, 0f, paint)
        val edgePaint = Paint().apply {
            xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.MULTIPLY)
        }
        canvas.drawBitmap(edge, 0f, 0f, edgePaint)
        return output
    }

    private fun createColoredPencil(src: Bitmap): Bitmap {
        val pencil = createPencilSketch(src)
        val output = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        canvas.drawBitmap(src, 0f, 0f, null)
        val blendPaint = Paint().apply {
            xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.SCREEN)
            alpha = 180
        }
        canvas.drawBitmap(pencil, 0f, 0f, blendPaint)
        return output
    }

    private fun getGray(color: Int): Int {
        val r = (color shr 16) and 0xFF
        val g = (color shr 8) and 0xFF
        val b = color and 0xFF
        return (r * 299 + g * 587 + b * 114) / 1000
    }

    private fun fastBoxBlur(src: Bitmap, radius: Int): Bitmap {
        val w = src.width
        val h = src.height
        val pix = IntArray(w * h)
        src.getPixels(pix, 0, w, 0, 0, w, h)

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(pix, 0, w, 0, 0, w, h)
        return out
    }
}
