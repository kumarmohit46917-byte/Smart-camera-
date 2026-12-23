package com.aismartcamera.coach.vm

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.aismartcamera.coach.ai.GuidanceEngine
import com.aismartcamera.coach.data.CameraUiState
import com.aismartcamera.coach.data.PhotoMode
import com.aismartcamera.coach.data.QualityMetrics
import com.aismartcamera.coach.data.SubjectDetection
import com.aismartcamera.coach.data.VoiceLanguage
import com.aismartcamera.coach.sensors.StabilitySensor
import com.aismartcamera.coach.storage.GallerySaver
import com.aismartcamera.coach.voice.VoiceCoach
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

class CameraViewModel(application: Application) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(CameraUiState())
    val uiState: StateFlow<CameraUiState> = _uiState.asStateFlow()

    val stabilitySensor = StabilitySensor(application)
    private val voiceCoach = VoiceCoach(application)

    private var countdownJob: Job? = null
    private var lastCapturedFile: File? = null
    private var triggerCaptureCallback: (() -> Unit)? = null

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
        _uiState.update { it.copy(mode = mode) }
    }

    fun toggleAutoCapture() {
        cancelCountdown()
        _uiState.update { it.copy(autoCaptureEnabled = !it.autoCaptureEnabled) }
    }

    fun toggleVoice() {
        _uiState.update { it.copy(voiceEnabled = !it.voiceEnabled) }
    }

    fun toggleGrid() {
        _uiState.update { it.copy(showGrid = !it.showGrid) }
    }

    fun toggleCameraFacing() {
        cancelCountdown()
        _uiState.update { it.copy(isFrontCamera = !it.isFrontCamera) }
    }

    fun setLanguage(language: VoiceLanguage) {
        _uiState.update { it.copy(language = language) }
    }

    fun setFocusState(focused: Boolean) {
        _uiState.update { it.copy(isFocused = focused) }
    }

    fun onAnalysisResult(subject: SubjectDetection, quality: QualityMetrics) {
        val state = _uiState.value
        if (state.capturedPhotoUri != null || state.isCapturing) return

        val guidance = GuidanceEngine.evaluate(
            mode = state.mode,
            subject = subject,
            quality = quality,
            sensor = stabilitySensor.currentState,
            isFocused = state.isFocused
        )

        _uiState.update { it.copy(guidance = guidance) }

        voiceCoach.speakIfChanged(
            key = guidance.speechKey,
            message = guidance.messageFor(state.language),
            language = state.language,
            enabled = state.voiceEnabled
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
                cancelCountdown()
                return@launch
            }
            _uiState.update { it.copy(countdownSeconds = 1) }
            delay(1000)
            if (!_uiState.value.guidance.readyForCapture || !_uiState.value.autoCaptureEnabled) {
                cancelCountdown()
                return@launch
            }
            _uiState.update { it.copy(countdownSeconds = null, isCapturing = true) }
            val clickMsg = if (_uiState.value.language == VoiceLanguage.HINDI) {
                "फोटो क्लिक हो रही है"
            } else {
                "Capturing photo"
            }
            voiceCoach.speakImmediate(clickMsg, _uiState.value.language, _uiState.value.voiceEnabled)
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
        if (_uiState.value.isCapturing) return
        _uiState.update { it.copy(isCapturing = true) }
        triggerCaptureCallback?.invoke()
    }

    fun onPhotoCaptured(file: File) {
        lastCapturedFile = file
        _uiState.update {
            it.copy(
                capturedPhotoUri = Uri.fromFile(file),
                savedToGallery = false,
                isCapturing = false,
                countdownSeconds = null
            )
        }
    }

    fun onCaptureFailed(errorMessage: String) {
        _uiState.update {
            it.copy(
                isCapturing = false,
                countdownSeconds = null,
                statusToast = errorMessage
            )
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
                savedToGallery = false,
                countdownSeconds = null,
                isCapturing = false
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
