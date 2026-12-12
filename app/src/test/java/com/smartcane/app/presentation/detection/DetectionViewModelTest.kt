package com.smartcane.app.presentation.detection

import androidx.camera.core.ImageInfo
import androidx.camera.core.ImageProxy
import androidx.lifecycle.ViewModel
import com.smartcane.app.data.detection.DetectionRuntimeStatusStore
import com.smartcane.app.data.detection.ModelReadiness
import com.smartcane.app.data.detection.ObjectDetector
import com.smartcane.app.data.detection.VoiceAlertManager
import com.smartcane.app.data.detection.VoiceAlertStatus
import com.smartcane.app.domain.model.ObjectDetection
import com.smartcane.app.domain.model.BoundingBox
import com.smartcane.app.domain.model.DetectionResult
import com.smartcane.app.domain.model.ModuleState
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DetectionViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private lateinit var store: DetectionRuntimeStatusStore
    private val voiceManager = FakeVoiceAlertManager()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        store = DetectionRuntimeStatusStore()
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `denied camera permission is exposed as an error state`() {
        val viewModel = viewModel()
        viewModel.onPermissionResult(false)
        assertTrue(viewModel.uiState.value.permissionDenied)
        assertEquals(ModuleState.Error("Kamera izni verilmedi."), viewModel.uiState.value.cameraState)
        assertEquals(viewModel.uiState.value.cameraState, store.status.value.camera)
    }

    @Test
    fun `camera start stop state transitions are shared with home`() {
        val viewModel = viewModel()
        viewModel.onPermissionResult(true)
        viewModel.onCameraStartRequested()
        assertEquals(ModuleState.InProgress, viewModel.uiState.value.cameraState)
        viewModel.onCameraStarted()
        assertEquals(ModuleState.Active, store.status.value.camera)
        viewModel.onCameraStopped()
        assertEquals(ModuleState.Inactive, viewModel.uiState.value.cameraState)
        assertEquals(ModuleState.Inactive, store.status.value.camera)
        assertFalse(viewModel.uiState.value.permissionDenied)
    }

    @Test
    fun `camera analysis telemetry records real frame metadata without a model`() {
        val viewModel = viewModel()
        val imageInfo = mockk<ImageInfo>()
        val image = mockk<ImageProxy>()
        var timestampNanos = 900_000_000L
        every { imageInfo.timestamp } answers { timestampNanos }
        every { imageInfo.rotationDegrees } returns 90
        every { image.imageInfo } returns imageInfo
        every { image.width } returns 640
        every { image.height } returns 480

        viewModel.updateAnalysisTelemetry(image, nowNanos = 1_000_000_000L, uptimeMillis = 1_000L)
        timestampNanos = 1_900_000_000L
        viewModel.updateAnalysisTelemetry(image, nowNanos = 2_000_000_000L, uptimeMillis = 2_000L)

        val state = viewModel.uiState.value
        assertEquals(2L, state.analysisFrameCount)
        assertEquals(1f, state.analysisFps!!, 0.001f)
        assertEquals("640×480", state.analysisResolution)
        assertEquals(90, state.analysisRotationDegrees)
        assertEquals(100L, state.estimatedFrameAgeMillis)
        assertEquals(null, state.latestResult)
        assertEquals(null, state.inferenceTimeMillis)
    }

    @Test
    fun `stopping camera clears analysis telemetry`() {
        val viewModel = viewModel()
        val imageInfo = mockk<ImageInfo>()
        val image = mockk<ImageProxy>()
        every { imageInfo.timestamp } returns 900_000_000L
        every { imageInfo.rotationDegrees } returns 90
        every { image.imageInfo } returns imageInfo
        every { image.width } returns 640
        every { image.height } returns 480
        viewModel.updateAnalysisTelemetry(image, nowNanos = 1_000_000_000L, uptimeMillis = 1_000L)

        viewModel.onCameraStopped()

        assertEquals(0L, viewModel.uiState.value.analysisFrameCount)
        assertEquals(null, viewModel.uiState.value.analysisResolution)
        assertEquals(null, viewModel.uiState.value.estimatedFrameAgeMillis)
    }

    @Test
    fun `model missing remains unready and publishes no inference metrics`() {
        val viewModel = viewModel()
        assertEquals(ModuleState.NotImplemented(4), viewModel.uiState.value.aiState)
        assertEquals(ModelReadiness.Missing, viewModel.uiState.value.modelReadiness)
        assertFalse(detector.canInfer)
        assertEquals(null, viewModel.uiState.value.latestResult)
        assertEquals(null, viewModel.uiState.value.inferenceFps)
        assertEquals(null, viewModel.uiState.value.inferenceTimeMillis)
        assertEquals(null, viewModel.uiState.value.detectedObjectCount)
    }

    @Test
    fun `voice alert toggle state is exposed to accessible UI`() {
        val viewModel = viewModel()
        viewModel.onVoiceAlertsEnabledChanged(false)
        assertFalse(viewModel.uiState.value.voiceAlertsEnabled)
        assertFalse(voiceManager.enabled.value)
        viewModel.onVoiceAlertsEnabledChanged(true)
        assertTrue(viewModel.uiState.value.voiceAlertsEnabled)
        assertTrue(voiceManager.enabled.value)
    }


    @Test
    fun `actual model detections are forwarded to voice alerts`() {
        val viewModel = viewModel()
        val detection = ObjectDetection(2, .9f, BoundingBox(.1f, .1f, .5f, .5f), "sandalye")
        viewModel.onDetectionResult(DetectionResult(listOf(detection), 640, 480, 90, 18))
        assertEquals(listOf(detection), voiceManager.announced.single())
    }

    private val detector = object : ObjectDetector {
        override val canInfer: Boolean = false
        override suspend fun prepare(): ModelReadiness = ModelReadiness.Missing
        override fun detect(image: ImageProxy): DetectionResult? = null
    }

    private fun viewModel() = DetectionViewModel(detector, store, voiceManager)

    private class FakeVoiceAlertManager : VoiceAlertManager {
        private val mutableStatus = MutableStateFlow<VoiceAlertStatus>(VoiceAlertStatus.Ready)
        override val status: StateFlow<VoiceAlertStatus> = mutableStatus
        private val mutableEnabled = MutableStateFlow(true)
        override val enabled: StateFlow<Boolean> = mutableEnabled
        val announced = mutableListOf<List<ObjectDetection>>()
        override fun setEnabled(enabled: Boolean) { mutableEnabled.value = enabled }
        override fun onDetections(detections: List<ObjectDetection>) { announced += detections }
        override fun close() = Unit
    }
}
