package com.aismartcamera.coach.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.MediaStore
import android.view.MotionEvent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.aismartcamera.coach.ai.MultiModalAnalyzer
import com.aismartcamera.coach.data.GuidanceLevel
import com.aismartcamera.coach.data.PhotoMode
import com.aismartcamera.coach.data.VoiceLanguage
import com.aismartcamera.coach.ui.theme.CoachAccent
import com.aismartcamera.coach.ui.theme.CoachGreen
import com.aismartcamera.coach.ui.theme.CoachRed
import com.aismartcamera.coach.ui.theme.CoachYellow
import com.aismartcamera.coach.vm.CameraViewModel
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@Composable
fun CameraCoachApp(vm: CameraViewModel = viewModel()) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val state by vm.uiState.collectAsStateWithLifecycle()
    val previewVersion by vm.previewVersion.collectAsStateWithLifecycle()

    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var showSettings by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted -> hasPermission = granted }

    val storagePermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted -> if (granted) vm.saveCapturedPhotoToGallery() }

    LaunchedEffect(Unit) {
        if (!hasPermission) permissionLauncher.launch(Manifest.permission.CAMERA)
    }

    LaunchedEffect(state.statusToast) {
        state.statusToast?.let {
            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
            vm.clearToast()
        }
    }

    DisposableEffect(lifecycleOwner) {
        vm.startSensors()
        onDispose { vm.stopSensors() }
    }

    if (!hasPermission) {
        PermissionDeniedScreen(onRequestAgain = { permissionLauncher.launch(Manifest.permission.CAMERA) })
        return
    }

    val capturedUri = state.capturedPhotoUri
    if (capturedUri != null) {
        PhotoPreviewScreen(
            photoUri = capturedUri,
            photoFile = vm.getLastCapturedFile(),
            savedToGallery = state.savedToGallery,
            previewVersion = previewVersion,
            language = state.language,
            onRetake = { vm.retakePhoto() },
            onFlipNow = { vm.flipCapturedPhotoNow() },
            onSave = {
                if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
                    PackageManager.PERMISSION_GRANTED
                ) {
                    storagePermLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                } else {
                    vm.saveCapturedPhotoToGallery()
                }
            }
        )
        return
    }

    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    val imageCapture = remember {
        ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
            .build()
    }
    val analyzer = remember {
        MultiModalAnalyzer(
            modeProvider = { vm.uiState.value.mode },
            isFrontCameraProvider = { vm.uiState.value.isFrontCamera },
            onResult = { subject, quality ->
                ContextCompat.getMainExecutor(context).execute {
                    vm.onAnalysisResult(subject, quality)
                }
            }
        )
    }

    DisposableEffect(Unit) {
        onDispose {
            analyzer.close()
            analysisExecutor.shutdown()
        }
    }

    LaunchedEffect(imageCapture) {
        vm.registerCaptureCallback {
            val outDir = File(context.cacheDir, "captured").apply { mkdirs() }
            val outFile = File(outDir, "capture_${System.currentTimeMillis()}.jpg")
            val outputOptions = ImageCapture.OutputFileOptions.Builder(outFile).build()
            imageCapture.takePicture(
                outputOptions,
                ContextCompat.getMainExecutor(context),
                object : ImageCapture.OnImageSavedCallback {
                    override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                        vm.onPhotoCaptured(outFile)
                    }
                    override fun onError(exception: ImageCaptureException) {
                        vm.onCaptureFailed("Capture failed: ${exception.localizedMessage}")
                    }
                }
            )
        }
    }

    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FIT_CENTER
        }
    }

    LaunchedEffect(state.isFrontCamera) {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        cameraProviderFuture.addListener({
            val cameraProvider = try {
                cameraProviderFuture.get()
            } catch (e: Exception) {
                vm.onCaptureFailed("Camera init error: ${e.localizedMessage}")
                return@addListener
            }

            val selector = if (state.isFrontCamera) {
                CameraSelector.DEFAULT_FRONT_CAMERA
            } else {
                CameraSelector.DEFAULT_BACK_CAMERA
            }

            val preview = Preview.Builder().build().also {
                it.setSurfaceProvider(previewView.surfaceProvider)
            }

            val imageAnalysis = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
                .also { it.setAnalyzer(analysisExecutor, analyzer) }

            try {
                cameraProvider.unbindAll()
                val camera = cameraProvider.bindToLifecycle(
                    lifecycleOwner,
                    selector,
                    preview,
                    imageCapture,
                    imageAnalysis
                )

                // Smart Multi-Object Tap-to-Select + Autofocus
                previewView.setOnTouchListener { view, event ->
                    if (event.action == MotionEvent.ACTION_UP && view.width > 0 && view.height > 0) {
                        val normX = (event.x / view.width).coerceIn(0f, 1f)
                        val normY = (event.y / view.height).coerceIn(0f, 1f)

                        val focusNorm = vm.onPreviewTapped(normX, normY) ?: (normX to normY)
                        val fx = focusNorm.first * view.width
                        val fy = focusNorm.second * view.height

                        val point = previewView.meteringPointFactory.createPoint(fx, fy)
                        val action = FocusMeteringAction.Builder(point)
                            .setAutoCancelDuration(3, TimeUnit.SECONDS)
                            .build()
                        vm.setFocusState(false)
                        camera.cameraControl.startFocusAndMetering(action).addListener({
                            vm.setFocusState(true)
                        }, ContextCompat.getMainExecutor(context))
                        view.performClick()
                    }
                    true
                }
            } catch (e: Exception) {
                vm.onCaptureFailed("Camera error: ${e.localizedMessage}")
            }
        }, ContextCompat.getMainExecutor(context))
    }

    val badgeColor = when (state.guidance.level) {
        GuidanceLevel.PERFECT -> CoachGreen
        GuidanceLevel.ADJUST -> CoachYellow
        GuidanceLevel.BAD -> CoachRed
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())

        GuidanceOverlay(
            guidance = state.guidance,
            mode = state.mode,
            showGrid = state.showGrid,
            selectedObjectIds = state.selectedObjectIds,
            countdownSeconds = state.countdownSeconds
        )

        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Surface(shape = RoundedCornerShape(50), color = Color.Black.copy(alpha = 0.6f)) {
                        Text(
                            text = if (state.language == VoiceLanguage.HINDI) state.mode.labelHi else state.mode.labelEn,
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }

                    if (state.selectedObjectIds.isNotEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = CoachAccent.copy(alpha = 0.9f),
                            modifier = Modifier.clickable { vm.clearObjectSelection() }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = if (state.language == VoiceLanguage.HINDI) {
                                        "${state.selectedObjectIds.size} चुना • हटाएं"
                                    } else {
                                        "${state.selectedObjectIds.size} selected"
                                    },
                                    color = Color.Black,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Icon(Icons.Default.Close, contentDescription = "Clear", tint = Color.Black, modifier = Modifier.size(14.dp))
                            }
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    IconButton(onClick = { vm.toggleAutoCapture() }) {
                        Icon(
                            imageVector = Icons.Default.AutoAwesome,
                            contentDescription = "Auto Capture",
                            tint = if (state.autoCaptureEnabled) CoachGreen else Color.Gray
                        )
                    }
                    IconButton(onClick = { vm.toggleVoice() }) {
                        Icon(
                            imageVector = if (state.voiceEnabled) Icons.Default.VolumeUp else Icons.Default.VolumeOff,
                            contentDescription = "Voice Toggle",
                            tint = if (state.voiceEnabled) Color.White else Color.Gray
                        )
                    }
                    IconButton(onClick = { showSettings = true }) {
                        Icon(Icons.Default.Settings, contentDescription = "Settings", tint = Color.White)
                    }
                }
            }

            Spacer(Modifier.height(6.dp))

            // Primary AI Guidance Pill
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = Color.Black.copy(alpha = 0.72f),
                modifier = Modifier.border(1.5.dp, badgeColor, RoundedCornerShape(20.dp))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(modifier = Modifier.size(10.dp).clip(CircleShape).background(badgeColor))
                    Text(
                        text = state.guidance.messageFor(state.language),
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            // Camera Angle Coach Pill
            state.guidance.angleTipFor(state.language)?.let { tip ->
                Spacer(Modifier.height(5.dp))
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Color.Black.copy(alpha = 0.55f)
                ) {
                    Text(
                        text = tip,
                        color = Color(0xFFE2E8F0),
                        fontSize = 11.sp,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
        }

        // Bottom Mode Selector & Shutter Bar
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.56f))
                .navigationBarsPadding()
                .padding(top = 10.dp, bottom = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                PhotoMode.entries.forEach { mode ->
                    val selected = state.mode == mode
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (selected) Color.White else Color.White.copy(alpha = 0.14f))
                            .clickable { vm.selectMode(mode) }
                            .padding(horizontal = 14.dp, vertical = 7.dp)
                    ) {
                        Text(
                            text = if (state.language == VoiceLanguage.HINDI) mode.labelHi else mode.labelEn,
                            color = if (selected) Color.Black else Color.White,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                        )
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 28.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = {
                        val intent = Intent(Intent.ACTION_VIEW, MediaStore.Images.Media.EXTERNAL_CONTENT_URI)
                        context.startActivity(intent)
                    },
                    modifier = Modifier.size(48.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.15f))
                ) {
                    Icon(Icons.Default.PhotoLibrary, contentDescription = "Gallery", tint = Color.White)
                }

                Box(
                    modifier = Modifier
                        .size(78.dp)
                        .clip(CircleShape)
                        .border(4.dp, if (state.guidance.readyForCapture) CoachGreen else Color.White, CircleShape)
                        .clickable { vm.requestManualCapture() }
                        .padding(7.dp)
                        .clip(CircleShape)
                        .background(if (state.guidance.readyForCapture) CoachGreen else Color.White)
                )

                IconButton(
                    onClick = { vm.toggleCameraFacing() },
                    modifier = Modifier.size(48.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.15f))
                ) {
                    Icon(Icons.Default.Cameraswitch, contentDescription = "Switch Camera", tint = Color.White)
                }
            }
        }
    }

    if (showSettings) {
        SettingsSheet(
            state = state,
            onDismiss = { showSettings = false },
            onToggleAutoCapture = { vm.toggleAutoCapture() },
            onToggleVoice = { vm.toggleVoice() },
            onToggleGrid = { vm.toggleGrid() },
            onToggleMirrorFront = { vm.toggleMirrorFront() },
            onToggleMirrorBack = { vm.toggleMirrorBack() },
            onSelectLanguage = { vm.setLanguage(it) }
        )
    }
}

@Composable
private fun PermissionDeniedScreen(onRequestAgain: () -> Unit) {
    Box(
        modifier = Modifier.fillMaxSize().background(Color(0xFF0A0A0C)).padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "Camera Permission जरूरी है",
                color = Color.White,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = "AI Smart Camera Coach को लाइव फ्रेमिंग और फोटो क्लिक करने के लिए कैमरा एक्सेस चाहिए। आपकी फोटो सिर्फ आपके फोन में ही रहती है।",
                color = Color.LightGray,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(20.dp))
            Button(onClick = onRequestAgain) { Text("Permission दें") }
        }
    }
}
