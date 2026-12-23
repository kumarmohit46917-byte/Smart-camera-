package com.aismartcamera.coach.ai

import androidx.camera.core.ImageProxy
import com.aismartcamera.coach.data.LightingType
import com.aismartcamera.coach.data.QualityMetrics
import kotlin.math.abs

/**
 * Pure-Kotlin on-device analyzer on CameraX Y-plane luminance:
 * - Mean exposure, highlight clipping (harsh sunlight), backlight contrast
 * - Left vs right directional light imbalance
 * - Laplacian variance sharpness/blur proxy
 * - Outer-margin edge density (background clutter & document alignment proxy)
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

        val step = (width / 64).coerceAtLeast(4)
        var sumAll = 0L; var countAll = 0L
        var sumCenter = 0L; var countCenter = 0L
        var sumBorder = 0L; var countBorder = 0L
        var sumLeft = 0L; var countLeft = 0L
        var sumRight = 0L; var countRight = 0L
        var clippedCount = 0L

        var lapSum = 0.0; var lapSumSq = 0.0; var lapCount = 0
        var edgeHits = 0; var edgeSamples = 0
        var bgClutterHits = 0; var bgClutterSamples = 0

        val xMin = width / 4; val xMax = (width * 3) / 4
        val yMin = height / 4; val yMax = (height * 3) / 4
        val halfX = width / 2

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
                sumAll += c; countAll++
                if (c >= 245) clippedCount++

                if (x < halfX) { sumLeft += c; countLeft++ } else { sumRight += c; countRight++ }

                val inCenter = x in xMin..xMax && y in yMin..yMax
                if (inCenter) { sumCenter += c; countCenter++ } else { sumBorder += c; countBorder++ }

                val l = sampleY(x - step, y)
                val r = sampleY(x + step, y)
                val u = sampleY(x, y - step)
                val d = sampleY(x, y + step)
                val lap = (l + r + u + d - 4 * c).toDouble()
                lapSum += lap; lapSumSq += lap * lap; lapCount++

                val grad = abs(r - l) + abs(d - u)
                val nearEdge = x in (width / 16)..(width / 5) ||
                    x in ((width * 4) / 5)..((width * 15) / 16) ||
                    y in (height / 16)..(height / 5) ||
                    y in ((height * 4) / 5)..((height * 15) / 16)
                if (nearEdge) {
                    if (grad > 38) edgeHits++
                    edgeSamples++
                }
                if (!inCenter) {
                    if (grad > 52) bgClutterHits++
                    bgClutterSamples++
                }
                x += step
            }
            y += step
        }

        val meanLum = if (countAll > 0) sumAll.toFloat() / countAll else 128f
        val centerLum = if (countCenter > 0) sumCenter.toFloat() / countCenter else meanLum
        val borderLum = if (countBorder > 0) sumBorder.toFloat() / countBorder else meanLum
        val leftLum = if (countLeft > 0) sumLeft.toFloat() / countLeft else meanLum
        val rightLum = if (countRight > 0) sumRight.toFloat() / countRight else meanLum
        val clippedFrac = if (countAll > 0) clippedCount.toFloat() / countAll else 0f

        val lapMean = if (lapCount > 0) lapSum / lapCount else 0.0
        val lapVar = if (lapCount > 0) ((lapSumSq / lapCount) - lapMean * lapMean).toFloat().coerceAtLeast(0f) else 0f
        val edgeScore = if (edgeSamples > 0) (edgeHits.toFloat() / edgeSamples).coerceIn(0f, 1f) else 0f
        val clutterScore = if (bgClutterSamples > 0) (bgClutterHits.toFloat() / bgClutterSamples).coerceIn(0f, 1f) else 0f

        val isLowLight = meanLum < 58f
        val isBacklit = borderLum > 175f && (borderLum - centerLum) > 56f
        val isOverExposed = meanLum > 220f || clippedFrac > 0.14f
        val sideDiff = abs(leftLum - rightLum)

        val lightingType = when {
            isLowLight -> LightingType.LOW_LIGHT
            isBacklit -> LightingType.BACKLIT
            isOverExposed -> LightingType.HARSH_OVEREXPOSED
            sideDiff > 54f && leftLum > rightLum -> LightingType.UNEVEN_SIDE_LEFT
            sideDiff > 54f && rightLum > leftLum -> LightingType.UNEVEN_SIDE_RIGHT
            else -> LightingType.SOFT_EVEN
        }

        return QualityMetrics(
            meanLuminance = meanLum,
            centerLuminance = centerLum,
            borderLuminance = borderLum,
            leftLuminance = leftLum,
            rightLuminance = rightLum,
            clippedHighlightFraction = clippedFrac,
            sharpnessVariance = lapVar,
            backgroundClutterScore = clutterScore,
            documentEdgeScore = edgeScore,
            lightingType = lightingType,
            isLowLight = isLowLight,
            isOverExposed = isOverExposed,
            isBacklit = isBacklit,
            isSharp = lapVar > 140f,
            isBackgroundBusy = clutterScore > 0.42f
        )
    }
}
