package com.aismartcamera.coach.ai

import androidx.camera.core.ImageProxy
import com.aismartcamera.coach.data.LightingType
import com.aismartcamera.coach.data.QualityMetrics
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * Pure-Kotlin on-device analyzer on CameraX Y-plane luminance:
 * - Mean exposure, highlight clipping (harsh sunlight/glare), backlight contrast
 * - Left vs right directional light imbalance
 * - Laplacian variance sharpness/blur proxy
 * - Outer-margin edge density (background clutter & document framing)
 * - Dominant line skew angle via 2D structure tensor (catches crooked documents/horizons!)
 * - Document edge-clipping check (detects page touching/cut off by outer border)
 * - 4-quadrant shadow/uneven lighting check (detects hand or phone shadow across paper)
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

        // 4 quadrants inside the central 70% to detect shadows cast on a document
        var qTL = 0L; var cTL = 0L
        var qTR = 0L; var cTR = 0L
        var qBL = 0L; var cBL = 0L
        var qBR = 0L; var cBR = 0L

        // Extreme outer 4% border strip to catch clipped document edges
        var extremeEdgeHits = 0; var extremeEdgeSamples = 0

        // Structure tensor accumulators for dominant edge orientation (skew angle)
        var jxx = 0.0; var jyy = 0.0; var jxy = 0.0; var strongGradCount = 0

        var lapSum = 0.0; var lapSumSq = 0.0; var lapCount = 0
        var edgeHits = 0; var edgeSamples = 0
        var bgClutterHits = 0; var bgClutterSamples = 0
        var headBgHits = 0; var headBgSamples = 0
        var sideEdgeHits = 0; var sideEdgeSamples = 0

        val xMin = width / 4; val xMax = (width * 3) / 4
        val yMin = height / 4; val yMax = (height * 3) / 4
        val halfX = width / 2
        val halfY = height / 2
        val docXMin = (width * 0.15f).toInt(); val docXMax = (width * 0.85f).toInt()
        val docYMin = (height * 0.15f).toInt(); val docYMax = (height * 0.85f).toInt()
        val borderX = (width * 0.04f).toInt().coerceAtLeast(step)
        val borderY = (height * 0.04f).toInt().coerceAtLeast(step)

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

                if (x in docXMin..docXMax && y in docYMin..docYMax) {
                    if (x < halfX && y < halfY) { qTL += c; cTL++ }
                    else if (x >= halfX && y < halfY) { qTR += c; cTR++ }
                    else if (x < halfX && y >= halfY) { qBL += c; cBL++ }
                    else { qBR += c; cBR++ }
                }

                val l = sampleY(x - step, y)
                val r = sampleY(x + step, y)
                val u = sampleY(x, y - step)
                val d = sampleY(x, y + step)
                val lap = (l + r + u + d - 4 * c).toDouble()
                lapSum += lap; lapSumSq += lap * lap; lapCount++

                val dx = (r - l).toDouble()
                val dy = (d - u).toDouble()
                val grad = abs(dx) + abs(dy)

                // Accumulate structure tensor on crisp edges (text lines, paper border, architecture)
                if (grad > 45.0) {
                    jxx += dx * dx
                    jyy += dy * dy
                    jxy += dx * dy
                    strongGradCount++
                }

                val nearEdge = x in (width / 16)..(width / 5) ||
                    x in ((width * 4) / 5)..((width * 15) / 16) ||
                    y in (height / 16)..(height / 5) ||
                    y in ((height * 4) / 5)..((height * 15) / 16)
                if (nearEdge) {
                    if (grad > 38) edgeHits++
                    edgeSamples++
                }

                val atExtremeBorder = x <= borderX || x >= width - borderX ||
                    y <= borderY || y >= height - borderY
                if (atExtremeBorder) {
                    if (grad > 60) extremeEdgeHits++
                    extremeEdgeSamples++
                }

                if (!inCenter) {
                    if (grad > 52) bgClutterHits++
                    bgClutterSamples++
                }
                // Upper-center band where poles/wires/clutter poke out above head
                if (x in (width / 4)..((width * 3) / 4) && y in (height / 50)..((height * 24) / 100)) {
                    if (grad > 48) headBgHits++
                    headBgSamples++
                }
                // Extreme left/right 10% side strips for unwanted edge intrusions
                if (x < width / 10 || x > (width * 9) / 10) {
                    if (grad > 58) sideEdgeHits++
                    sideEdgeSamples++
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
        val headBgScore = if (headBgSamples > 0) (headBgHits.toFloat() / headBgSamples).coerceIn(0f, 1f) else 0f
        val sideEdgeFrac = if (sideEdgeSamples > 0) sideEdgeHits.toFloat() / sideEdgeSamples else 0f
        val sideEdgeIntrusion = sideEdgeFrac > 0.36f

        // Compute skew angle relative to horizontal/vertical axes using structure tensor.
        // Fold result into [-45°, +45°] where 0° means perfectly straight horizontal/vertical lines.
        val skewDegrees = if (strongGradCount >= 40) {
            val denom = jxx - jyy
            val rawAngleDeg = 0.5 * Math.toDegrees(atan2(2.0 * jxy, denom))
            // Fold mod 90° so both vertical (90°) and horizontal (0°) edges map to 0° skew
            var folded = ((rawAngleDeg % 90.0) + 90.0) % 90.0
            if (folded > 45.0) folded -= 90.0
            // Ignore weak/isotropic textures (circular objects, leaves, noise)
            val coherenceNum = sqrt((jxx - jyy) * (jxx - jyy) + 4.0 * jxy * jxy)
            val coherenceDen = (jxx + jyy).coerceAtLeast(1.0)
            val coherence = coherenceNum / coherenceDen
            if (coherence > 0.22) folded.toFloat() else 0f
        } else {
            0f
        }

        // Document edge clipping: if high-contrast text/paper edges hit the extreme 4% outer strip
        val extremeEdgeFrac = if (extremeEdgeSamples > 0) extremeEdgeHits.toFloat() / extremeEdgeSamples else 0f
        val documentEdgesClipped = extremeEdgeFrac > 0.16f

        // Document shadow / uneven lighting score across 4 inner quadrants
        val qMeans = listOfNotNull(
            if (cTL > 0) qTL.toFloat() / cTL else null,
            if (cTR > 0) qTR.toFloat() / cTR else null,
            if (cBL > 0) qBL.toFloat() / cBL else null,
            if (cBR > 0) qBR.toFloat() / cBR else null
        )
        val shadowSpread = if (qMeans.size >= 4) (qMeans.max() - qMeans.min()) else 0f
        val documentShadowScore = (shadowSpread / 90f).coerceIn(0f, 1f)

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
            headBackgroundClutter = headBgScore,
            sideEdgeIntrusion = sideEdgeIntrusion,
            documentEdgeScore = edgeScore,
            documentSkewDegrees = skewDegrees,
            documentEdgesClipped = documentEdgesClipped,
            documentShadowScore = documentShadowScore,
            lightingType = lightingType,
            isLowLight = isLowLight,
            isOverExposed = isOverExposed,
            isBacklit = isBacklit,
            isSharp = lapVar > 140f,
            isBackgroundBusy = clutterScore > 0.42f
        )
    }
}
