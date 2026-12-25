package com.aismartcamera.coach.vm

import android.app.Application
import android.content.Context
import android.net.Uri
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.aismartcamera.coach.ai.GuidanceEngine
import com.aismartcamera.coach.ai.PostCaptureAnalyzer
import com.aismartcamera.coach.data.CameraUiState
import com.aismartcamera.coach.data.FlashSetting
import com.aismartcamera.coach.data.PhotoMode
import com.aismartcamera.coach.data.QualityMetrics
import com.aismartcamera.coach.data.SceneSuggestion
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
            autoSceneEnabled = prefs.getBoolean("auto_scene", true),
            autoSwitchMode = prefs.getBoolean("auto_switch_mode", false),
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

    // Scene suggestion debounce state
    private var candidateSceneMode: PhotoMode? = null
    private var candidateSceneStreak: Int = 0
    private val dismissedSceneUntilMs = mutableMapOf<PhotoMode, Long>()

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
        candidateSceneMode = null
        candidateSceneStreak = 0
        _uiState.update { it.copy(mode = mode, selectedObjectIds = emptySet(), suggestedScene = null, ignoreDistraction = false) }
    }

    fun toggleAutoScene() {
        _uiState.update {
            val next = !it.autoSceneEnabled
            prefs.edit().putBoolean("auto_scene", next).apply()
            if (!next) {
                candidateSceneMode = null
                candidateSceneStreak = 0
            }
            it.copy(
                autoSceneEnabled = next,
                suggestedScene = if (next) it.suggestedScene else null
            )
        }
    }

    fun toggleAutoSwitchMode() {
        _uiState.update {
            val next = !it.autoSwitchMode
            prefs.edit().putBoolean("auto_switch_mode", next).apply()
            it.copy(autoSwitchMode = next)
        }
    }

    fun onSceneSuggestion(suggestion: SceneSuggestion?) {
        val state = _uiState.value
        if (!state.autoSceneEnabled || state.capturedPhotoUri != null || state.isCapturing || state.isProcessingPhoto) {
            return
        }

        if (suggestion == null || suggestion.mode == state.mode) {
            candidateSceneMode = null
            candidateSceneStreak = 0
            if (state.suggestedScene != null) {
                _uiState.update { it.copy(suggestedScene = null) }
            }
            return
        }

        val now = SystemClock.elapsedRealtime()
        val suppressedUntil = dismissedSceneUntilMs[suggestion.mode] ?: 0L
        if (now < suppressedUntil) return

        if (suggestion.mode == candidateSceneMode) {
            candidateSceneStreak += 1
        } else {
            candidateSceneMode = suggestion.mode
            candidateSceneStreak = 1
        }

        // Wait for 3 consecutive matching classifications (~2.7s) to avoid flickering
        if (candidateSceneStreak < 3) return

        if (state.autoSwitchMode) {
            selectMode(suggestion.mode)
            val msg = if (state.language == VoiceLanguage.HINDI) {
                "ऑटो: ${suggestion.mode.labelHi} मोड"
            } else {
                "Auto: ${suggestion.mode.labelEn} mode"
            }
            _uiState.update { it.copy(statusToast = msg) }
            voiceCoach.speakImmediate(msg, state.language, state.voiceEnabled, state.voiceSpeed)
        } else {
            _uiState.update { it.copy(suggestedScene = suggestion) }
        }
    }

    fun applySuggestedScene() {
        val state = _uiState.value
        val suggested = state.suggestedScene ?: return
        selectMode(suggested.mode)
        val msg = if (state.language == VoiceLanguage.HINDI) {
            "${suggested.mode.labelHi} मोड चालू किया"
        } else {
            "Switched to ${suggested.mode.labelEn} mode"
        }
        voiceCoach.speakImmediate(msg, state.language, state.voiceEnabled, state.voiceSpeed)
    }

    fun dismissSuggestedScene() {
        val suggested = _uiState.value.suggestedScene ?: return
        dismissedSceneUntilMs[suggested.mode] = SystemClock.elapsedRealtime() + 15_000L
        candidateSceneMode = null
        candidateSceneStreak = 0
        _uiState.update { it.copy(suggestedScene = null) }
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
        candidateSceneMode = null
        candidateSceneStreak = 0
        _uiState.update {
            val nextFront = !it.isFrontCamera
            val nextMode = if (nextFront && it.mode == PhotoMode.SINGLE_PERSON) PhotoMode.SELFIE
                else if (!nextFront && it.mode == PhotoMode.SELFIE) PhotoMode.SINGLE_PERSON
                else it.mode
            it.copy(
                isFrontCamera = nextFront,
                mode = nextMode,
                selectedObjectIds = emptySet(),
                suggestedScene = null,
                ignoreDistraction = false
            )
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

    fun setIgnoreDistraction(ignore: Boolean) {
        _uiState.update { it.copy(ignoreDistraction = ignore) }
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
            previousErrorScore = lastErrorScore,
            ignoreDistraction = state.ignoreDistraction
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

    private fun isLiveSensorStillValid(): Boolean {
        val mode = _uiState.value.mode
        val s = stabilitySensor.currentState
        if (!s.isStable) return false
        return when (mode) {
            PhotoMode.DOCUMENT -> s.isFlatForDocument
            PhotoMode.NATURE, PhotoMode.LANDSCAPE, PhotoMode.ARCHITECTURE -> s.isHorizonLevel
            else -> s.isLevel
        }
    }

    private fun startAutoCaptureCountdown() {
        if (countdownJob?.isActive == true) return
        countdownJob = viewModelScope.launch {
            _uiState.update { it.copy(countdownSeconds = 2) }
            delay(1000)
            if (!_uiState.value.guidance.readyForCapture || !_uiState.value.autoCaptureEnabled || !isLiveSensorStillValid()) {
                cancelCountdown(); return@launch
            }
            _uiState.update { it.copy(countdownSeconds = 1) }
            delay(1000)
            if (!_uiState.value.guidance.readyForCapture || !_uiState.value.autoCaptureEnabled || !isLiveSensorStillValid()) {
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
                isProcessingPhoto = false,
                ignoreDistraction = false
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
