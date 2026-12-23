package com.aismartcamera.coach.ai

import android.graphics.RectF
import com.aismartcamera.coach.data.DirectionHint
import com.aismartcamera.coach.data.GuidanceLevel
import com.aismartcamera.coach.data.GuidanceState
import com.aismartcamera.coach.data.PhotoMode
import com.aismartcamera.coach.data.QualityMetrics
import com.aismartcamera.coach.data.SensorState
import com.aismartcamera.coach.data.SubjectDetection
import kotlin.math.abs

object GuidanceEngine {

    fun evaluate(
        mode: PhotoMode,
        subject: SubjectDetection,
        quality: QualityMetrics,
        sensor: SensorState,
        isFocused: Boolean,
        selectedObjectIds: Set<Int> = emptySet()
    ): GuidanceState {

        // Determine active target box:
        // If user selected 1 or more objects/faces by tapping, frame ONLY their union!
        val selectedItems = if (selectedObjectIds.isNotEmpty()) {
            subject.items.filter { it.id != null && selectedObjectIds.contains(it.id) }
        } else {
            emptyList()
        }

        val activePrimary: RectF? = when {
            selectedItems.isNotEmpty() -> RectF(
                selectedItems.minOf { it.box.left },
                selectedItems.minOf { it.box.top },
                selectedItems.maxOf { it.box.right },
                selectedItems.maxOf { it.box.bottom }
            )
            else -> subject.primaryBox
        }

        // Compute real-world photography angle tip from phone pitch
        val angleHi: String?
        val angleEn: String?
        when (mode) {
            PhotoMode.SINGLE_PERSON -> {
                angleHi = when {
                    sensor.pitchDegrees > 22f -> "टिप: फोन आंखों के लेवल (0°) पर रखें, सिर बड़ा नहीं दिखेगा"
                    sensor.pitchDegrees < -18f -> "टिप: हल्का लो एंगल — दमदार/कॉन्फिडेंट लुक के लिए बढ़िया"
                    else -> "एंगल सही: Eye-Level (नेचुरल पोर्ट्रेट)"
                }
                angleEn = when {
                    sensor.pitchDegrees > 22f -> "Tip: Hold at eye level (0°) for natural face proportions"
                    sensor.pitchDegrees < -18f -> "Tip: Low angle — bold, confident portrait look"
                    else -> "Great angle: Eye-Level Portrait"
                }
            }
            PhotoMode.FULL_BODY -> {
                angleHi = when {
                    sensor.pitchDegrees > 18f -> "टिप: कैमरा कमर के लेवल पर सीधा रखें ताकि पैर छोटे न दिखें"
                    else -> "एंगल सही: Waist-Level (प्राकृतिक बॉडी अनुपात)"
                }
                angleEn = when {
                    sensor.pitchDegrees > 18f -> "Tip: Lower camera to waist level for balanced proportions"
                    else -> "Great angle: Waist-Level Full Body"
                }
            }
            PhotoMode.OBJECT -> {
                val p = abs(sensor.pitchDegrees)
                angleHi = when {
                    p >= 68f -> "एंगल: Flat-Lay (90° ऊपर से) — कई वस्तुओं के लिए बेस्ट"
                    p in 30f..67f -> "एंगल: 45° 3D व्यू — सामने व ऊपर दोनों दिखेंगे"
                    else -> "एंगल: Eye-Level (0° सामने से) — लेबल/प्रोडक्ट के लिए बेस्ट"
                }
                angleEn = when {
                    p >= 68f -> "Angle: Flat-Lay (90° overhead) — great for spreads"
                    p in 30f..67f -> "Angle: 45° Three-Quarter — adds natural depth"
                    else -> "Angle: Eye-Level (0° straight-on) — best for labels"
                }
            }
            PhotoMode.GROUP -> {
                angleHi = "टिप: फोन सीधा रखें, किनारे के लोगों को हल्का अंदर झुकाएं"
                angleEn = "Tip: Keep level & curve outer people slightly inward"
            }
            PhotoMode.LANDSCAPE -> {
                angleHi = "टिप: Horizon लाइन बिल्कुल सीधी रखें"
                angleEn = "Tip: Keep the horizon line level"
            }
            PhotoMode.DOCUMENT -> {
                angleHi = "टिप: कागज के ऊपर बिल्कुल 90° सीधा पकड़ें"
                angleEn = "Tip: Hold flat at 90° directly above page"
            }
        }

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

        if (quality.isLowLight) {
            return makeState(
                GuidanceLevel.BAD, DirectionHint.NONE,
                "रोशनी कम है, थोड़ी अच्छी रोशनी वाली जगह पर आइए",
                "Low light — move to a brighter spot",
                angleHi, angleEn, "low_light", false,
                countChecks(false, checkStable, checkSharp, checkFocus, checkTilt, false),
                subject, activePrimary, quality, sensor
            )
        }
        if (quality.isBacklit) {
            return makeState(
                GuidanceLevel.ADJUST, DirectionHint.NONE,
                "पीछे से तेज रोशनी है, थोड़ा कोण बदलिए",
                "Backlight detected — change angle slightly",
                angleHi, angleEn, "backlight", false,
                countChecks(false, checkStable, checkSharp, checkFocus, checkTilt, false),
                subject, activePrimary, quality, sensor
            )
        }
        if (quality.isOverExposed) {
            return makeState(
                GuidanceLevel.ADJUST, DirectionHint.NONE,
                "रोशनी बहुत तेज है, थोड़ा छाया या कोण बदलिए",
                "Too bright — adjust angle away from glare",
                angleHi, angleEn, "overexposed", false,
                countChecks(false, checkStable, checkSharp, checkFocus, checkTilt, false),
                subject, activePrimary, quality, sensor
            )
        }

        when (mode) {
            PhotoMode.SINGLE_PERSON -> {
                if (activePrimary == null) {
                    return makeState(
                        GuidanceLevel.BAD, DirectionHint.NONE,
                        "चेहरा कैमरे के सामने लाइए",
                        "Bring the face into the frame",
                        angleHi, angleEn, "no_face", false,
                        countChecks(checkLight, checkStable, checkSharp, checkFocus, checkTilt, false),
                        subject, null, quality, sensor
                    )
                }
                val cx = activePrimary.centerX()
                val cy = activePrimary.centerY()
                val h = activePrimary.height()
                when {
                    activePrimary.top < 0.06f -> {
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
                    cy > 0.50f -> {
                        // Eyes look best in upper third (Rule of Thirds!)
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.DOWN
                        msgHi = "चेहरा ऊपर-मध्य में लाने के लिए हल्का नीचे कीजिए"; msgEn = "Shift slightly down so eyes sit in upper third"; key = "down"
                    }
                    cy < 0.22f -> {
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.UP
                        msgHi = "सिर के ऊपर जगह के लिए हल्का ऊपर कीजिए"; msgEn = "Tilt slightly up for headroom"; key = "up"
                    }
                    !subject.eyesOpenOk -> {
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.NONE
                        msgHi = "आंखें खुली रखिए और कैमरे में देखिए"; msgEn = "Keep eyes open and look ahead"; key = "eyes"
                    }
                    else -> checkFraming = true
                }
            }

            PhotoMode.FULL_BODY -> {
                if (activePrimary == null) {
                    return makeState(
                        GuidanceLevel.BAD, DirectionHint.NONE,
                        "पूरा शरीर फ्रेम में लाइए",
                        "Bring the full body into the frame",
                        angleHi, angleEn, "no_body", false,
                        countChecks(checkLight, checkStable, checkSharp, checkFocus, checkTilt, false),
                        subject, null, quality, sensor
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
                    activePrimary.centerX() > 0.60f -> {
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.RIGHT
                        msgHi = "कैमरा थोड़ा दाईं तरफ घुमाइए"; msgEn = "Move camera slightly right"; key = "right"
                    }
                    activePrimary.centerX() < 0.40f -> {
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.LEFT
                        msgHi = "कैमरा थोड़ा बाईं तरफ कीजिए"; msgEn = "Move camera slightly left"; key = "left"
                    }
                    activePrimary.height() < 0.45f -> {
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
                if (subject.faceCount == 0 || activePrimary == null) {
                    return makeState(
                        GuidanceLevel.BAD, DirectionHint.NONE,
                        "सभी लोगों को फ्रेम में लाइए",
                        "Bring everyone into the frame",
                        angleHi, angleEn, "no_group", false,
                        countChecks(checkLight, checkStable, checkSharp, checkFocus, checkTilt, false),
                        subject, null, quality, sensor
                    )
                }
                val edgeClipped = activePrimary.left < 0.04f || activePrimary.right > 0.96f ||
                    activePrimary.top < 0.05f || activePrimary.bottom > 0.95f
                when {
                    edgeClipped -> {
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.MOVE_BACK
                        msgHi = "सब लोग कट रहे हैं, थोड़ा पीछे जाइए"; msgEn = "Step back to fit everyone"; key = "group_back"
                    }
                    activePrimary.centerX() > 0.59f -> {
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.RIGHT
                        msgHi = "कैमरा थोड़ा दाईं तरफ घुमाइए"; msgEn = "Move camera slightly right"; key = "right"
                    }
                    activePrimary.centerX() < 0.41f -> {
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
                if (selectedObjectIds.isNotEmpty() && selectedItems.isEmpty()) {
                    return makeState(
                        GuidanceLevel.BAD, DirectionHint.NONE,
                        "चुनी हुई वस्तु फ्रेम से बाहर है, वापस लाइए",
                        "Selected object(s) out of frame",
                        angleHi, angleEn, "selected_lost", false,
                        countChecks(checkLight, checkStable, checkSharp, checkFocus, checkTilt, false),
                        subject, null, quality, sensor
                    )
                }
                if (activePrimary == null) {
                    return makeState(
                        GuidanceLevel.BAD, DirectionHint.NONE,
                        "वस्तु को फ्रेम में लाएं (टैप करके 1 या ज़्यादा चुनें)",
                        "Bring object(s) in view — tap to select 1 or more",
                        angleHi, angleEn, "no_object", false,
                        countChecks(checkLight, checkStable, checkSharp, checkFocus, checkTilt, false),
                        subject, null, quality, sensor
                    )
                }
                val edgeClipped = activePrimary.left < 0.03f || activePrimary.right > 0.97f ||
                    activePrimary.top < 0.04f || activePrimary.bottom > 0.96f
                val countLabelHi = if (selectedItems.size > 1) "${selectedItems.size} वस्तुएं " else ""
                val countLabelEn = if (selectedItems.size > 1) "${selectedItems.size} items " else ""

                when {
                    edgeClipped || activePrimary.width() > 0.88f || activePrimary.height() > 0.88f -> {
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.MOVE_BACK
                        msgHi = "${countLabelHi}कट रही है, थोड़ा पीछे कीजिए"; msgEn = "Move back to fit selected ${countLabelEn}".trim(); key = "obj_back"
                    }
                    activePrimary.width() < 0.18f && activePrimary.height() < 0.18f -> {
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.MOVE_CLOSER
                        msgHi = "थोड़ा पास जाइए"; msgEn = "Move closer to the selected object"; key = "obj_closer"
                    }
                    activePrimary.centerX() > 0.61f -> {
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.RIGHT
                        msgHi = "कैमरा थोड़ा दाईं तरफ घुमाइए"; msgEn = "Pan camera slightly right"; key = "right"
                    }
                    activePrimary.centerX() < 0.39f -> {
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.LEFT
                        msgHi = "कैमरा थोड़ा बाईं तरफ कीजिए"; msgEn = "Pan camera slightly left"; key = "left"
                    }
                    activePrimary.centerY() > 0.63f -> {
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.DOWN
                        msgHi = "कैमरा थोड़ा नीचे कीजिए"; msgEn = "Tilt camera slightly down"; key = "down"
                    }
                    activePrimary.centerY() < 0.37f -> {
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
            level, direction, msgHi, msgEn, angleHi, angleEn, key, ready,
            countChecks(checkLight, checkStable, checkSharp, checkFocus, checkTilt, checkFraming),
            subject, activePrimary, quality, sensor
        )
    }

    private fun countChecks(vararg checks: Boolean): Int = checks.count { it }

    private fun makeState(
        level: GuidanceLevel,
        direction: DirectionHint,
        msgHi: String,
        msgEn: String,
        angleHi: String?,
        angleEn: String?,
        key: String,
        ready: Boolean,
        passed: Int,
        subject: SubjectDetection,
        primaryBox: RectF?,
        quality: QualityMetrics,
        sensor: SensorState
    ): GuidanceState = GuidanceState(
        level = level,
        direction = direction,
        messageHi = msgHi,
        messageEn = msgEn,
        angleTipHi = angleHi,
        angleTipEn = angleEn,
        speechKey = key,
        readyForCapture = ready,
        checksPassed = passed,
        totalChecks = 6,
        detectedItems = subject.items,
        subjectBoxes = subject.boxes,
        primaryBox = primaryBox,
        rollDegrees = sensor.rollDegrees,
        pitchDegrees = sensor.pitchDegrees,
        isStable = sensor.isStable,
        isLowLight = quality.isLowLight,
        isSharp = quality.isSharp
    )
}
