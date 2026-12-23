package com.aismartcamera.coach.ai

import com.aismartcamera.coach.data.DirectionHint
import com.aismartcamera.coach.data.GuidanceLevel
import com.aismartcamera.coach.data.GuidanceState
import com.aismartcamera.coach.data.PhotoMode
import com.aismartcamera.coach.data.QualityMetrics
import com.aismartcamera.coach.data.SensorState
import com.aismartcamera.coach.data.SubjectDetection
import kotlin.math.abs

/**
 * Combines ML Kit detections, ImageQualityMetrics, and hardware SensorState
 * into a single prioritized, non-noisy guidance instruction and capture-readiness decision.
 */
object GuidanceEngine {

    fun evaluate(
        mode: PhotoMode,
        subject: SubjectDetection,
        quality: QualityMetrics,
        sensor: SensorState,
        isFocused: Boolean
    ): GuidanceState {

        val baseBoxes = subject.boxes
        val primary = subject.primaryBox

        // Track 6 core checks for transparent quality scoring
        val checkLight = !quality.isLowLight && !quality.isOverExposed && !quality.isBacklit
        val checkStable = sensor.isStable
        val checkSharp = quality.isSharp
        val checkFocus = isFocused
        var checkTilt = sensor.isLevel
        var checkFraming = false

        var level = GuidanceLevel.BAD
        var direction = DirectionHint.NONE
        var msgHi = ""
        var msgEn = ""
        var key = ""

        // Priority 1: Lighting issues
        if (quality.isLowLight) {
            return makeState(
                GuidanceLevel.BAD, DirectionHint.NONE,
                "रोशनी कम है, थोड़ी अच्छी रोशनी वाली जगह पर आइए",
                "Low light — move to a brighter spot",
                "low_light", false,
                countChecks(false, checkStable, checkSharp, checkFocus, checkTilt, false),
                subject, quality, sensor
            )
        }
        if (quality.isBacklit) {
            return makeState(
                GuidanceLevel.ADJUST, DirectionHint.NONE,
                "पीछे से तेज रोशनी है, थोड़ा कोण बदलिए",
                "Backlight detected — change angle slightly",
                "backlight", false,
                countChecks(false, checkStable, checkSharp, checkFocus, checkTilt, false),
                subject, quality, sensor
            )
        }
        if (quality.isOverExposed) {
            return makeState(
                GuidanceLevel.ADJUST, DirectionHint.NONE,
                "रोशनी बहुत तेज है, थोड़ा छाया या कोण बदलिए",
                "Too bright — adjust angle away from glare",
                "overexposed", false,
                countChecks(false, checkStable, checkSharp, checkFocus, checkTilt, false),
                subject, quality, sensor
            )
        }

        // Mode-specific framing logic
        when (mode) {
            PhotoMode.SINGLE_PERSON -> {
                if (primary == null) {
                    return makeState(
                        GuidanceLevel.BAD, DirectionHint.NONE,
                        "चेहरा कैमरे के सामने लाइए",
                        "Bring the face into the frame",
                        "no_face", false,
                        countChecks(checkLight, checkStable, checkSharp, checkFocus, checkTilt, false),
                        subject, quality, sensor
                    )
                }
                val cx = primary.centerX()
                val cy = primary.centerY()
                val h = primary.height()

                when {
                    primary.top < 0.06f -> {
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.UP
                        msgHi = "कैमरा थोड़ा ऊपर कीजिए"; msgEn = "Tilt camera slightly up"; key = "up"
                    }
                    h < 0.16f -> {
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.MOVE_CLOSER
                        msgHi = "थोड़ा पास जाइए"; msgEn = "Move a bit closer"; key = "closer"
                    }
                    h > 0.62f -> {
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.MOVE_BACK
                        msgHi = "कैमरे को थोड़ा दूर कीजिए"; msgEn = "Move camera slightly back"; key = "back"
                    }
                    cx > 0.60f -> {
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.RIGHT
                        msgHi = "कैमरा थोड़ा दाईं तरफ घुमाइए"; msgEn = "Move camera slightly right"; key = "right"
                    }
                    cx < 0.40f -> {
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.LEFT
                        msgHi = "कैमरा थोड़ा बाईं तरफ कीजिए"; msgEn = "Move camera slightly left"; key = "left"
                    }
                    cy > 0.56f -> {
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.DOWN
                        msgHi = "कैमरा थोड़ा नीचे कीजिए"; msgEn = "Move camera slightly down"; key = "down"
                    }
                    cy < 0.24f -> {
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.UP
                        msgHi = "कैमरा थोड़ा ऊपर कीजिए"; msgEn = "Move camera slightly up"; key = "up"
                    }
                    !subject.eyesOpenOk -> {
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.NONE
                        msgHi = "आंखें खुली रखिए और कैमरे में देखिए"; msgEn = "Keep eyes open and look ahead"; key = "eyes"
                    }
                    else -> checkFraming = true
                }
            }

            PhotoMode.FULL_BODY -> {
                if (primary == null) {
                    return makeState(
                        GuidanceLevel.BAD, DirectionHint.NONE,
                        "पूरा शरीर फ्रेम में लाइए",
                        "Bring the full body into the frame",
                        "no_body", false,
                        countChecks(checkLight, checkStable, checkSharp, checkFocus, checkTilt, false),
                        subject, quality, sensor
                    )
                }
                when {
                    subject.headClippedTop && subject.bodyClippedBottom -> {
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.MOVE_BACK
                        msgHi = "थोड़ा पीछे जाइए ताकि पूरा शरीर दिखे"; msgEn = "Step back to fit full body"; key = "body_back"
                    }
                    subject.headClippedTop -> {
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.UP
                        msgHi = "सिर कट रहा है, कैमरा थोड़ा ऊपर कीजिए"; msgEn = "Head clipped — tilt camera up"; key = "head_up"
                    }
                    subject.bodyClippedBottom -> {
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.DOWN
                        msgHi = "पैर दिखाई नहीं दे रहे, थोड़ा नीचे और पीछे कीजिए"; msgEn = "Feet cut off — move down & back"; key = "feet_down"
                    }
                    primary.centerX() > 0.60f -> {
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.RIGHT
                        msgHi = "कैमरा थोड़ा दाईं तरफ घुमाइए"; msgEn = "Move camera slightly right"; key = "right"
                    }
                    primary.centerX() < 0.40f -> {
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.LEFT
                        msgHi = "कैमरा थोड़ा बाईं तरफ कीजिए"; msgEn = "Move camera slightly left"; key = "left"
                    }
                    primary.height() < 0.45f -> {
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.MOVE_CLOSER
                        msgHi = "व्यक्ति दूर है, थोड़ा पास जाइए"; msgEn = "Subject is far — move closer"; key = "closer"
                    }
                    !subject.fullBodyVisible -> {
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.MOVE_BACK
                        msgHi = "थोड़ा पीछे हटकर पूरा शरीर दिखाइए"; msgEn = "Step back slightly for full body"; key = "body_fit"
                    }
                    else -> checkFraming = true
                }
            }

            PhotoMode.GROUP -> {
                if (subject.faceCount == 0 || primary == null) {
                    return makeState(
                        GuidanceLevel.BAD, DirectionHint.NONE,
                        "सभी लोगों को फ्रेम में लाइए",
                        "Bring everyone into the frame",
                        "no_group", false,
                        countChecks(checkLight, checkStable, checkSharp, checkFocus, checkTilt, false),
                        subject, quality, sensor
                    )
                }
                val edgeClipped = primary.left < 0.04f || primary.right > 0.96f ||
                    primary.top < 0.05f || primary.bottom > 0.95f
                when {
                    edgeClipped -> {
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.MOVE_BACK
                        msgHi = "सब लोग कट रहे हैं, थोड़ा पीछे जाइए"; msgEn = "Step back to fit everyone"; key = "group_back"
                    }
                    primary.centerX() > 0.59f -> {
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.RIGHT
                        msgHi = "कैमरा थोड़ा दाईं तरफ घुमाइए"; msgEn = "Move camera slightly right"; key = "right"
                    }
                    primary.centerX() < 0.41f -> {
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.LEFT
                        msgHi = "कैमरा थोड़ा बाईं तरफ कीजिए"; msgEn = "Move camera slightly left"; key = "left"
                    }
                    !subject.eyesOpenOk -> {
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.NONE
                        msgHi = "सब लोग कैमरे की ओर देखिए"; msgEn = "Everyone look at the camera"; key = "group_eyes"
                    }
                    else -> checkFraming = true
                }
            }

            PhotoMode.OBJECT -> {
                if (primary == null) {
                    return makeState(
                        GuidanceLevel.BAD, DirectionHint.NONE,
                        "वस्तु को फ्रेम के बीच में लाइए",
                        "Place the object in the center",
                        "no_object", false,
                        countChecks(checkLight, checkStable, checkSharp, checkFocus, checkTilt, false),
                        subject, quality, sensor
                    )
                }
                when {
                    primary.width() < 0.18f && primary.height() < 0.18f -> {
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.MOVE_CLOSER
                        msgHi = "वस्तु छोटी दिख रही है, थोड़ा पास जाइए"; msgEn = "Move closer to the object"; key = "obj_closer"
                    }
                    primary.width() > 0.88f || primary.height() > 0.88f -> {
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.MOVE_BACK
                        msgHi = "थोड़ा दूर कीजिए ताकि पूरी वस्तु दिखे"; msgEn = "Move back slightly"; key = "obj_back"
                    }
                    primary.centerX() > 0.62f -> {
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.RIGHT
                        msgHi = "कैमरा थोड़ा दाईं तरफ घुमाइए"; msgEn = "Pan camera slightly right"; key = "right"
                    }
                    primary.centerX() < 0.38f -> {
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.LEFT
                        msgHi = "कैमरा थोड़ा बाईं तरफ कीजिए"; msgEn = "Pan camera slightly left"; key = "left"
                    }
                    primary.centerY() > 0.64f -> {
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.DOWN
                        msgHi = "कैमरा थोड़ा नीचे कीजिए"; msgEn = "Tilt camera slightly down"; key = "down"
                    }
                    primary.centerY() < 0.36f -> {
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.UP
                        msgHi = "कैमरा थोड़ा ऊपर कीजिए"; msgEn = "Tilt camera slightly up"; key = "up"
                    }
                    else -> checkFraming = true
                }
            }

            PhotoMode.LANDSCAPE -> {
                if (!sensor.isLevel) {
                    level = GuidanceLevel.ADJUST; direction = DirectionHint.TILT_LEVEL
                    msgHi = "मोबाइल को सीधा रखिए (Horizon टेढ़ा है)"; msgEn = "Level the phone with the horizon"; key = "tilt"
                } else {
                    checkFraming = true
                }
            }

            PhotoMode.DOCUMENT -> {
                checkTilt = sensor.isFlatForDocument
                when {
                    !sensor.isFlatForDocument -> {
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.TILT_LEVEL
                        msgHi = "मोबाइल को कागज के ऊपर बिल्कुल सीधा रखिए"; msgEn = "Hold phone flat above the page"; key = "doc_flat"
                    }
                    quality.documentEdgeScore < 0.08f -> {
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.MOVE_BACK
                        msgHi = "कागज के चारों कोने फ्रेम में लाइए"; msgEn = "Fit all 4 document corners inside"; key = "doc_edges"
                    }
                    else -> checkFraming = true
                }
            }
        }

        // If framing is good, check tilt, stability, focus, sharpness
        if (checkFraming) {
            when {
                mode != PhotoMode.DOCUMENT && abs(sensor.rollDegrees) > 7.5f -> {
                    level = GuidanceLevel.ADJUST; direction = DirectionHint.TILT_LEVEL
                    msgHi = "मोबाइल को सीधा रखिए"; msgEn = "Keep the phone level"; key = "tilt_level"
                }
                !sensor.isStable -> {
                    level = GuidanceLevel.ADJUST; direction = DirectionHint.HOLD_STEADY
                    msgHi = "मोबाइल को स्थिर रखिए"; msgEn = "Hold the phone steady"; key = "steady"
                }
                !isFocused -> {
                    level = GuidanceLevel.ADJUST; direction = DirectionHint.NONE
                    msgHi = "फोकस होने दीजिए"; msgEn = "Waiting for autofocus"; key = "focus"
                }
                !quality.isSharp -> {
                    level = GuidanceLevel.ADJUST; direction = DirectionHint.HOLD_STEADY
                    msgHi = "फोटो धुंधली है, हाथ स्थिर रखिए"; msgEn = "Image looks soft — hold still"; key = "blur"
                }
                else -> {
                    level = GuidanceLevel.PERFECT; direction = DirectionHint.NONE
                    msgHi = "बहुत बढ़िया! अब फोटो बिल्कुल सही है"; msgEn = "Perfect! Ready to capture"; key = "perfect"
                }
            }
        }

        val ready = level == GuidanceLevel.PERFECT && checkLight && checkStable && checkSharp && checkFocus && checkTilt && checkFraming
        return makeState(
            level, direction, msgHi, msgEn, key, ready,
            countChecks(checkLight, checkStable, checkSharp, checkFocus, checkTilt, checkFraming),
            subject, quality, sensor
        )
    }

    private fun countChecks(vararg checks: Boolean): Int = checks.count { it }

    private fun makeState(
        level: GuidanceLevel,
        direction: DirectionHint,
        msgHi: String,
        msgEn: String,
        key: String,
        ready: Boolean,
        passed: Int,
        subject: SubjectDetection,
        quality: QualityMetrics,
        sensor: SensorState
    ): GuidanceState = GuidanceState(
        level = level,
        direction = direction,
        messageHi = msgHi,
        messageEn = msgEn,
        speechKey = key,
        readyForCapture = ready,
        checksPassed = passed,
        totalChecks = 6,
        subjectBoxes = subject.boxes,
        primaryBox = subject.primaryBox,
        rollDegrees = sensor.rollDegrees,
        isStable = sensor.isStable,
        isLowLight = quality.isLowLight,
        isSharp = quality.isSharp
    )
}
