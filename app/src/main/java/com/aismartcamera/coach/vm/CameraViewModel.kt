package com.aismartcamera.coach.vm

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.aismartcamera.coach.ai.GuidanceEngine
import com.aismartcamera.coach.ai.PostCaptureAnalyzer
import com.aismartcamera.coach.data.CameraUiState
import com.aismartcamera.coach.data.FlashSetting
import com.aismartcamera.coach.data.PhotoMode
import com.aismartcamera.coach.data.QualityMetrics
import com.aismartcamera.coach.data.SubjectDetection
import com.aismartcamera.coach.data.VoiceLanguage
import com.aismartcamera.coach.sensors.StabilitySensor
import com.aismartcamera.coach.storage.GallerySaver
import com.aismartcamera.coach.storage.ImageMirrorHelper
import com.aismartcamera.coach.voice.VoiceCoach
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class CameraViewModel(application: Application) : AndroidViewModel(application) {

    private val prefs = application.getSharedPreferences("coach_prefs", Context.MODE_PRIVATE)

    private val _uiState = MutableStateFlow(
        CameraUiState(
            mirrorFrontCamera = prefs.getBoolean("mirror_front", false),
            mirrorBackCamera = prefs.getBoolean("mirror_back", false),
            voiceSpeed = prefs.getFloat("voice_speed", 1.0f)
        )
    )
    val uiState: StateFlow<CameraUiState> = _uiState.asStateFlow()

    private val _previewVersion = MutableStateFlow(0)
    val previewVersion: StateFlow<Int> = _previewVersion.asStateFlow()

    val stabilitySensor = StabilitySensor(application)
    private val voiceCoach = VoiceCoach(application)

    private var countdownJob: Job? = null
    private var lastCapturedFile: File? = null
    private var triggerCaptureCallback: (() -> Unit)? = null
    private var lastSpeechKey: String = ""
    private var lastErrorScore: Float = 1f

    fun registerCaptureCallback(callback: () -> Unit) {
        triggerCaptureCallback = callback
    }

    fun startSensors() = stabilitySensor.start()
    fun stopSensors() {
        stabilitySensor.stop()
        cancelCountdown()
    }

    fun selectMode(mode: PhotoMode) {
        cancelCountdown()
        lastSpeechKey = ""
        lastErrorScore = 1f
        _uiState.update { it.copy(mode = mode, selectedObjectIds = emptySet()) }
    }

    fun toggleAutoCapture() {
        cancelCountdown()
        _uiState.update { it.copy(autoCaptureEnabled = !it.autoCaptureEnabled) }
    }

    fun toggleVoice() {
        _uiState.update { it.copy(voiceEnabled = !it.voiceEnabled) }
    }

    fun replayLastInstruction() {
        voiceCoach.replayLast(_uiState.value.voiceSpeed)
    }

    fun setVoiceSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.8f, 1.3f)
        prefs.edit().putFloat("voice_speed", clamped).apply()
        _uiState.update { it.copy(voiceSpeed = clamped) }
    }

    fun cycleFlash() {
        _uiState.update {
            val next = when (it.flashSetting) {
                FlashSetting.OFF -> FlashSetting.AUTO
                FlashSetting.AUTO -> FlashSetting.ON
                FlashSetting.ON -> FlashSetting.OFF
            }
            it.copy(flashSetting = next)
        }
    }

    fun setHasFlashUnit(hasFlash: Boolean) {
        _uiState.update { it.copy(hasFlashUnit = hasFlash) }
    }

    fun toggleGrid() {
        _uiState.update { it.copy(showGrid = !it.showGrid) }
    }

    fun toggleReadinessPanel() {
        _uiState.update { it.copy(showReadinessSheet = !it.showReadinessSheet) }
    }

    fun toggleMirrorFront() {
        _uiState.update {
            val next = !it.mirrorFrontCamera
            prefs.edit().putBoolean("mirror_front", next).apply()
            it.copy(mirrorFrontCamera = next)
        }
    }

    fun toggleMirrorBack() {
        _uiState.update {
            val next = !it.mirrorBackCamera
            prefs.edit().putBoolean("mirror_back", next).apply()
            it.copy(mirrorBackCamera = next)
        }
    }

    fun toggleCameraFacing() {
        cancelCountdown()
        _uiState.update {
            val nextFront = !it.isFrontCamera
            val nextMode = if (nextFront && it.mode == PhotoMode.SINGLE_PERSON) PhotoMode.SELFIE
                else if (!nextFront && it.mode == PhotoMode.SELFIE) PhotoMode.SINGLE_PERSON
                else it.mode
            it.copy(isFrontCamera = nextFront, mode = nextMode, selectedObjectIds = emptySet())
        }
    }

    fun setLanguage(language: VoiceLanguage) {
        _uiState.update { it.copy(language = language) }
    }

    fun setFocusState(focused: Boolean) {
        _uiState.update { it.copy(isFocused = focused) }
    }

    fun onPreviewTapped(normX: Float, normY: Float): Pair<Float, Float>? {
        val state = _uiState.value
        val selectable = state.mode in listOf(
            PhotoMode.OBJECT, PhotoMode.PRODUCT, PhotoMode.FOOD,
            PhotoMode.PET, PhotoMode.MACRO, PhotoMode.GROUP
        )
        if (!selectable) return null

        val hit = state.guidance.detectedItems.firstOrNull { item ->
            item.id != null && item.box.contains(normX, normY)
        } ?: return null

        val hitId = hit.id ?: return null
        val updatedSet = state.selectedObjectIds.toMutableSet().apply {
            if (contains(hitId)) remove(hitId) else add(hitId)
        }
        _uiState.update { it.copy(selectedObjectIds = updatedSet) }
        cancelCountdown()

        val selectedBoxes = state.guidance.detectedItems
            .filter { it.id != null && updatedSet.contains(it.id) }
            .map { it.box }
        return if (selectedBoxes.isNotEmpty()) {
            val cx = (selectedBoxes.minOf { it.left } + selectedBoxes.maxOf { it.right }) / 2f
            val cy = (selectedBoxes.minOf { it.top } + selectedBoxes.maxOf { it.bottom }) / 2f
            cx to cy
        } else null
    }

    fun clearObjectSelection() {
        _uiState.update { it.copy(selectedObjectIds = emptySet()) }
        cancelCountdown()
    }

    fun onAnalysisResult(subject: SubjectDetection, quality: QualityMetrics) {
        val state = _uiState.value
        if (state.capturedPhotoUri != null || state.isCapturing || state.isProcessingPhoto) return

        val guidance = GuidanceEngine.evaluate(
            mode = state.mode,
            subject = subject,
            quality = quality,
            sensor = stabilitySensor.currentState,
            isFocused = state.isFocused,
            selectedObjectIds = state.selectedObjectIds,
            previousKey = lastSpeechKey,
            previousErrorScore = lastErrorScore
        )
        lastSpeechKey = guidance.speechKey
        lastErrorScore = guidance.errorScore

        _uiState.update { it.copy(guidance = guidance) }

        voiceCoach.speakIfChanged(
            key = guidance.speechKey,
            message = guidance.messageFor(state.language),
            language = state.language,
            enabled = state.voiceEnabled,
            speed = state.voiceSpeed
        )

        if (state.autoCaptureEnabled && guidance.readyForCapture) {
            startAutoCaptureCountdown()
        } else {
            cancelCountdown()
        }
    }

    private fun startAutoCaptureCountdown() {
        if (countdownJob?.isActive == true) return
        countdownJob = viewModelScope.launch {
            _uiState.update { it.copy(countdownSeconds = 2) }
            delay(1000)
            if (!_uiState.value.guidance.readyForCapture || !_uiState.value.autoCaptureEnabled) {
                cancelCountdown(); return@launch
            }
            _uiState.update { it.copy(countdownSeconds = 1) }
            delay(1000)
            if (!_uiState.value.guidance.readyForCapture || !_uiState.value.autoCaptureEnabled) {
                cancelCountdown(); return@launch
            }
            _uiState.update { it.copy(countdownSeconds = null, isCapturing = true) }
            val clickMsg = if (_uiState.value.language == VoiceLanguage.HINDI) "फोटो क्लिक हो रही है" else "Capturing photo"
            voiceCoach.speakImmediate(clickMsg, _uiState.value.language, _uiState.value.voiceEnabled, _uiState.value.voiceSpeed)
            triggerCaptureCallback?.invoke()
        }
    }

    fun cancelCountdown() {
        countdownJob?.cancel()
        countdownJob = null
        if (_uiState.value.countdownSeconds != null) {
            _uiState.update { it.copy(countdownSeconds = null) }
        }
    }

    fun requestManualCapture() {
        cancelCountdown()
        if (_uiState.value.isCapturing || _uiState.value.isProcessingPhoto) return
        _uiState.update { it.copy(isCapturing = true) }
        triggerCaptureCallback?.invoke()
    }

    fun onPhotoCaptured(file: File) {
        val state = _uiState.value
        val shouldMirror = if (state.isFrontCamera) state.mirrorFrontCamera else state.mirrorBackCamera
        _uiState.update { it.copy(isProcessingPhoto = true) }

        viewModelScope.launch {
            val (processed, report) = withContext(Dispatchers.IO) {
                val out = ImageMirrorHelper.processCapturedFile(file, mirrorHorizontal = shouldMirror)
                val rep = PostCaptureAnalyzer.analyzeFile(out)
                out to rep
            }
            lastCapturedFile = processed
            _previewVersion.value += 1
            _uiState.update {
                it.copy(
                    capturedPhotoUri = Uri.fromFile(processed),
                    postCaptureReport = report,
                    savedToGallery = false,
                    isCapturing = false,
                    isProcessingPhoto = false,
                    countdownSeconds = null
                )
            }
        }
    }

    fun flipCapturedPhotoNow() {
        val file = lastCapturedFile ?: return
        viewModelScope.launch {
            withContext(Dispatchers.IO) { ImageMirrorHelper.flipFileHorizontally(file) }
            _previewVersion.value += 1
            _uiState.update {
                it.copy(
                    savedToGallery = false,
                    statusToast = if (it.language == VoiceLanguage.HINDI) "फोटो पलट दी गई" else "Photo flipped"
                )
            }
        }
    }

    fun onCaptureFailed(errorMessage: String) {
        _uiState.update {
            it.copy(isCapturing = false, isProcessingPhoto = false, countdownSeconds = null, statusToast = errorMessage)
        }
    }

    fun saveCapturedPhotoToGallery() {
        val file = lastCapturedFile ?: return
        viewModelScope.launch {
            val savedUri = withContext(Dispatchers.IO) {
                GallerySaver.saveOriginalToGallery(getApplication(), file)
            }
            _uiState.update {
                it.copy(
                    savedToGallery = savedUri != null,
                    statusToast = if (savedUri != null) {
                        if (it.language == VoiceLanguage.HINDI) "फोटो गैलरी में सेव हो गई" else "Saved to Gallery"
                    } else {
                        if (it.language == VoiceLanguage.HINDI) "सेव करने में समस्या आई" else "Failed to save photo"
                    }
                )
            }
        }
    }

    fun retakePhoto() {
        lastCapturedFile?.delete()
        lastCapturedFile = null
        _uiState.update {
            it.copy(
                capturedPhotoUri = null,
                postCaptureReport = null,
                savedToGallery = false,
                countdownSeconds = null,
                isCapturing = false,
                isProcessingPhoto = false
            )
        }
    }

    fun getLastCapturedFile(): File? = lastCapturedFile

    fun clearToast() {
        _uiState.update { it.copy(statusToast = null) }
    }

    override fun onCleared() {
        super.onCleared()
        stabilitySensor.stop()
        voiceCoach.shutdown()
        cancelCountdown()
    }
}
