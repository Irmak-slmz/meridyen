package com.smartcane.app.data.detection

import androidx.camera.core.ImageProxy
import com.smartcane.app.domain.model.DetectionResult
import com.smartcane.app.domain.model.ModuleState
import java.nio.ByteBuffer
import java.nio.MappedByteBuffer
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

sealed interface ModelReadiness {
    data object Missing : ModelReadiness
    data object Ready : ModelReadiness
    data class DecoderRequired(val inputTensors: List<ModelTensorSpec>, val outputTensors: List<ModelTensorSpec>) : ModelReadiness
    data class LoadError(val message: String) : ModelReadiness
}

interface ModelAssetSource {
    /** Returns a read-only mapped model buffer, or null when the model asset is absent. */
    fun mapModel(): MappedByteBuffer?
}

/** Model-specific normalization is configured only after the trained input contract is known. */
interface FramePreprocessor {
    fun preprocess(image: ImageProxy, inputTensor: ModelTensorSpec): ByteBuffer
}

data class ModelTensorSpec(val name: String, val shape: List<Int>, val dataType: String, val quantizationScale: Float, val quantizationZeroPoint: Int)

interface DetectionOutputDecoder {
    fun decode(outputs: List<ModelTensorSpec>, frameWidth: Int, frameHeight: Int, rotationDegrees: Int): DetectionResult
}

interface ObjectDetector : AutoCloseable {
    val canInfer: Boolean
    suspend fun prepare(): ModelReadiness
    fun detect(image: ImageProxy): DetectionResult?
    override fun close() {}
}

/** Shared runtime state is observed by both HomeViewModel and DetectionViewModel. */
data class DetectionRuntimeStatus(
    val camera: ModuleState = ModuleState.NotImplemented(3),
    val ai: ModuleState = ModuleState.NotImplemented(4),
)

@Singleton
class DetectionRuntimeStatusStore @Inject constructor() {
    private val mutableStatus = MutableStateFlow(DetectionRuntimeStatus())
    val status: StateFlow<DetectionRuntimeStatus> = mutableStatus.asStateFlow()

    fun updateCamera(state: ModuleState) {
        mutableStatus.value = mutableStatus.value.copy(camera = state)
    }

    fun updateAi(state: ModuleState) {
        mutableStatus.value = mutableStatus.value.copy(ai = state)
    }
}

fun ModelReadiness.toModuleState(): ModuleState = when (this) {
    ModelReadiness.Ready -> ModuleState.Active
    ModelReadiness.Missing, is ModelReadiness.DecoderRequired -> ModuleState.NotImplemented(4)
    is ModelReadiness.LoadError -> ModuleState.Error(message)
}


