package com.aismartcamera.coach.ai

import android.graphics.RectF
import com.aismartcamera.coach.data.DirectionHint
import com.aismartcamera.coach.data.DistractionType
import com.aismartcamera.coach.data.GuidanceLevel
import com.aismartcamera.coach.data.GuidanceState
import com.aismartcamera.coach.data.LightingType
import com.aismartcamera.coach.data.PhotoMode
import com.aismartcamera.coach.data.QualityMetrics
import com.aismartcamera.coach.data.ReadinessBreakdown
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
        selectedObjectIds: Set<Int> = emptySet(),
        previousKey: String = "",
        previousErrorScore: Float = 1f,
        ignoreDistraction: Boolean = false
    ): GuidanceState {

        val selectedItems = if (selectedObjectIds.isNotEmpty()) {
            subject.items.filter { it.id != null && selectedObjectIds.contains(it.id) }
        } else emptyList()

        val activePrimary: RectF? = when {
            selectedItems.isNotEmpty() -> RectF(
                selectedItems.minOf { it.box.left },
                selectedItems.minOf { it.box.top },
                selectedItems.maxOf { it.box.right },
                selectedItems.maxOf { it.box.bottom }
            )
            else -> subject.primaryBox
        }

        // Composition technique per category
        val (compHi, compEn) = when (mode) {
            PhotoMode.SINGLE_PERSON, PhotoMode.SELFIE -> "Rule of Thirds (आंखें ऊपर)" to "Rule of Thirds (Eyes Upper Third)"
            PhotoMode.FULL_BODY -> "Waist-Level + Headroom" to "Waist-Level + Headroom"
            PhotoMode.GROUP -> "Balanced Group Spacing" to "Balanced Group Spacing"
            PhotoMode.FOOD -> "45° या Flat-Lay (90°)" to "45° or Flat-Lay (90°)"
            PhotoMode.PRODUCT -> "Center / 45° Depth" to "Center / 45° Depth"
            PhotoMode.OBJECT -> "Clean Center / Thirds" to "Clean Center / Thirds"
            PhotoMode.NATURE, PhotoMode.LANDSCAPE -> "Level Horizon + Thirds" to "Level Horizon + Thirds"
            PhotoMode.ARCHITECTURE -> "Symmetry & Vertical Lines" to "Symmetry & Vertical Lines"
            PhotoMode.PET -> "Eye-Level with Pet" to "Eye-Level with Pet"
            PhotoMode.MACRO -> "Close Detail + Stability" to "Close Detail + Stability"
            PhotoMode.NIGHT -> "Max Stability + Light" to "Max Stability + Light"
            PhotoMode.DOCUMENT -> "Strict 90° Overhead" to "Strict 90° Overhead"
        }

        val (angleHi, angleEn) = angleAdvice(mode, sensor.pitchDegrees)

        val checkLight = when (mode) {
            PhotoMode.NIGHT -> !quality.isOverExposed
            else -> !quality.isLowLight && !quality.isOverExposed && !quality.isBacklit
        }
        val hasObjectDistraction = !ignoreDistraction &&
            selectedObjectIds.isEmpty() &&
            mode in listOf(PhotoMode.SINGLE_PERSON, PhotoMode.SELFIE, PhotoMode.FULL_BODY) &&
            subject.distractionType != DistractionType.NONE

        val checkBg = when {
            ignoreDistraction || selectedObjectIds.isNotEmpty() -> true
            hasObjectDistraction -> false
            mode in listOf(PhotoMode.SINGLE_PERSON, PhotoMode.SELFIE) -> !quality.isBackgroundBusy
            else -> true
        }
        val checkStable = sensor.isStable
        val checkSharp = when (mode) {
            PhotoMode.NIGHT -> quality.sharpnessVariance > 90f
            PhotoMode.DOCUMENT -> quality.sharpnessVariance > 190f
            else -> quality.isSharp
        }
        val checkFocus = isFocused
        var checkTilt = when (mode) {
            PhotoMode.DOCUMENT -> sensor.isFlatForDocument
            PhotoMode.NATURE, PhotoMode.LANDSCAPE, PhotoMode.ARCHITECTURE -> sensor.isHorizonLevel
            else -> sensor.isLevel
        }
        var checkFraming = false
        var errorScore = 0.6f

        var level = GuidanceLevel.BAD
        var direction = DirectionHint.NONE
        var msgHi = ""
        var msgEn = ""
        var key = ""

        // Step 1: Lighting defects (except Night mode which expects low light)
        if (mode != PhotoMode.NIGHT && quality.isLowLight) {
            return buildState(
                GuidanceLevel.BAD, DirectionHint.NONE,
                "रोशनी कम है — किसी खिड़की या लाइट की तरफ जाएं",
                "Low light — move near a window or light source",
                angleHi, angleEn, compHi, compEn, "low_light", false,
                ReadinessBreakdown(false, false, checkFocus, checkSharp, checkStable, checkTilt, checkBg),
                subject, activePrimary, quality, sensor, 0.9f, previousKey, previousErrorScore
            )
        }
        if (quality.isBacklit) {
            return buildState(
                GuidanceLevel.ADJUST, DirectionHint.NONE,
                "पीछे से तेज रोशनी है — अपनी दिशा बदलकर लाइट सामने लाएं",
                "Backlight detected — shift angle so light hits subject's front",
                angleHi, angleEn, compHi, compEn, "backlight", false,
                ReadinessBreakdown(false, false, checkFocus, checkSharp, checkStable, checkTilt, checkBg),
                subject, activePrimary, quality, sensor, 0.8f, previousKey, previousErrorScore
            )
        }
        if (quality.isOverExposed) {
            return buildState(
                GuidanceLevel.ADJUST, DirectionHint.NONE,
                "रोशनी बहुत तेज है — थोड़ा छाया में आइए या कोण बदलिए",
                "Harsh brightness — step into shade or adjust angle",
                angleHi, angleEn, compHi, compEn, "overexposed", false,
                ReadinessBreakdown(false, false, checkFocus, checkSharp, checkStable, checkTilt, checkBg),
                subject, activePrimary, quality, sensor, 0.78f, previousKey, previousErrorScore
            )
        }

        // Step 2: Mode-specific framing & composition
        when (mode) {
            PhotoMode.SINGLE_PERSON, PhotoMode.SELFIE -> {
                if (activePrimary == null) {
                    return buildState(
                        GuidanceLevel.BAD, DirectionHint.NONE,
                        "चेहरा कैमरे के सामने लाइए", "Bring the face into the frame",
                        angleHi, angleEn, compHi, compEn, "no_face", false,
                        ReadinessBreakdown(false, checkLight, checkFocus, checkSharp, checkStable, checkTilt, checkBg),
                        subject, null, quality, sensor, 0.95f, previousKey, previousErrorScore
                    )
                }
                val cx = activePrimary.centerX(); val cy = activePrimary.centerY(); val h = activePrimary.height()
                errorScore = (abs(cx - 0.5f) + abs(cy - 0.36f) + abs(h - 0.34f) * 0.5f).coerceIn(0f, 1f)
                when {
                    activePrimary.top < 0.06f -> {
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.UP
                        msgHi = "सिर कट रहा है, फोन थोड़ा ऊपर कीजिए"; msgEn = "Head too close to top — tilt slightly up"; key = "up"
                    }
                    h < 0.16f -> {
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.MOVE_CLOSER
                        msgHi = "चेहरा छोटा है, थोड़ा पास जाइए"; msgEn = "Subject is far — move a bit closer"; key = "closer"
                    }
                    h > 0.62f -> {
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.MOVE_BACK
                        msgHi = "कैमरा बहुत पास है, थोड़ा दूर कीजिए"; msgEn = "Too close — step slightly back"; key = "back"
                    }
                    cx > 0.60f -> {
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.RIGHT
                        msgHi = "Phone थोड़ा दाईं ओर घुमाइए — चेहरा दाएं है"; msgEn = "Pan slightly right — subject is too far right"; key = "right"
                    }
                    cx < 0.40f -> {
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.LEFT
                        msgHi = "Phone थोड़ा बाईं ओर कीजिए — चेहरा बाएं है"; msgEn = "Pan slightly left — subject is too far left"; key = "left"
                    }
                    cy > 0.50f -> {
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.DOWN
                        msgHi = "ऊपर खाली जगह ज़्यादा है, हल्का नीचे कीजिए"; msgEn = "Too much headroom — tilt slightly down"; key = "down"
                    }
                    cy < 0.22f -> {
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.UP
                        msgHi = "सिर के ऊपर जगह दें, हल्का ऊपर कीजिए"; msgEn = "Add headroom — tilt slightly up"; key = "up"
                    }
                    !subject.eyesOpenOk -> {
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.NONE
                        msgHi = "आंखें खुली रखें और कैमरे में देखें"; msgEn = "Keep eyes open and look at lens"; key = "eyes"
                    }
                    else -> checkFraming = true
                }
            }

            PhotoMode.FULL_BODY -> {
                if (activePrimary == null) {
                    return buildState(
                        GuidanceLevel.BAD, DirectionHint.NONE,
                        "पूरा शरीर फ्रेम में लाइए", "Bring the full body into the frame",
                        angleHi, angleEn, compHi, compEn, "no_body", false,
                        ReadinessBreakdown(false, checkLight, checkFocus, checkSharp, checkStable, checkTilt, checkBg),
                        subject, null, quality, sensor, 0.95f, previousKey, previousErrorScore
                    )
                }
                errorScore = (abs(activePrimary.centerX() - 0.5f) + (if (subject.headClippedTop) 0.3f else 0f) + (if (subject.bodyClippedBottom) 0.3f else 0f)).coerceIn(0f, 1f)
                when {
                    subject.headClippedTop && subject.bodyClippedBottom -> {
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.MOVE_BACK
                        msgHi = "थोड़ा पीछे जाइए ताकि सिर से पैर तक दिखे"; msgEn = "Step back to fit head to toe"; key = "body_back"
                    }
                    subject.headClippedTop -> {
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.UP
                        msgHi = "सिर कट रहा है, फोन थोड़ा ऊपर कीजिए"; msgEn = "Head clipped — tilt camera up"; key = "head_up"
                    }
                    subject.bodyClippedBottom -> {
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.DOWN
                        msgHi = "पैर कट रहे हैं, थोड़ा नीचे व पीछे कीजिए"; msgEn = "Feet cut off — move down & back"; key = "feet_down"
                    }
                    activePrimary.centerX() > 0.60f -> {
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.RIGHT
                        msgHi = "Phone थोड़ा दाईं ओर घुमाइए"; msgEn = "Pan slightly right"; key = "right"
                    }
                    activePrimary.centerX() < 0.40f -> {
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.LEFT
                        msgHi = "Phone थोड़ा बाईं ओर कीजिए"; msgEn = "Pan slightly left"; key = "left"
                    }
                    activePrimary.height() < 0.45f -> {
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.MOVE_CLOSER
                        msgHi = "व्यक्ति दूर है, थोड़ा पास जाइए"; msgEn = "Move slightly closer"; key = "closer"
                    }
                    !subject.fullBodyVisible -> {
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.MOVE_BACK
                        msgHi = "पूरा शरीर फिट करने के लिए थोड़ा पीछे हटें"; msgEn = "Step back slightly for full body"; key = "body_fit"
                    }
                    else -> checkFraming = true
                }
            }

            PhotoMode.GROUP -> {
                if (subject.faceCount == 0 || activePrimary == null) {
                    return buildState(
                        GuidanceLevel.BAD, DirectionHint.NONE,
                        "सभी लोगों को फ्रेम में लाइए", "Bring everyone into the frame",
                        angleHi, angleEn, compHi, compEn, "no_group", false,
                        ReadinessBreakdown(false, checkLight, checkFocus, checkSharp, checkStable, checkTilt, checkBg),
                        subject, null, quality, sensor, 0.95f, previousKey, previousErrorScore
                    )
                }
                val clipped = activePrimary.left < 0.04f || activePrimary.right > 0.96f ||
                    activePrimary.top < 0.05f || activePrimary.bottom > 0.95f
                errorScore = (abs(activePrimary.centerX() - 0.5f) + if (clipped) 0.4f else 0f).coerceIn(0f, 1f)
                when {
                    clipped -> {
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.MOVE_BACK
                        msgHi = "किनारे के लोग कट रहे हैं, थोड़ा पीछे जाइए"; msgEn = "Step back to fit everyone cleanly"; key = "group_back"
                    }
                    activePrimary.centerX() > 0.59f -> {
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.RIGHT
                        msgHi = "Phone थोड़ा दाईं ओर घुमाइए"; msgEn = "Pan slightly right"; key = "right"
                    }
                    activePrimary.centerX() < 0.41f -> {
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.LEFT
                        msgHi = "Phone थोड़ा बाईं ओर कीजिए"; msgEn = "Pan slightly left"; key = "left"
                    }
                    !subject.eyesOpenOk -> {
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.NONE
                        msgHi = "सभी लोग कैमरे की ओर देखें"; msgEn = "Everyone look at the camera"; key = "group_eyes"
                    }
                    else -> checkFraming = true
                }
            }

            PhotoMode.OBJECT, PhotoMode.PRODUCT, PhotoMode.FOOD, PhotoMode.PET, PhotoMode.MACRO -> {
                if (selectedObjectIds.isNotEmpty() && selectedItems.isEmpty()) {
                    return buildState(
                        GuidanceLevel.BAD, DirectionHint.NONE,
                        "चुनी हुई वस्तु फ्रेम से बाहर है", "Selected object(s) out of frame",
                        angleHi, angleEn, compHi, compEn, "selected_lost", false,
                        ReadinessBreakdown(false, checkLight, checkFocus, checkSharp, checkStable, checkTilt, checkBg),
                        subject, null, quality, sensor, 0.9f, previousKey, previousErrorScore
                    )
                }
                if (activePrimary == null) {
                    return buildState(
                        GuidanceLevel.BAD, DirectionHint.NONE,
                        "वस्तु को फ्रेम में लाएं (टैप से 1 या ज़्यादा चुनें)",
                        "Bring subject in view — tap to select 1 or more",
                        angleHi, angleEn, compHi, compEn, "no_object", false,
                        ReadinessBreakdown(false, checkLight, checkFocus, checkSharp, checkStable, checkTilt, checkBg),
                        subject, null, quality, sensor, 0.9f, previousKey, previousErrorScore
                    )
                }
                val clipped = activePrimary.left < 0.03f || activePrimary.right > 0.97f ||
                    activePrimary.top < 0.04f || activePrimary.bottom > 0.96f
                errorScore = (abs(activePrimary.centerX() - 0.5f) + abs(activePrimary.centerY() - 0.5f) + if (clipped) 0.35f else 0f).coerceIn(0f, 1f)
                val minTargetSize = if (mode == PhotoMode.MACRO) 0.34f else 0.18f
                when {
                    clipped || activePrimary.width() > 0.88f || activePrimary.height() > 0.88f -> {
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.MOVE_BACK
                        msgHi = "थोड़ा पीछे करें ताकि पूरा फ्रेम दिखे"; msgEn = "Step back to fit full selection"; key = "obj_back"
                    }
                    activePrimary.width() < minTargetSize && activePrimary.height() < minTargetSize -> {
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.MOVE_CLOSER
                        msgHi = "थोड़ा पास जाइए (फोकस दूरी ध्यान रखें)"; msgEn = "Move slightly closer (check focus)"; key = "obj_closer"
                    }
                    activePrimary.centerX() > 0.61f -> {
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.RIGHT
                        msgHi = "Phone थोड़ा दाईं ओर घुमाइए"; msgEn = "Pan slightly right"; key = "right"
                    }
                    activePrimary.centerX() < 0.39f -> {
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.LEFT
                        msgHi = "Phone थोड़ा बाईं ओर कीजिए"; msgEn = "Pan slightly left"; key = "left"
                    }
                    activePrimary.centerY() > 0.63f -> {
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.DOWN
                        msgHi = "Phone थोड़ा नीचे कीजिए"; msgEn = "Tilt slightly down"; key = "down"
                    }
                    activePrimary.centerY() < 0.37f -> {
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.UP
                        msgHi = "Phone थोड़ा ऊपर कीजिए"; msgEn = "Tilt slightly up"; key = "up"
                    }
                    else -> checkFraming = true
                }
            }

            PhotoMode.NATURE, PhotoMode.LANDSCAPE, PhotoMode.ARCHITECTURE -> {
                val rollAbs = abs(sensor.rollDegrees)
                errorScore = (rollAbs / 12f).coerceIn(0f, 1f)
                if (!sensor.isHorizonLevel) {
                    level = GuidanceLevel.ADJUST; direction = DirectionHint.TILT_LEVEL
                    val deg = rollAbs.toInt().coerceAtLeast(3)
                    msgHi = "Horizon लगभग ${deg}° टेढ़ा है — फोन बिल्कुल सीधा रखिए"
                    msgEn = "Horizon tilted ~${deg}° — level your phone"
                    key = "tilt"
                } else {
                    checkFraming = true
                }
            }

            PhotoMode.NIGHT -> {
                errorScore = (sensor.stabilityVariance / 0.3f).coerceIn(0f, 1f)
                if (!sensor.isStable) {
                    level = GuidanceLevel.ADJUST; direction = DirectionHint.HOLD_STEADY
                    msgHi = "नाइट फोटो: दोनों हाथों से फोन एकदम स्थिर रखें"; msgEn = "Night shot: hold phone completely still"; key = "night_steady"
                } else {
                    checkFraming = true
                }
            }

            PhotoMode.DOCUMENT -> {
                checkTilt = sensor.isFlatForDocument
                val skewAbs = abs(quality.documentSkewDegrees)
                val flatDeg = sensor.flatTiltDegrees.toInt().coerceAtLeast(6)
                errorScore = when {
                    !sensor.isFlatForDocument -> (sensor.flatTiltDegrees / 25f).coerceIn(0.45f, 1f)
                    quality.documentEdgesClipped -> 0.65f
                    skewAbs > 4.5f -> (skewAbs / 20f).coerceIn(0.35f, 0.9f)
                    quality.documentShadowScore > 0.48f -> 0.42f
                    else -> (0.15f - quality.documentEdgeScore).coerceAtLeast(0f)
                }
                when {
                    !sensor.isFlatForDocument -> {
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.TILT_LEVEL
                        val hintPair = when {
                            abs(sensor.flatRollDegrees) >= abs(sensor.flatPitchDegrees) && sensor.flatRollDegrees > 0f ->
                                "बाईं ओर थोड़ा ऊपर उठाएं (${flatDeg}° झुका है)" to "Lift left side up (~${flatDeg}° tilted)"
                            abs(sensor.flatRollDegrees) >= abs(sensor.flatPitchDegrees) ->
                                "दाईं ओर थोड़ा ऊपर उठाएं (${flatDeg}° झुका है)" to "Lift right side up (~${flatDeg}° tilted)"
                            sensor.flatPitchDegrees > 0f ->
                                "फोन आगे से थोड़ा ऊपर उठाएं (${flatDeg}° झुका है)" to "Tilt top edge up (~${flatDeg}° tilted)"
                            else ->
                                "फोन नीचे से थोड़ा ऊपर उठाएं (${flatDeg}° झुका है)" to "Tilt bottom edge up (~${flatDeg}° tilted)"
                        }
                        msgHi = "डॉक्यूमेंट के लिए 90° सीधा रखें — ${hintPair.first}"
                        msgEn = "Hold flat at 90° — ${hintPair.second}"
                        key = "doc_flat"
                    }
                    quality.documentEdgesClipped -> {
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.MOVE_BACK
                        msgHi = "कागज किनारे से कट रहा है — फोन थोड़ा ऊपर उठाएं"
                        msgEn = "Document edge clipped — pull phone slightly higher"
                        key = "doc_clipped"
                    }
                    quality.documentEdgeScore < 0.08f -> {
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.MOVE_BACK
                        msgHi = "कागज के चारों कोने फ्रेम में लाएं (गहरे टेबल पर रखें तो बेहतर)"
                        msgEn = "Fit all 4 document corners inside (use contrasting surface)"
                        key = "doc_edges"
                    }
                    skewAbs > 4.5f -> {
                        val sDeg = skewAbs.toInt().coerceAtLeast(5)
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.TILT_LEVEL
                        msgHi = "कागज लगभग ${sDeg}° टेढ़ा है — फोन को सीधा घुमाकर मिलाएं"
                        msgEn = "Document is skewed ~${sDeg}° — rotate phone to align straight"
                        key = "doc_skew"
                    }
                    quality.clippedHighlightFraction > 0.10f -> {
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.NONE
                        msgHi = "कागज पर तेज़ चमक (glare) है — लाइट या कोण हल्का बदलें"
                        msgEn = "Glare on paper — shift angle or soften light"
                        key = "doc_glare"
                    }
                    quality.documentShadowScore > 0.48f -> {
                        level = GuidanceLevel.ADJUST; direction = DirectionHint.NONE
                        msgHi = "कागज पर परछाई पड़ रही है — लाइट की दिशा बदलकर थोड़ा साइड से पकड़ें"
                        msgEn = "Shadow falling on page — step slightly aside from light"
                        key = "doc_shadow"
                    }
                    else -> checkFraming = true
                }
            }
        }

        // Step 3: Side-light, busy background, stability, focus, sharpness
        if (checkFraming) {
            errorScore = 0.1f
            when {
                mode != PhotoMode.DOCUMENT && abs(sensor.rollDegrees) > 4.0f -> {
                    level = GuidanceLevel.ADJUST; direction = DirectionHint.TILT_LEVEL
                    msgHi = "फोन को सीधा रखिए"; msgEn = "Keep the phone level"; key = "tilt_level"
                }
                !sensor.isStable -> {
                    level = GuidanceLevel.ADJUST; direction = DirectionHint.HOLD_STEADY
                    msgHi = "हाथ बिल्कुल स्थिर रखिए"; msgEn = "Hold the phone steady"; key = "steady"
                }
                !isFocused -> {
                    level = GuidanceLevel.ADJUST; direction = DirectionHint.NONE
                    msgHi = "फोकस लॉक होने दीजिए"; msgEn = "Waiting for autofocus lock"; key = "focus"
                }
                !checkSharp -> {
                    level = GuidanceLevel.ADJUST; direction = DirectionHint.HOLD_STEADY
                    msgHi = "इमेज सॉफ्ट है — स्थिर रखकर टैप-फोकस करें"; msgEn = "Soft focus — hold still or tap subject"; key = "blur"
                }
                !checkBg -> {
                    level = GuidanceLevel.ADJUST; direction = DirectionHint.NONE
                    when (subject.distractionType) {
                        DistractionType.BEHIND_HEAD -> {
                            msgHi = "सिर के ठीक पीछे कुछ आ रहा है — अच्छा नहीं लगेगा, थोड़ा साइड हटें या हटा दें"
                            msgEn = "Distraction behind head — step slightly aside or remove it"
                            key = "dist_head"
                        }
                        DistractionType.EDGE_INTRUSION -> {
                            val sideHi = if (subject.distractionSide == "left") "बाईं" else "दाईं"
                            val sideEn = if (subject.distractionSide == "left") "left" else "right"
                            msgHi = "$sideHi तरफ़ किनारे पर कुछ अनचाहा आ रहा है — हटाएं या फ्रेम घुमाएं"
                            msgEn = "Unwanted object on $sideEn edge — remove it or reframe"
                            key = "dist_edge"
                        }
                        DistractionType.FOREGROUND_BLOCK -> {
                            msgHi = "आगे कुछ रुकावट है जिससे फोटो अच्छा नहीं लगेगा — इसे हटा दें"
                            msgEn = "Foreground distraction detected — move it out of the way"
                            key = "dist_front"
                        }
                        else -> {
                            msgHi = "पीछे बैकग्राउंड बिखरा है — साफ़ जगह चुनें (या 'ऐसे ही रखें' दबाएं)"
                            msgEn = "Busy background — cleaner spot looks better (or tap Keep)"
                            key = "bg_busy"
                        }
                    }
                }
                quality.lightingType == LightingType.UNEVEN_SIDE_LEFT || quality.lightingType == LightingType.UNEVEN_SIDE_RIGHT -> {
                    level = GuidanceLevel.PERFECT; direction = DirectionHint.NONE
                    msgHi = "अच्छी फोटो! साइड लाइट है — तैयार"; msgEn = "Ready! Nice side lighting"; key = "perfect"
                    errorScore = 0f
                }
                else -> {
                    level = GuidanceLevel.PERFECT; direction = DirectionHint.NONE
                    msgHi = "बहुत बढ़िया! अब फोटो बिल्कुल तैयार है"; msgEn = "Excellent! Ready to capture"; key = "perfect"
                    errorScore = 0f
                }
            }
        }

        val ready = level == GuidanceLevel.PERFECT && checkLight && checkStable && checkSharp && checkFocus && checkTilt && checkFraming
        return buildState(
            level, direction, msgHi, msgEn, angleHi, angleEn, compHi, compEn, key, ready,
            ReadinessBreakdown(checkFraming, checkLight, checkFocus, checkSharp, checkStable, checkTilt, checkBg),
            subject, activePrimary, quality, sensor, errorScore, previousKey, previousErrorScore
        )
    }

    private fun angleAdvice(mode: PhotoMode, pitchDeg: Float): Pair<String, String> {
        val p = abs(pitchDeg)
        return when (mode) {
            PhotoMode.SINGLE_PERSON, PhotoMode.SELFIE -> when {
                pitchDeg > 22f -> "टिप: आंखों के लेवल (0°) पर रखें" to "Tip: Keep at eye level (0°)"
                pitchDeg < -18f -> "टिप: लो एंगल — दमदार लुक" to "Tip: Low angle — bold look"
                else -> "एंगल: Eye-Level (बेस्ट पोर्ट्रेट)" to "Angle: Eye-Level (best)"
            }
            PhotoMode.FULL_BODY -> when {
                pitchDeg > 18f -> "टिप: कमर के लेवल पर सीधा रखें" to "Tip: Hold at waist level"
                else -> "एंगल: Waist-Level (सही अनुपात)" to "Angle: Waist-Level"
            }
            PhotoMode.FOOD, PhotoMode.PRODUCT, PhotoMode.OBJECT -> when {
                p >= 68f -> "एंगल: Flat-Lay (90° ऊपर से)" to "Angle: Flat-Lay (90°)"
                p in 30f..67f -> "एंगल: 45° Three-Quarter (गहराई)" to "Angle: 45° 3D Depth"
                else -> "एंगल: Eye-Level (0° सामने से)" to "Angle: Eye-Level (0°)"
            }
            PhotoMode.PET -> "टिप: जानवर की आंखों के लेवल पर झुकें" to "Tip: Crouch to pet's eye level"
            PhotoMode.MACRO -> "टिप: फोन स्थिर रखें, बहुत पास न सटाएं" to "Tip: Hold steady at min focus"
            PhotoMode.ARCHITECTURE -> "टिप: दीवारें सीधी रखने के लिए फोन सीधा रखें" to "Tip: Keep vertical lines straight"
            PhotoMode.NIGHT -> "टिप: किसी सहारे पर टिकाकर क्लिक करें" to "Tip: Brace hands for crisp night shot"
            PhotoMode.GROUP -> "टिप: फोन सीधा रखें, किनारे हल्के अंदर मोड़ें" to "Tip: Level phone, curve group edges"
            PhotoMode.NATURE, PhotoMode.LANDSCAPE -> "टिप: Horizon लाइन बिल्कुल सीधी रखें" to "Tip: Keep horizon perfectly level"
            PhotoMode.DOCUMENT -> "टिप: कागज के ऊपर 90° सीधा पकड़ें" to "Tip: Hold flat at 90° above page"
        }
    }

    private fun buildState(
        level: GuidanceLevel,
        direction: DirectionHint,
        msgHi: String,
        msgEn: String,
        angleHi: String?,
        angleEn: String?,
        compHi: String,
        compEn: String,
        key: String,
        ready: Boolean,
        readiness: ReadinessBreakdown,
        subject: SubjectDetection,
        primaryBox: RectF?,
        quality: QualityMetrics,
        sensor: SensorState,
        errorScore: Float,
        previousKey: String,
        previousErrorScore: Float
    ): GuidanceState {
        val improved = previousKey.isNotEmpty() && previousKey != key &&
            (errorScore + 0.08f < previousErrorScore || (level == GuidanceLevel.PERFECT && previousKey != "perfect"))
        val noteHi = if (improved) "बेहतर हुआ!" else null
        val noteEn = if (improved) "Improved!" else null
        val finalHi = if (improved && key != "perfect") "बेहतर! अब $msgHi" else msgHi
        val finalEn = if (improved && key != "perfect") "Nice! Now $msgEn" else msgEn

        return GuidanceState(
            level = level,
            direction = direction,
            messageHi = finalHi,
            messageEn = finalEn,
            angleTipHi = angleHi,
            angleTipEn = angleEn,
            compositionRuleHi = compHi,
            compositionRuleEn = compEn,
            speechKey = key,
            improvementNoteHi = noteHi,
            improvementNoteEn = noteEn,
            readyForCapture = ready,
            readiness = readiness,
            lightingType = quality.lightingType,
            detectedItems = subject.items,
            subjectBoxes = subject.boxes,
            primaryBox = primaryBox,
            rollDegrees = sensor.rollDegrees,
            pitchDegrees = sensor.pitchDegrees,
            isStable = sensor.isStable,
            isLowLight = quality.isLowLight,
            isSharp = quality.isSharp,
            distractionType = subject.distractionType,
            distractionBox = subject.distractionBox,
            errorScore = errorScore
        )
    }
}
