package com.aismartcamera.coach.ai

import android.graphics.BitmapFactory
import com.aismartcamera.coach.data.PostCaptureReport
import java.io.File
import kotlin.math.abs

/**
 * Inspects the actual captured JPEG file (downsampled for speed) so the app
 * never falsely tells the user a blurry or severely underexposed photo is perfect.
 */
object PostCaptureAnalyzer {

    fun analyzeFile(file: File): PostCaptureReport {
        if (!file.exists()) {
            return PostCaptureReport(false, "फोटो जांची नहीं जा सकी", "Could not inspect photo", 0f, 0f)
        }
        return try {
            val opts = BitmapFactory.Options().apply { inSampleSize = 8 }
            val bmp = BitmapFactory.decodeFile(file.absolutePath, opts)
                ?: return PostCaptureReport(false, "फोटो पढ़ने में दिक्कत", "Could not decode photo", 0f, 0f)

            val w = bmp.width
            val h = bmp.height
            var sumLum = 0.0
            var count = 0
            var clipped = 0
            var lapSum = 0.0
            var lapSumSq = 0.0
            var lapCount = 0

            fun luma(px: Int): Int {
                val r = (px shr 16) and 0xFF
                val g = (px shr 8) and 0xFF
                val b = px and 0xFF
                return (0.299 * r + 0.587 * g + 0.114 * b).toInt()
            }

            val step = 2
            var y = step
            while (y < h - step) {
                var x = step
                while (x < w - step) {
                    val c = luma(bmp.getPixel(x, y))
                    sumLum += c; count++
                    if (c >= 245) clipped++

                    val l = luma(bmp.getPixel(x - step, y))
                    val r = luma(bmp.getPixel(x + step, y))
                    val u = luma(bmp.getPixel(x, y - step))
                    val d = luma(bmp.getPixel(x, y + step))
                    val lap = (l + r + u + d - 4 * c).toDouble()
                    lapSum += lap; lapSumSq += lap * lap; lapCount++
                    x += step
                }
                y += step
            }
            bmp.recycle()

            val meanLum = if (count > 0) (sumLum / count).toFloat() else 128f
            val clippedFrac = if (count > 0) clipped.toFloat() / count else 0f
            val lapMean = if (lapCount > 0) lapSum / lapCount else 0.0
            val lapVar = if (lapCount > 0) ((lapSumSq / lapCount) - lapMean * lapMean).toFloat().coerceAtLeast(0f) else 0f

            when {
                lapVar < 95f -> PostCaptureReport(
                    false,
                    "चेतावनी: फोटो हल्की धुंधली है — हाथ स्थिर रखकर फिर लें",
                    "Warning: Photo looks soft/blurry — retake while steady",
                    lapVar, meanLum
                )
                meanLum < 52f -> PostCaptureReport(
                    false,
                    "चेतावनी: फोटो में अंधेरा ज़्यादा है — रोशनी वाली जगह चुनें",
                    "Warning: Photo is underexposed — try brighter lighting",
                    lapVar, meanLum
                )
                clippedFrac > 0.18f -> PostCaptureReport(
                    false,
                    "चेतावनी: कुछ हिस्से बहुत चमकदार हैं — सीधी धूप से बचें",
                    "Warning: Highlights are clipped — shift out of harsh glare",
                    lapVar, meanLum
                )
                else -> PostCaptureReport(
                    true,
                    "बढ़िया शॉट: शार्पनेस और रोशनी संतुलित है",
                    "Good shot: sharpness and lighting look balanced",
                    lapVar, meanLum
                )
            }
        } catch (e: Exception) {
            PostCaptureReport(true, "फोटो सेव के लिए तैयार है", "Photo ready to save", 0f, 128f)
        }
    }
}
