package com.aismartcamera.coach.data

import android.graphics.RectF
import android.net.Uri

enum class PhotoMode(val labelHi: String, val labelEn: String) {
    SINGLE_PERSON("सिंगल व्यक्ति", "Person"),
    FULL_BODY("फुल बॉडी", "Full Body"),
    GROUP("ग्रुप", "Group"),
    OBJECT("वस्तु", "Object"),
    LANDSCAPE("प्रकृति", "Landscape"),
    DOCUMENT("डॉक्यूमेंट", "Document")
}

enum class VoiceLanguage(val label: String) {
    HINDI("हिंदी"),
    ENGLISH("English")
}

enum class GuidanceLevel {
    BAD,      // Red
    ADJUST,   // Yellow
    PERFECT   // Green
}

enum class DirectionHint {
    NONE,
    LEFT,
    RIGHT,
    UP,
    DOWN,
    MOVE_CLOSER,
    MOVE_BACK,
    TILT_LEVEL,
    HOLD_STEADY
}

data class DetectedItem(
    val id: Int? = null,
    val box: RectF
)

data class QualityMetrics(
    val meanLuminance: Float = 128f,
    val borderLuminance: Float = 128f,
    val centerLuminance: Float = 128f,
    val sharpnessVariance: Float = 100f,
    val documentEdgeScore: Float = 0f,
    val isLowLight: Boolean = false,
    val isOverExposed: Boolean = false,
    val isBacklit: Boolean = false,
    val isSharp: Boolean = true
)

data class SubjectDetection(
    val items: List<DetectedItem> = emptyList(),
    val boxes: List<RectF> = emptyList(),
    val primaryBox: RectF? = null,
    val eyesOpenOk: Boolean = true,
    val headClippedTop: Boolean = false,
    val bodyClippedBottom: Boolean = false,
    val fullBodyVisible: Boolean = false,
    val faceCount: Int = 0,
    val poseConfidenceOk: Boolean = false
)

data class SensorState(
    val rollDegrees: Float = 0f,
    val pitchDegrees: Float = 0f,
    val stabilityVariance: Float = 0f,
    val isStable: Boolean = true,
    val isLevel: Boolean = true,
    val isFlatForDocument: Boolean = false
)

data class GuidanceState(
    val level: GuidanceLevel = GuidanceLevel.ADJUST,
    val direction: DirectionHint = DirectionHint.NONE,
    val messageHi: String = "कैमरा विषय की ओर कीजिए",
    val messageEn: String = "Point camera at subject",
    val angleTipHi: String? = null,
    val angleTipEn: String? = null,
    val speechKey: String = "idle",
    val readyForCapture: Boolean = false,
    val checksPassed: Int = 0,
    val totalChecks: Int = 6,
    val detectedItems: List<DetectedItem> = emptyList(),
    val subjectBoxes: List<RectF> = emptyList(),
    val primaryBox: RectF? = null,
    val rollDegrees: Float = 0f,
    val pitchDegrees: Float = 0f,
    val isStable: Boolean = true,
    val isLowLight: Boolean = false,
    val isSharp: Boolean = true
) {
    fun messageFor(lang: VoiceLanguage): String =
        if (lang == VoiceLanguage.HINDI) messageHi else messageEn

    fun angleTipFor(lang: VoiceLanguage): String? =
        if (lang == VoiceLanguage.HINDI) angleTipHi else angleTipEn
}

data class CameraUiState(
    val mode: PhotoMode = PhotoMode.SINGLE_PERSON,
    val language: VoiceLanguage = VoiceLanguage.HINDI,
    val autoCaptureEnabled: Boolean = true,
    val voiceEnabled: Boolean = true,
    val isFrontCamera: Boolean = false,
    val mirrorFrontCamera: Boolean = false,
    val mirrorBackCamera: Boolean = false,
    val showGrid: Boolean = true,
    val isFocused: Boolean = true,
    val selectedObjectIds: Set<Int> = emptySet(),
    val countdownSeconds: Int? = null,
    val guidance: GuidanceState = GuidanceState(),
    val capturedPhotoUri: Uri? = null,
    val savedToGallery: Boolean = false,
    val statusToast: String? = null,
    val isCapturing: Boolean = false,
    val isProcessingPhoto: Boolean = false
)
