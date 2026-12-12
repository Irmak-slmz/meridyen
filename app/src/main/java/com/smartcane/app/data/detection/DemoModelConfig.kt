package com.smartcane.app.data.detection

/** Model-family labels are isolated from the eventual seven-class SmartCane model. */
data class DetectionLabel(val id: Int, val modelName: String, val spokenName: String)

class ClassLabels(labels: List<DetectionLabel>) {
    private val byId = labels.associateBy(DetectionLabel::id)
    init {
        require(byId.size == labels.size) { "Detection label IDs must be unique." }
        require(labels.all { it.id >= 0 && it.modelName.isNotBlank() && it.spokenName.isNotBlank() })
    }
    operator fun get(id: Int): DetectionLabel? = byId[id]
    fun ordered(): List<DetectionLabel> = byId.values.sortedBy(DetectionLabel::id)
}

data class YoloModelConfig(
    val assetPath: String,
    val confidenceThreshold: Float,
    val iouThreshold: Float,
    val repeatCooldownMillis: Long,
    val classLabels: ClassLabels,
) {
    init {
        require(confidenceThreshold in 0f..1f)
        require(iouThreshold in 0f..1f)
        require(repeatCooldownMillis >= 0L)
    }
}

object DemoModelConfig {
    const val MODEL_ASSET = "models/meridyen_yolov8n.onnx"

    val yolo: YoloModelConfig = YoloModelConfig(
        assetPath = MODEL_ASSET,
        confidenceThreshold = 0.55f,
        iouThreshold = 0.45f,
        repeatCooldownMillis = 4_000L,
        classLabels = ClassLabels(
            listOf(
                DetectionLabel(0, "trash_bin", "çöp kutusu"),
                DetectionLabel(1, "table", "masa"),
                DetectionLabel(2, "chair", "sandalye"),
            ),
        ),
    )
}
