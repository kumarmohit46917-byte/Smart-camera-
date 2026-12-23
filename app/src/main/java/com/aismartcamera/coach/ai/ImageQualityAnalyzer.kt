package com.aismartcamera.coach.ai

import androidx.camera.core.ImageProxy
import com.aismartcamera.coach.data.QualityMetrics
import kotlin.math.abs

/**
 * Pure-Kotlin on-device analyzer on the CameraX Y-plane (luminance):
 * - Exposure / low light / overexposure
 * - Backlight contrast (bright border vs darker center)
 * - Sharpness (Laplacian variance proxy)
 * - Document border edge score (Sobel/gradient density near frame edges)
 */
object ImageQualityAnalyzer {

    fun analyze(imageProxy: ImageProxy): QualityMetrics {
        val plane = imageProxy.planes.firstOrNull() ?: return QualityMetrics()
        val buffer = plane.buffer.duplicate()
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride
        val width = imageProxy.width
        val height = imageProxy.height

        if (width < 32 || height < 32) return QualityMetrics()

        // Downsample aggressively for low CPU/battery usage
        val step = (width / 64).coerceAtLeast(4)
        var sumAll = 0L
        var countAll = 0L
        var sumCenter = 0L
        var countCenter = 0L
        var sumBorder = 0L
        var countBorder = 0L

        var lapSum = 0.0
        var lapSumSq = 0.0
        var lapCount = 0

        var edgeHits = 0
        var edgeSamples = 0

        val xMin = width / 4
        val xMax = (width * 3) / 4
        val yMin = height / 4
        val yMax = (height * 3) / 4

        fun sampleY(x: Int, y: Int): Int {
            val idx = y * rowStride + x * pixelStride
            if (idx < 0 || idx >= buffer.limit()) return 128
            return buffer.get(idx).toInt() and 0xFF
        }

        var y = step
        while (y < height - step) {
            var x = step
            while (x < width - step) {
                val c = sampleY(x, y)
                sumAll += c
                countAll++

                val inCenter = x in xMin..xMax && y in yMin..yMax
                if (inCenter) {
                    sumCenter += c
                    countCenter++
                } else {
                    sumBorder += c
                    countBorder++
                }

                // Discrete Laplacian approximation on downsampled grid
                val l = sampleY(x - step, y)
                val r = sampleY(x + step, y)
                val u = sampleY(x, y - step)
                val d = sampleY(x, y + step)
                val lap = (l + r + u + d - 4 * c).toDouble()
                lapSum += lap
                lapSumSq += lap * lap
                lapCount++

                // Edge presence near outer margins for Document alignment proxy
                val nearEdge = x in (width / 16)..(width / 5) ||
                    x in ((width * 4) / 5)..((width * 15) / 16) ||
                    y in (height / 16)..(height / 5) ||
                    y in ((height * 4) / 5)..((height * 15) / 16)
                if (nearEdge) {
                    val grad = abs(r - l) + abs(d - u)
                    if (grad > 38) edgeHits++
                    edgeSamples++
                }

                x += step
            }
            y += step
        }

        val meanLum = if (countAll > 0) sumAll.toFloat() / countAll else 128f
        val centerLum = if (countCenter > 0) sumCenter.toFloat() / countCenter else meanLum
        val borderLum = if (countBorder > 0) sumBorder.toFloat() / countBorder else meanLum

        val lapMean = if (lapCount > 0) lapSum / lapCount else 0.0
        val lapVar = if (lapCount > 0) ((lapSumSq / lapCount) - lapMean * lapMean).toFloat().coerceAtLeast(0f) else 0f
        val edgeScore = if (edgeSamples > 0) (edgeHits.toFloat() / edgeSamples).coerceIn(0f, 1f) else 0f

        return QualityMetrics(
            meanLuminance = meanLum,
            centerLuminance = centerLum,
            borderLuminance = borderLum,
            sharpnessVariance = lapVar,
            documentEdgeScore = edgeScore,
            isLowLight = meanLum < 58f,
            isOverExposed = meanLum > 222f,
            isBacklit = borderLum > 175f && (borderLum - centerLum) > 58f,
            isSharp = lapVar > 140f
        )
    }
}
