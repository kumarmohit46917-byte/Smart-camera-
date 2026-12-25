package com.aismartcamera.coach.data

import android.graphics.RectF
import android.net.Uri

enum class PhotoMode(val labelHi: String, val labelEn: String) {
    SINGLE_PERSON("पोर्ट्रेट", "Portrait"),
    SELFIE("सेल्फी", "Selfie"),
    FULL_BODY("फुल बॉडी", "Full Body"),
    GROUP("ग्रुप", "Group"),
    FOOD("फ़ूड", "Food"),
    PRODUCT("प्रोडक्ट", "Product"),
    OBJECT("वस्तु", "Object"),
    NATURE("नेचर", "Nature"),
    LANDSCAPE("लैंडस्केप", "Landscape"),
    ARCHITECTURE("इमारत", "Architecture"),
    PET("पेट/जानवर", "Pet"),
    MACRO("क्लोज़-अप", "Macro"),
    NIGHT("नाइट", "Night"),
    DOCUMENT("डॉक्यूमेंट", "Document")
}

data class SceneSuggestion(
    val mode: PhotoMode,
    val label: String,
    val confidence: Float
)

enum class VoiceLanguage(val label: String) {
    HINDI("हिंदी"),
    ENGLISH("English")
}

enum class GuidanceLevel { BAD, ADJUST, PERFECT }

enum class DirectionHint {
    NONE, LEFT, RIGHT, UP, DOWN,
    MOVE_CLOSER, MOVE_BACK, TILT_LEVEL, HOLD_STEADY
}

enum class LightingType(val labelHi: String, val labelEn: String) {
    SOFT_EVEN("संतुलित", "Balanced"),
    LOW_LIGHT("कम रोशनी", "Low Light"),
    BACKLIT("बैकलाइट", "Backlit"),
    HARSH_OVEREXPOSED("तेज धूप/ओवरएक्सपोज़्ड", "Harsh/Bright"),
    UNEVEN_SIDE_LEFT("बाईं ओर तेज रोशनी", "Strong Left Light"),
    UNEVEN_SIDE_RIGHT("दाईं ओर तेज रोशनी", "Strong Right Light")
}

enum class FlashSetting { OFF, AUTO, ON }

enum class DistractionType {
    NONE,
    BEHIND_HEAD,      // clutter/pole/object right behind or above head
    EDGE_INTRUSION,   // half-cut distracting object poking in from side edge
    FOREGROUND_BLOCK, // messy object sitting low in front of person
    BUSY_BACKGROUND   // heavily cluttered outer background
}

data class DetectedItem(
    val id: Int? = null,
    val box: RectF
)

data class QualityMetrics(
    val meanLuminance: Float = 128f,
    val borderLuminance: Float = 128f,
    val centerLuminance: Float = 128f,
    val leftLuminance: Float = 128f,
    val rightLuminance: Float = 128f,
    val clippedHighlightFraction: Float = 0f,
    val sharpnessVariance: Float = 100f,
    val backgroundClutterScore: Float = 0f,    // 0..1 edge-density estimate
    val headBackgroundClutter: Float = 0f,     // 0..1 upper-center band behind/above head
    val sideEdgeIntrusion: Boolean = false,    // strong edge cluster on extreme left/right border
    val documentEdgeScore: Float = 0f,         // 0..1 inner-margin gradient score
    val documentSkewDegrees: Float = 0f,       // estimated rotation of dominant lines (-45..45°)
    val documentEdgesClipped: Boolean = false, // bright/busy page runs off extreme border
    val documentShadowScore: Float = 0f,       // 0..1 quadrant shadow/glare imbalance
    val lightingType: LightingType = LightingType.SOFT_EVEN,
    val isLowLight: Boolean = false,
    val isOverExposed: Boolean = false,
    val isBacklit: Boolean = false,
    val isSharp: Boolean = true,
    val isBackgroundBusy: Boolean = false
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
    val poseConfidenceOk: Boolean = false,
    val distractionType: DistractionType = DistractionType.NONE,
    val distractionSide: String = "",
    val distractionBox: RectF? = null
)

