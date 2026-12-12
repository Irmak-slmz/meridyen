package com.smartcane.app.detection

import com.smartcane.app.domain.model.BoundingBox
import com.smartcane.app.domain.model.DetectionClass
import com.smartcane.app.domain.model.DetectionResult
import com.smartcane.app.domain.model.ObjectDetection
import com.smartcane.app.domain.model.PreviewCoordinateMapper
import com.smartcane.app.data.detection.DemoModelConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class DetectionDomainTest {
    @Test
    fun `all seven model ids use the documented class order`() {
        assertEquals(
            listOf("person", "car", "bicycle", "motorcycle", "bollard", "trash_bin", "pole"),
            DetectionClass.entries.sortedBy { it.id }.map { it.modelLabel },
        )
        DetectionClass.entries.forEach { assertEquals(it, DetectionClass.fromId(it.id)) }
        assertNull(DetectionClass.fromId(7))
        assertNull(DetectionClass.fromId(-1))
    }

    @Test
    fun `demo label IDs and names follow the supplied three class contract`() {
        assertEquals(
            listOf("trash_bin", "table", "chair"),
            DemoModelConfig.yolo.classLabels.ordered().map { it.modelName },
        )
        assertEquals(
            listOf("çöp kutusu", "masa", "sandalye"),
            DemoModelConfig.yolo.classLabels.ordered().map { it.spokenName },
        )
        assertEquals("models/meridyen_yolov8n.onnx", DemoModelConfig.yolo.assetPath)
        assertEquals(4_000L, DemoModelConfig.yolo.repeatCooldownMillis)
    }

    @Test
    fun `demo class ids may carry an explicit label without changing legacy mapping`() {
        val demo = ObjectDetection(0, 0.8f, BoundingBox(0f, 0f, 1f, 1f), displayName = "Çöp kutusu")
        assertEquals("Çöp kutusu", demo.displayName)
        assertEquals(DetectionClass.PERSON, demo.detectionClass) // legacy ID mapping itself remains untouched
    }

    @Test
    fun `bounding boxes reject out of range and inverted coordinates`() {
        assertThrows(IllegalArgumentException::class.java) { BoundingBox(-0.1f, 0f, 0.5f, 0.5f) }
        assertThrows(IllegalArgumentException::class.java) { BoundingBox(0.8f, 0f, 0.2f, 0.5f) }
        assertThrows(IllegalArgumentException::class.java) { BoundingBox(0f, 0f, Float.NaN, 0.5f) }
    }

    @Test
    fun `result validates class and confidence and maps a centered fill crop`() {
        val box = BoundingBox(0.25f, 0.25f, 0.75f, 0.75f)
        val detection = ObjectDetection(0, 0.92f, box)
        val result = DetectionResult(listOf(detection), 640, 480, 0, 42)
        assertEquals(DetectionClass.PERSON, result.detections.single().detectionClass)
        assertThrows(IllegalArgumentException::class.java) { ObjectDetection(8, 0.5f, box) }
        assertThrows(IllegalArgumentException::class.java) { ObjectDetection(1, 1.2f, box) }

        val mapped = PreviewCoordinateMapper.map(box, 640, 480, 0, 480f, 480f)
        assertEquals(80f, mapped.left, 0.01f)
        assertEquals(400f, mapped.right, 0.01f)
        assertEquals(120f, mapped.top, 0.01f)
        assertEquals(360f, mapped.bottom, 0.01f)
    }

    @Test
    fun `mapper swaps oriented dimensions on quarter turn`() {
        val mapped = PreviewCoordinateMapper.map(BoundingBox(0f, 0f, 1f, 1f), 640, 480, 90, 480f, 640f)
        assertEquals(0f, mapped.left, 0.01f)
        assertEquals(0f, mapped.top, 0.01f)
        assertEquals(480f, mapped.right, 0.01f)
        assertEquals(640f, mapped.bottom, 0.01f)
    }
}
