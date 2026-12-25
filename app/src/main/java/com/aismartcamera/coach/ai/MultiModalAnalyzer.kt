package com.aismartcamera.coach.ai

import android.graphics.RectF
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.aismartcamera.coach.data.DetectedItem
import com.aismartcamera.coach.data.DistractionType
import com.aismartcamera.coach.data.PhotoMode
import com.aismartcamera.coach.data.QualityMetrics
import com.aismartcamera.coach.data.SceneSuggestion
import com.aismartcamera.coach.data.SubjectDetection
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import com.google.mlkit.vision.objects.ObjectDetection
import com.google.mlkit.vision.objects.defaults.ObjectDetectorOptions
import com.google.mlkit.vision.pose.PoseDetection
import com.google.mlkit.vision.pose.PoseLandmark
import com.google.mlkit.vision.pose.defaults.PoseDetectorOptions

class MultiModalAnalyzer(
    private val modeProvider: () -> PhotoMode,
    private val isFrontCameraProvider: () -> Boolean,
    private val autoSceneEnabledProvider: () -> Boolean,
    private val onResult: (SubjectDetection, QualityMetrics) -> Unit,
    private val onSceneSuggestion: (SceneSuggestion?) -> Unit
) : ImageAnalysis.Analyzer {

    private var lastAnalyzedMs = 0L
    private val minIntervalMs = 220L

    private var lastSceneCheckMs = 0L
    private val sceneCheckIntervalMs = 900L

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

    private val imageLabeler = ImageLabeling.getClient(
        ImageLabelerOptions.Builder()
            .setConfidenceThreshold(0.55f)
            .build()
    )

    @OptIn(ExperimentalGetImage::class)
    override fun analyze(imageProxy: ImageProxy) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastAnalyzedMs < minIntervalMs) {
            imageProxy.close()
            return
        }
        val mediaImage = imageProxy.image ?: run {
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
        val shouldRunSceneLabeling = autoSceneEnabledProvider() && (now - lastSceneCheckMs >= sceneCheckIntervalMs)
        if (shouldRunSceneLabeling) {
            lastSceneCheckMs = now
        }

        fun normalizeBox(left: Float, top: Float, right: Float, bottom: Float): RectF {
            var nl = (left / rotatedWidth).coerceIn(0f, 1f)
            var nr = (right / rotatedWidth).coerceIn(0f, 1f)
            val nt = (top / rotatedHeight).coerceIn(0f, 1f)
            val nb = (bottom / rotatedHeight).coerceIn(0f, 1f)
            if (isFront) {
                val ml = 1f - nr
                val mr = 1f - nl
                nl = ml; nr = mr
            }
            return RectF(nl, nt, nr, nb)
        }

        val inputImage = InputImage.fromMediaImage(mediaImage, rotation)
        val pendingTasks = mutableListOf<Task<*>>()
        var detectedFaceCount = 0

        val primaryTask: Task<*>? = when (mode) {
            PhotoMode.SINGLE_PERSON, PhotoMode.SELFIE, PhotoMode.GROUP -> {
                val faceTask = faceDetector.process(inputImage)
                if (mode == PhotoMode.GROUP) {
                    faceTask.addOnSuccessListener { faces ->
                        detectedFaceCount = faces.size
                        val items = faces.map { f ->
                            val b = f.boundingBox
                            DetectedItem(
                                id = f.trackingId,
                                box = normalizeBox(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat())
                            )
                        }
                        val boxes = items.map { it.box }
                        val unionBox = if (boxes.isNotEmpty()) {
                            RectF(boxes.minOf { it.left }, boxes.minOf { it.top }, boxes.maxOf { it.right }, boxes.maxOf { it.bottom })
                        } else null
                        val eyesOk = faces.all { f ->
                            (f.leftEyeOpenProbability ?: 1f) > 0.35f && (f.rightEyeOpenProbability ?: 1f) > 0.35f
                        }
                        onResult(
                            SubjectDetection(
                                items = items,
                                boxes = boxes,
                                primaryBox = unionBox,
                                eyesOpenOk = eyesOk,
                                faceCount = faces.size
                            ),
                            quality
                        )
                    }
                } else {
                    // Run face + object detection together to spot unwanted background/foreground
                    // distractions while respecting intentional props held near torso/hands.
                    val objTask = objectDetector.process(inputImage)
                    pendingTasks.add(objTask)
                    Tasks.whenAllSuccess<Any>(faceTask, objTask).addOnSuccessListener { results ->
                        @Suppress("UNCHECKED_CAST")
                        val faces = results[0] as List<com.google.mlkit.vision.face.Face>
                        @Suppress("UNCHECKED_CAST")
                        val objects = results[1] as List<com.google.mlkit.vision.objects.DetectedObject>
                        detectedFaceCount = faces.size
                        val items = faces.map { f ->
                            val b = f.boundingBox
                            DetectedItem(
                                id = f.trackingId,
                                box = normalizeBox(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat())
                            )
                        }
                        val boxes = items.map { it.box }
                        val primaryFace = boxes.maxByOrNull { it.width() * it.height() }
                        val eyesOk = faces.all { f ->
                            (f.leftEyeOpenProbability ?: 1f) > 0.35f && (f.rightEyeOpenProbability ?: 1f) > 0.35f
                        }
                        val objectBoxes = objects.map { o ->
                            val b = o.boundingBox
                            normalizeBox(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat())
                        }
                        val (distType, distSide, distBox) = detectPortraitDistraction(primaryFace, objectBoxes, quality)
                        onResult(
                            SubjectDetection(
                                items = items,
                                boxes = boxes,
                                primaryBox = primaryFace,
                                eyesOpenOk = eyesOk,
                                faceCount = faces.size,
                                distractionType = distType,
                                distractionSide = distSide,
                                distractionBox = distBox
                            ),
                            quality
                        )
                    }
                    faceTask
                }
            }

            PhotoMode.FULL_BODY -> {
                poseDetector.process(inputImage)
                    .addOnSuccessListener { pose ->
                        val visible = pose.allPoseLandmarks.filter { it.inFrameLikelihood > 0.55f }
                        if (visible.size < 6) {
                            onResult(SubjectDetection(), quality)
                            return@addOnSuccessListener
                        }
                        val box = normalizeBox(
                            visible.minOf { it.position.x },
                            visible.minOf { it.position.y },
                            visible.maxOf { it.position.x },
                            visible.maxOf { it.position.y }
                        )
                        val nose = pose.getPoseLandmark(PoseLandmark.NOSE)
                        val hasAnkles = (pose.getPoseLandmark(PoseLandmark.LEFT_ANKLE)?.inFrameLikelihood ?: 0f) > 0.5f ||
                            (pose.getPoseLandmark(PoseLandmark.RIGHT_ANKLE)?.inFrameLikelihood ?: 0f) > 0.5f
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
            }

            PhotoMode.OBJECT, PhotoMode.PRODUCT, PhotoMode.FOOD, PhotoMode.PET, PhotoMode.MACRO -> {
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
                        onResult(
                            SubjectDetection(
                                items = items,
                                boxes = boxes,
                                primaryBox = boxes.maxByOrNull { it.width() * it.height() }
                            ),
                            quality
                        )
                    }
            }

            PhotoMode.NATURE, PhotoMode.LANDSCAPE, PhotoMode.ARCHITECTURE, PhotoMode.NIGHT, PhotoMode.DOCUMENT -> {
                onResult(SubjectDetection(), quality)
                null
            }
        }

        primaryTask?.let { pendingTasks.add(it) }

        if (shouldRunSceneLabeling) {
            val labelTask = imageLabeler.process(inputImage)
                .addOnSuccessListener { labels ->
                    val suggestion = SceneClassifier.classify(
                        labels = labels,
                        quality = quality,
                        isFrontCamera = isFront,
                        faceCount = detectedFaceCount
                    )
                    onSceneSuggestion(suggestion)
                }
            pendingTasks.add(labelTask)
        }

        if (pendingTasks.isEmpty()) {
            imageProxy.close()
        } else {
            Tasks.whenAllComplete(pendingTasks).addOnCompleteListener {
                imageProxy.close()
            }
        }
    }


    /**
     * Spots genuinely distracting objects in a portrait/selfie WITHOUT flagging
     * props the person is likely holding or intentionally posing with.
     */
    private fun detectPortraitDistraction(
        face: RectF?,
        objectBoxes: List<RectF>,
        quality: QualityMetrics
    ): Triple<DistractionType, String, RectF?> {
        if (face == null) return Triple(DistractionType.NONE, "", null)

        // Estimated chest/hands zone: objects overlapping here are likely intentional props
        // (flowers, cup, trophy, phone, book, bag, pet held in arms).
        val propZone = RectF(
            (face.centerX() - face.width() * 1.15f).coerceIn(0f, 1f),
            face.bottom,
            (face.centerX() + face.width() * 1.15f).coerceIn(0f, 1f),
            (face.bottom + face.height() * 2.2f).coerceIn(0f, 1f)
        )

        // Band directly above/behind the person's head (classic pole/wire/clutter mistake)
        val headBackZone = RectF(
            (face.left - face.width() * 0.25f).coerceIn(0f, 1f),
            (face.top - face.height() * 0.9f).coerceIn(0f, 1f),
            (face.right + face.width() * 0.25f).coerceIn(0f, 1f),
            (face.top + face.height() * 0.25f).coerceIn(0f, 1f)
        )

        for (obj in objectBoxes) {
            val area = obj.width() * obj.height()
            // Ignore tiny noise or huge box that just wraps the person themself
            if (area < 0.015f || area > 0.62f) continue
            if (RectF.intersects(obj, face) && obj.contains(face.centerX(), face.centerY())) continue

            val likelyIntentionalProp = RectF.intersects(obj, propZone) &&
                obj.centerX() in (face.centerX() - face.width() * 0.9f)..(face.centerX() + face.width() * 0.9f)

            if (likelyIntentionalProp) {
                // Person appears to be holding or posing intentionally with this object — do NOT warn!
                continue
            }

            // 1. Object poking directly behind/above head
            if (RectF.intersects(obj, headBackZone)) {
                return Triple(DistractionType.BEHIND_HEAD, "top", obj)
            }

            // 2. Partial/awkward object intruding from left or right edge
            if (obj.left <= 0.03f && obj.right < 0.30f) {
                return Triple(DistractionType.EDGE_INTRUSION, "left", obj)
            }
            if (obj.right >= 0.97f && obj.left > 0.70f) {
                return Triple(DistractionType.EDGE_INTRUSION, "right", obj)
            }

            // 3. Low/foreground stray object away from hands blocking the frame bottom
            if (obj.bottom >= 0.90f && area in 0.03f..0.28f && !RectF.intersects(obj, propZone)) {
                return Triple(DistractionType.FOREGROUND_BLOCK, "front", obj)
            }
        }

        // Fallback: catch thin poles, wires, or busy shelves above head via edge density
        if (quality.headBackgroundClutter > 0.48f) {
            return Triple(DistractionType.BEHIND_HEAD, "top", null)
        }
        return Triple(DistractionType.NONE, "", null)
    }

    fun close() {
        faceDetector.close()
        poseDetector.close()
        objectDetector.close()
        imageLabeler.close()
    }
}
