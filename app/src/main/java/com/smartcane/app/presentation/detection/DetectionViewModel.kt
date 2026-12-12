package com.smartcane.app.presentation.detection

import android.os.SystemClock
import androidx.camera.core.ImageProxy
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartcane.app.data.detection.DetectionRuntimeStatusStore
import com.smartcane.app.data.detection.ModelReadiness
import com.smartcane.app.data.detection.ObjectDetector
import com.smartcane.app.data.detection.VoiceAlertManager
import com.smartcane.app.data.detection.VoiceAlertStatus
import com.smartcane.app.data.detection.toModuleState
import com.smartcane.app.domain.model.DetectionResult
import com.smartcane.app.domain.model.ModuleState
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

data class DetectionUiState(
    val cameraState: ModuleState = ModuleState.NotImplemented(3),
    val aiState: ModuleState = ModuleState.NotImplemented(4),
    val cameraPermissionGranted: Boolean = false,
    val permissionDenied: Boolean = false,
    val modelReadiness: ModelReadiness = ModelReadiness.Missing,
    val modelStatusText: String = "Model durumu kontrol ediliyor.",
    val latestResult: DetectionResult? = null,
    val latestResultNanos: Long? = null,
    val inferenceFps: Float? = null,
    val inferenceTimeMillis: Long? = null,
    val detectedObjectCount: Int? = null,
    val analysisFrameCount: Long = 0,
    val analysisFps: Float? = null,
    val analysisResolution: String? = null,
    val analysisRotationDegrees: Int? = null,
    val estimatedFrameAgeMillis: Long? = null,
    val voiceAlertsEnabled: Boolean = true,
    val voiceAlertStatus: VoiceAlertStatus = VoiceAlertStatus.Initializing,
)

