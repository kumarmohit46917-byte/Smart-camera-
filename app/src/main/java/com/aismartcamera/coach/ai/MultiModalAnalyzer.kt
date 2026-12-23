package com.aismartcamera.coach.ai

import android.graphics.RectF
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.aismartcamera.coach.data.DetectedItem
import com.aismartcamera.coach.data.PhotoMode
import com.aismartcamera.coach.data.QualityMetrics
import com.aismartcamera.coach.data.SubjectDetection
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.objects.ObjectDetection
import com.google.mlkit.vision.objects.defaults.ObjectDetectorOptions
import com.google.mlkit.vision.pose.PoseDetection
import com.google.mlkit.vision.pose.PoseLandmark
import com.google.mlkit.vision.pose.defaults.PoseDetectorOptions

class MultiModalAnalyzer(
    private val modeProvider: () -> PhotoMode,
    private val isFrontCameraProvider: () -> Boolean,
    private val onResult: (SubjectDetection, QualityMetrics) -> Unit
) : ImageAnalysis.Analyzer {

    private var lastAnalyzedMs = 0L
    private val minIntervalMs = 220L

    private val faceDetector = FaceDetection.getClient(
        FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
            .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
            .setMinFaceSize(0.12f)
            .enableTracking()
            .build()
    )

    private val poseDetector = PoseDetection.getClient(
        PoseDetectorOptions.Builder()
            .setDetectorMode(PoseDetectorOptions.STREAM_MODE)
            .build()
    )

    private val objectDetector = ObjectDetection.getClient(
        ObjectDetectorOptions.Builder()
            .setDetectorMode(ObjectDetectorOptions.STREAM_MODE)
            .enableMultipleObjects()
            .build()
    )

    @OptIn(ExperimentalGetImage::class)
    override fun analyze(imageProxy: ImageProxy) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastAnalyzedMs < minIntervalMs) {
            imageProxy.close()
            return
        }
        val mediaImage = imageProxy.image
        if (mediaImage == null) {
            imageProxy.close()
            return
        }
        lastAnalyzedMs = now

        val quality = ImageQualityAnalyzer.analyze(imageProxy)
        val rotation = imageProxy.imageInfo.rotationDegrees
        val rotatedWidth = if (rotation == 90 || rotation == 270) imageProxy.height.toFloat() else imageProxy.width.toFloat()
        val rotatedHeight = if (rotation == 90 || rotation == 270) imageProxy.width.toFloat() else imageProxy.height.toFloat()
        val isFront = isFrontCameraProvider()
        val mode = modeProvider()

        fun normalizeBox(left: Float, top: Float, right: Float, bottom: Float): RectF {
            var nl = (left / rotatedWidth).coerceIn(0f, 1f)
            var nr = (right / rotatedWidth).coerceIn(0f, 1f)
            val nt = (top / rotatedHeight).coerceIn(0f, 1f)
            val nb = (bottom / rotatedHeight).coerceIn(0f, 1f)
            if (isFront) {
                val mirroredL = 1f - nr
                val mirroredR = 1f - nl
                nl = mirroredL
                nr = mirroredR
            }
            return RectF(nl, nt, nr, nb)
        }

        val inputImage = InputImage.fromMediaImage(mediaImage, rotation)

        when (mode) {
            PhotoMode.SINGLE_PERSON, PhotoMode.GROUP -> {
                faceDetector.process(inputImage)
                    .addOnSuccessListener { faces ->
                        val items = faces.map { f ->
                            val b = f.boundingBox
                            DetectedItem(
                                id = f.trackingId,
                                box = normalizeBox(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat())
                            )
                        }
                        val boxes = items.map { it.box }
                        val unionBox = if (boxes.isNotEmpty()) {
                            RectF(
                                boxes.minOf { it.left },
                                boxes.minOf { it.top },
                                boxes.maxOf { it.right },
                                boxes.maxOf { it.bottom }
                            )
                        } else null
                        val eyesOk = faces.all { f ->
                            val l = f.leftEyeOpenProbability ?: 1f
                            val r = f.rightEyeOpenProbability ?: 1f
                            l > 0.35f && r > 0.35f
                        }
                        onResult(
                            SubjectDetection(
                                items = items,
                                boxes = boxes,
                                primaryBox = if (mode == PhotoMode.GROUP) unionBox else boxes.maxByOrNull { it.width() * it.height() },
                                eyesOpenOk = eyesOk,
                                faceCount = faces.size
                            ),
                            quality
                        )
                    }
                    .addOnCompleteListener { imageProxy.close() }
            }

            PhotoMode.FULL_BODY -> {
                poseDetector.process(inputImage)
                    .addOnSuccessListener { pose ->
                        val all = pose.allPoseLandmarks
                        if (all.isEmpty()) {
                            onResult(SubjectDetection(), quality)
                            return@addOnSuccessListener
                        }
                        val visible = all.filter { it.inFrameLikelihood > 0.55f }
                        if (visible.size < 6) {
                            onResult(SubjectDetection(), quality)
                            return@addOnSuccessListener
                        }
                        val rawLeft = visible.minOf { it.position.x }
                        val rawRight = visible.maxOf { it.position.x }
                        val rawTop = visible.minOf { it.position.y }
                        val rawBottom = visible.maxOf { it.position.y }
                        val box = normalizeBox(rawLeft, rawTop, rawRight, rawBottom)

                        val nose = pose.getPoseLandmark(PoseLandmark.NOSE)
                        val leftAnkle = pose.getPoseLandmark(PoseLandmark.LEFT_ANKLE)
                        val rightAnkle = pose.getPoseLandmark(PoseLandmark.RIGHT_ANKLE)
                        val hasAnkles = (leftAnkle?.inFrameLikelihood ?: 0f) > 0.5f ||
                            (rightAnkle?.inFrameLikelihood ?: 0f) > 0.5f

                        val headClipped = nose == null || nose.inFrameLikelihood < 0.5f || box.top < 0.04f
                        val feetClipped = !hasAnkles || box.bottom > 0.96f

                        onResult(
                            SubjectDetection(
                                items = listOf(DetectedItem(id = 0, box = box)),
                                boxes = listOf(box),
                                primaryBox = box,
                                headClippedTop = headClipped,
                                bodyClippedBottom = feetClipped,
                                fullBodyVisible = !headClipped && !feetClipped,
                                poseConfidenceOk = true
                            ),
                            quality
                        )
                    }
                    .addOnCompleteListener { imageProxy.close() }
            }

            PhotoMode.OBJECT -> {
                objectDetector.process(inputImage)
                    .addOnSuccessListener { objects ->
                        val items = objects.map { o ->
                            val b = o.boundingBox
                            DetectedItem(
                                id = o.trackingId,
                                box = normalizeBox(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat())
                            )
                        }
                        val boxes = items.map { it.box }
                        val primary = boxes.maxByOrNull { it.width() * it.height() }
                        onResult(
                            SubjectDetection(
                                items = items,
                                boxes = boxes,
                                primaryBox = primary
                            ),
                            quality
                        )
                    }
                    .addOnCompleteListener { imageProxy.close() }
            }

            PhotoMode.LANDSCAPE, PhotoMode.DOCUMENT -> {
                onResult(SubjectDetection(), quality)
                imageProxy.close()
            }
        }
    }

    fun close() {
        faceDetector.close()
        poseDetector.close()
        objectDetector.close()
    }
}
