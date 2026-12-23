package com.aismartcamera.coach

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.aismartcamera.coach.ui.CameraCoachApp
import com.aismartcamera.coach.ui.theme.AISmartCameraCoachTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AISmartCameraCoachTheme {
                CameraCoachApp()
            }
        }
    }
}