data class SensorState(
    val rollDegrees: Float = 0f,
    val pitchDegrees: Float = 0f,
    val flatTiltDegrees: Float = 0f,      // total degrees away from strict 90° flat overhead
    val flatRollDegrees: Float = 0f,      // left/right tilt when phone faces down at page
    val flatPitchDegrees: Float = 0f,     // forward/back tilt when phone faces down at page
    val stabilityVariance: Float = 0f,
    val isStable: Boolean = true,
    val isLevel: Boolean = true,          // strict <= 4.0° upright
    val isHorizonLevel: Boolean = true,   // pro <= 2.5° for landscape/architecture
    val isFlatForDocument: Boolean = false // strict <= 5.0° total tilt overhead
)

data class ReadinessBreakdown(
    val framingOk: Boolean = false,
    val lightingOk: Boolean = true,
    val focusOk: Boolean = true,
    val sharpnessOk: Boolean = true,
    val stabilityOk: Boolean = true,
    val levelOk: Boolean = true,
    val backgroundOk: Boolean = true
) {
    val passedCount: Int
        get() = listOf(framingOk, lightingOk, focusOk, sharpnessOk, stabilityOk, levelOk, backgroundOk).count { it }
    val totalCount: Int get() = 7
}

data class PostCaptureReport(
    val looksGood: Boolean,
    val summaryHi: String,
    val summaryEn: String,
    val sharpnessScore: Float,
    val meanLuminance: Float
) {
    fun summaryFor(lang: VoiceLanguage): String =
        if (lang == VoiceLanguage.HINDI) summaryHi else summaryEn
}

data class GuidanceState(
    val level: GuidanceLevel = GuidanceLevel.ADJUST,
    val direction: DirectionHint = DirectionHint.NONE,
    val messageHi: String = "कैमरा विषय की ओर कीजिए",
    val messageEn: String = "Point camera at subject",
    val angleTipHi: String? = null,
    val angleTipEn: String? = null,
    val compositionRuleHi: String = "Rule of Thirds",
    val compositionRuleEn: String = "Rule of Thirds",
    val speechKey: String = "idle",
    val improvementNoteHi: String? = null,
    val improvementNoteEn: String? = null,
    val readyForCapture: Boolean = false,
    val readiness: ReadinessBreakdown = ReadinessBreakdown(),
    val lightingType: LightingType = LightingType.SOFT_EVEN,
    val detectedItems: List<DetectedItem> = emptyList(),
    val subjectBoxes: List<RectF> = emptyList(),
    val primaryBox: RectF? = null,
    val rollDegrees: Float = 0f,
    val pitchDegrees: Float = 0f,
    val isStable: Boolean = true,
    val isLowLight: Boolean = false,
    val isSharp: Boolean = true,
    val distractionType: DistractionType = DistractionType.NONE,
    val distractionBox: RectF? = null,
    val errorScore: Float = 1f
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
    val autoSceneEnabled: Boolean = true,
    val autoSwitchMode: Boolean = false,
    val suggestedScene: SceneSuggestion? = null,
    val voiceEnabled: Boolean = true,
    val voiceSpeed: Float = 1.0f,
    val flashSetting: FlashSetting = FlashSetting.OFF,
    val hasFlashUnit: Boolean = false,
    val isFrontCamera: Boolean = false,
    val mirrorFrontCamera: Boolean = false,
    val mirrorBackCamera: Boolean = false,
    val showGrid: Boolean = true,
    val showReadinessSheet: Boolean = false,
    val isFocused: Boolean = true,
    val selectedObjectIds: Set<Int> = emptySet(),
    val ignoreDistraction: Boolean = false,
    val countdownSeconds: Int? = null,
    val guidance: GuidanceState = GuidanceState(),
    val capturedPhotoUri: Uri? = null,
    val postCaptureReport: PostCaptureReport? = null,
    val savedToGallery: Boolean = false,
    val statusToast: String? = null,
    val isCapturing: Boolean = false,
    val isProcessingPhoto: Boolean = false
)
