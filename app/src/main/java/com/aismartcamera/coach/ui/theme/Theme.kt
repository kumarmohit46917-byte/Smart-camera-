package com.aismartcamera.coach.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val CoachGreen = Color(0xFF22C55E)
val CoachYellow = Color(0xFFFACC15)
val CoachRed = Color(0xFFEF4444)
val CoachAccent = Color(0xFF38BDF8)

private val DarkColors = darkColorScheme(
    primary = CoachGreen,
    secondary = CoachAccent,
    background = Color(0xFF0A0A0C),
    surface = Color(0xFF141418),
    onPrimary = Color.Black,
    onBackground = Color.White,
    onSurface = Color.White
)

@Composable
fun AISmartCameraCoachTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkColors,
        content = content
    )
}
