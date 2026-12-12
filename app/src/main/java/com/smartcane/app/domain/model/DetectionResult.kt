package com.smartcane.app.domain.model

data class ObjectDetection(
    val classId: Int,
    val confidence: Float,
    val box: BoundingBox,
    val displayName: String? = null,
    val labelVerified: Boolean = false,
    val trackId: String? = null,
    val distanceMeters: Float? = null,
) {
    init {
        require(classId >= 0 && (displayName?.isNotBlank() == true || DetectionClass.fromId(classId) != null)) { "Class id requires a model-specific label: $classId" }
        require(confidence.isFinite() && confidence in 0f..1f)
        require(!labelVerified || !displayName.isNullOrBlank())
        require(trackId == null || trackId.isNotBlank())
        require(distanceMeters == null || (distanceMeters.isFinite() && distanceMeters > 0f))
    }

    val detectionClass: DetectionClass? get() = DetectionClass.fromId(classId)
}

/** A result may only be published after an actual model inference and decoder run. */
data class DetectionResult(
    val detections: List<ObjectDetection>,
    val sourceWidth: Int,
    val sourceHeight: Int,
    val rotationDegrees: Int,
    val inferenceTimeMillis: Long,
) {
    init {
        require(sourceWidth > 0 && sourceHeight > 0)
        require(rotationDegrees in setOf(0, 90, 180, 270))
        require(inferenceTimeMillis >= 0)
    }

    val orientedWidth: Int get() = if (rotationDegrees % 180 == 0) sourceWidth else sourceHeight
    val orientedHeight: Int get() = if (rotationDegrees % 180 == 0) sourceHeight else sourceWidth
}

data class PreviewRect(val left: Float, val top: Float, val right: Float, val bottom: Float)

/** Maps upright normalized detections to a PreviewView using FILL_CENTER crop semantics. */
object PreviewCoordinateMapper {
    fun map(
        box: BoundingBox,
        sourceWidth: Int,
        sourceHeight: Int,
        rotationDegrees: Int,
        viewWidth: Float,
        viewHeight: Float,
    ): PreviewRect {
        require(sourceWidth > 0 && sourceHeight > 0 && viewWidth > 0f && viewHeight > 0f)
        require(rotationDegrees in setOf(0, 90, 180, 270))
        val imageWidth = if (rotationDegrees % 180 == 0) sourceWidth.toFloat() else sourceHeight.toFloat()
        val imageHeight = if (rotationDegrees % 180 == 0) sourceHeight.toFloat() else sourceWidth.toFloat()
        val scale = maxOf(viewWidth / imageWidth, viewHeight / imageHeight)
        val cropX = (imageWidth * scale - viewWidth) / 2f
        val cropY = (imageHeight * scale - viewHeight) / 2f
        return PreviewRect(
            left = box.left * imageWidth * scale - cropX,
            top = box.top * imageHeight * scale - cropY,
            right = box.right * imageWidth * scale - cropX,
            bottom = box.bottom * imageHeight * scale - cropY,
        )
    }
}
