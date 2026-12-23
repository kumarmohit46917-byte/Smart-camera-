package com.aismartcamera.coach.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.PanTool
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aismartcamera.coach.data.DirectionHint
import com.aismartcamera.coach.data.GuidanceLevel
import com.aismartcamera.coach.data.GuidanceState
import com.aismartcamera.coach.data.PhotoMode
import com.aismartcamera.coach.ui.theme.CoachGreen
import com.aismartcamera.coach.ui.theme.CoachRed
import com.aismartcamera.coach.ui.theme.CoachYellow
import kotlin.math.abs

@Composable
fun GuidanceOverlay(
    guidance: GuidanceState,
    mode: PhotoMode,
    showGrid: Boolean,
    countdownSeconds: Int?,
    modifier: Modifier = Modifier
) {
    val statusColor = when (guidance.level) {
        GuidanceLevel.PERFECT -> CoachGreen
        GuidanceLevel.ADJUST -> CoachYellow
        GuidanceLevel.BAD -> CoachRed
    }

    val pulseTransition = rememberInfiniteTransition(label = "arrow_pulse")
    val pulseOffset by pulseTransition.animateFloat(
        initialValue = -6f,
        targetValue = 6f,
        animationSpec = infiniteRepeatable(tween(650), RepeatMode.Reverse),
        label = "pulse"
    )

    Box(modifier = modifier.fillMaxSize()) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            // 1. Composition Rule-of-Thirds Grid
            if (showGrid) {
                val gridColor = Color.White.copy(alpha = 0.24f)
                drawLine(gridColor, Offset(w / 3f, 0f), Offset(w / 3f, h), strokeWidth = 1.5f)
                drawLine(gridColor, Offset(2f * w / 3f, 0f), Offset(2f * w / 3f, h), strokeWidth = 1.5f)
                drawLine(gridColor, Offset(0f, h / 3f), Offset(w, h / 3f), strokeWidth = 1.5f)
                drawLine(gridColor, Offset(0f, 2f * h / 3f), Offset(w, 2f * h / 3f), strokeWidth = 1.5f)
            }

            // 2. Document Corner Frame Guide
            if (mode == PhotoMode.DOCUMENT) {
                val padX = w * 0.08f
                val padY = h * 0.16f
                drawRoundRect(
                    color = statusColor.copy(alpha = 0.85f),
                    topLeft = Offset(padX, padY),
                    size = Size(w - padX * 2, h - padY * 2),
                    cornerRadius = CornerRadius(24f, 24f),
                    style = Stroke(
                        width = 6f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(28f, 18f), 0f)
                    )
                )
            }

            // 3. Horizon Level Indicator
            val horizonColor = if (abs(guidance.rollDegrees) < 7.5f) CoachGreen else CoachYellow
            val cx = w / 2f
            val cy = h / 2f
            rotate(degrees = -guidance.rollDegrees, pivot = Offset(cx, cy)) {
                drawLine(
                    color = horizonColor.copy(alpha = 0.7f),
                    start = Offset(cx - 110f, cy),
                    end = Offset(cx - 32f, cy),
                    strokeWidth = 4f
                )
                drawLine(
                    color = horizonColor.copy(alpha = 0.7f),
                    start = Offset(cx + 32f, cy),
                    end = Offset(cx + 110f, cy),
                    strokeWidth = 4f
                )
            }

            // 4. Detected Subject / Face Boxes
            guidance.subjectBoxes.forEach { box ->
                val left = box.left * w
                val top = box.top * h
                val bw = box.width() * w
                val bh = box.height() * h
                drawRoundRect(
                    color = statusColor,
                    topLeft = Offset(left, top),
                    size = Size(bw, bh),
                    cornerRadius = CornerRadius(18f, 18f),
                    style = Stroke(width = 5f)
                )
            }

            // 5. Center target reticle
            drawCircle(
                color = statusColor.copy(alpha = 0.6f),
                radius = 16f,
                center = Offset(cx, cy),
                style = Stroke(width = 3f)
            )
        }

        // Large Clear Directional Arrow
        if (guidance.direction != DirectionHint.NONE && countdownSeconds == null) {
            val icon = when (guidance.direction) {
                DirectionHint.LEFT -> Icons.AutoMirrored.Filled.ArrowBack
                DirectionHint.RIGHT -> Icons.AutoMirrored.Filled.ArrowForward
                DirectionHint.UP -> Icons.Default.ArrowUpward
                DirectionHint.DOWN -> Icons.Default.ArrowDownward
                DirectionHint.MOVE_CLOSER -> Icons.Default.ZoomIn
                DirectionHint.MOVE_BACK -> Icons.Default.ZoomOut
                DirectionHint.TILT_LEVEL -> Icons.Default.ScreenRotation
                DirectionHint.HOLD_STEADY -> Icons.Default.PanTool
                DirectionHint.NONE -> Icons.AutoMirrored.Filled.ArrowForward
            }

            val arrowAlign = when (guidance.direction) {
                DirectionHint.LEFT -> Alignment.CenterStart
                DirectionHint.RIGHT -> Alignment.CenterEnd
                DirectionHint.UP -> Alignment.TopCenter
                DirectionHint.DOWN -> Alignment.BottomCenter
                else -> Alignment.Center
            }

            val arrowModifier = when (guidance.direction) {
                DirectionHint.LEFT -> Modifier.padding(start = 24.dp).offset(x = pulseOffset.dp)
                DirectionHint.RIGHT -> Modifier.padding(end = 24.dp).offset(x = (-pulseOffset).dp)
                DirectionHint.UP -> Modifier.padding(top = 140.dp).offset(y = pulseOffset.dp)
                DirectionHint.DOWN -> Modifier.padding(bottom = 190.dp).offset(y = (-pulseOffset).dp)
                else -> Modifier
            }

            Box(
                modifier = arrowModifier
                    .align(arrowAlign)
                    .size(72.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.58f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = guidance.direction.name,
                    tint = statusColor,
                    modifier = Modifier.size(44.dp)
                )
            }
        }

        // Big 2-Second Auto-Capture Countdown
        if (countdownSeconds != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(120.dp)
                    .clip(CircleShape)
                    .background(CoachGreen.copy(alpha = 0.85f)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = countdownSeconds.toString(),
                    color = Color.Black,
                    fontSize = 56.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}