@HiltViewModel
class DetectionViewModel @Inject constructor(
    private val detector: ObjectDetector,
    private val runtimeStatusStore: DetectionRuntimeStatusStore,
    private val voiceAlertManager: VoiceAlertManager,
) : ViewModel() {
    private val mutableUiState = MutableStateFlow(DetectionUiState())
    val uiState: StateFlow<DetectionUiState> = mutableUiState.asStateFlow()
    @Volatile private var cameraGeneration = 0
    private var lastInferenceTimestampNanos: Long? = null
    private var analysisFrameCount = 0L
    private var lastReportedFrameCount = 0L
    private var lastTelemetryTimestampNanos: Long? = null

    init {
        mutableUiState.value = mutableUiState.value.copy(voiceAlertsEnabled = voiceAlertManager.enabled.value)
        viewModelScope.launch {
            voiceAlertManager.status.collect { status ->
                synchronized(this@DetectionViewModel) {
                    mutableUiState.value = mutableUiState.value.copy(voiceAlertStatus = status)
                }
            }
        }
        viewModelScope.launch {
            val readiness = detector.prepare()
            val aiState = readiness.toModuleState()
            synchronized(this@DetectionViewModel) {
                mutableUiState.value = mutableUiState.value.copy(
                    modelReadiness = readiness,
                    aiState = aiState,
                    modelStatusText = readiness.toDisplayText(),
                )
            }
            runtimeStatusStore.updateAi(aiState)
        }
    }

    @Synchronized
    fun onPermissionResult(granted: Boolean) {
        mutableUiState.value = mutableUiState.value.copy(
            cameraPermissionGranted = granted,
            permissionDenied = !granted,
            cameraState = if (granted) ModuleState.Inactive else ModuleState.Error("Kamera izni verilmedi."),
        )
        runtimeStatusStore.updateCamera(mutableUiState.value.cameraState)
    }

    @Synchronized
    fun onCameraStartRequested() {
        cameraGeneration++
        if (!mutableUiState.value.cameraPermissionGranted) {
            onPermissionResult(granted = false)
            return
        }
        resetAnalysisTelemetry()
        mutableUiState.value = mutableUiState.value.copy(
            cameraState = ModuleState.InProgress,
            latestResult = null,
            latestResultNanos = null,
            inferenceFps = null,
            inferenceTimeMillis = null,
            detectedObjectCount = null,
        )
        lastInferenceTimestampNanos = null
        runtimeStatusStore.updateCamera(ModuleState.InProgress)
    }

    @Synchronized // analiz iş parçacığının kopyası "Etkin" durumunu ezmesin
    fun onCameraStarted() {
        mutableUiState.value = mutableUiState.value.copy(cameraState = ModuleState.Active)
        runtimeStatusStore.updateCamera(ModuleState.Active)
    }

    @Synchronized
    fun onCameraError(message: String) {
        cameraGeneration++
        voiceAlertManager.close()
        val error = ModuleState.Error(message)
        mutableUiState.value = mutableUiState.value.copy(cameraState = error, latestResult = null, latestResultNanos = null)
        runtimeStatusStore.updateCamera(error)
    }

    @Synchronized
    fun onCameraStopped() {
        cameraGeneration++
        voiceAlertManager.close()
        resetAnalysisTelemetry()
        mutableUiState.value = mutableUiState.value.copy(
            cameraState = ModuleState.Inactive,
            latestResult = null,
            latestResultNanos = null,
            inferenceFps = null,
            inferenceTimeMillis = null,
            detectedObjectCount = null,
        )
        lastInferenceTimestampNanos = null
        runtimeStatusStore.updateCamera(ModuleState.Inactive)
    }

    @Synchronized
    fun onVoiceAlertsEnabledChanged(enabled: Boolean) {
        voiceAlertManager.setEnabled(enabled)
        mutableUiState.value = mutableUiState.value.copy(voiceAlertsEnabled = enabled)
    }

    fun onFrame(image: ImageProxy) {
        val generation = cameraGeneration
        val capturedAt = System.nanoTime()
        updateAnalysisTelemetry(
            image = image,
            nowNanos = SystemClock.elapsedRealtimeNanos(),
            uptimeMillis = SystemClock.uptimeMillis(),
        )
        if (!detector.canInfer) return
        val result = detector.detect(image) ?: return
        synchronized(this) {
            if (generation == cameraGeneration) onDetectionResult(result, capturedAt)
        }
    }

    /** Separated for deterministic ViewModel tests; frame age remains an approximate clock comparison. */
    @Synchronized
    internal fun updateAnalysisTelemetry(image: ImageProxy, nowNanos: Long, uptimeMillis: Long) {
        analysisFrameCount += 1
        val previousTimestamp = lastTelemetryTimestampNanos
        val fps = previousTimestamp?.let { previous ->
            val elapsed = nowNanos - previous
            if (elapsed > 0) (analysisFrameCount - lastReportedFrameCount) * 1_000_000_000f / elapsed else null
        }
        val shouldPublish = previousTimestamp == null || nowNanos - previousTimestamp >= TELEMETRY_INTERVAL_NANOS
        if (!shouldPublish) return

        val cameraTimestampNanos = image.imageInfo.timestamp
        val uptimeNanos = uptimeMillis * NANOS_PER_MILLISECOND
        val ageNanos = uptimeNanos - cameraTimestampNanos
        val estimatedAgeMillis = if (
            cameraTimestampNanos > 0L && ageNanos in 0..MAX_ESTIMATED_FRAME_AGE_NANOS
        ) ageNanos / NANOS_PER_MILLISECOND else null

        mutableUiState.value = mutableUiState.value.copy(
            analysisFrameCount = analysisFrameCount,
            analysisFps = fps,
            analysisResolution = "${image.width}×${image.height}",
            analysisRotationDegrees = image.imageInfo.rotationDegrees,
            estimatedFrameAgeMillis = estimatedAgeMillis,
        )
        lastTelemetryTimestampNanos = nowNanos
        lastReportedFrameCount = analysisFrameCount
    }

    override fun onCleared() {
        voiceAlertManager.close()
        detector.close()
        super.onCleared()
    }

    private fun resetAnalysisTelemetry() {
        analysisFrameCount = 0L
        lastReportedFrameCount = 0L
        lastTelemetryTimestampNanos = null
        mutableUiState.value = mutableUiState.value.copy(
            analysisFrameCount = 0L,
            analysisFps = null,
            analysisResolution = null,
            analysisRotationDegrees = null,
            estimatedFrameAgeMillis = null,
        )
    }

    @Synchronized
    internal fun onDetectionResult(result: DetectionResult, capturedAt: Long = System.nanoTime()) {
        val now = System.nanoTime()
        val previous = lastInferenceTimestampNanos
        lastInferenceTimestampNanos = now
        voiceAlertManager.onDetections(result.detections)
        mutableUiState.value = mutableUiState.value.copy(
            latestResult = result,
            latestResultNanos = capturedAt,
            inferenceFps = previous?.let { delta -> if (now > delta) 1_000_000_000f / (now - delta) else null },
            inferenceTimeMillis = result.inferenceTimeMillis,
            detectedObjectCount = result.detections.size,
        )
    }

    private fun ModelReadiness.toDisplayText(): String = when (this) {
        ModelReadiness.Missing -> "Nesne algılama modeli bulunamadı."
        ModelReadiness.Ready -> "YOLOv8n hazır: masa, sandalye, çöp kutusu"
        is ModelReadiness.DecoderRequired -> "Model yüklendi; gerçek tensor sözleşmesi incelenmeli: giriş ${inputTensors}, çıkış ${outputTensors}."
        is ModelReadiness.LoadError -> "Model yüklenemedi: $message"
    }

    private companion object {
        const val TELEMETRY_INTERVAL_NANOS = 1_000_000_000L
        const val NANOS_PER_MILLISECOND = 1_000_000L
        const val MAX_ESTIMATED_FRAME_AGE_NANOS = 5_000_000_000L
    }
}


