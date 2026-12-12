package com.smartcane.app.detection

import com.smartcane.app.data.detection.DemoModelConfig
import com.smartcane.app.data.detection.DetectionAnnouncementPolicy
import com.smartcane.app.data.detection.DetectionCandidate
import com.smartcane.app.data.detection.NonMaximumSuppression
import com.smartcane.app.domain.model.BoundingBox
import com.smartcane.app.domain.model.ObjectDetection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DemoDetectionPipelineTest {
    @Test
    fun `confidence below configured threshold is not spoken`() {
        val policy = DetectionAnnouncementPolicy()
        val lowConfidence = detection(0, 0.54f, "Çöp kutusu")
        assertNull(policy.messageFor(listOf(lowConfidence), nowMillis = 1_000L))
    }

    @Test
    fun `same class is suppressed until configured cooldown elapses`() {
        val policy = DetectionAnnouncementPolicy()
        val chair = detection(2, 0.91f, "Sandalye")
        assertEquals("Önünüzde Sandalye var.", policy.messageFor(listOf(chair), 1_000L))
        assertNull(policy.messageFor(listOf(chair), 3_000L))
        assertEquals("Önünüzde Sandalye var.", policy.messageFor(listOf(chair), 5_000L))
    }

    @Test
    fun `different objects are grouped into one concise alert`() {
        val policy = DetectionAnnouncementPolicy()
        assertEquals(
            "Önünüzde Masa ve Sandalye var.",
            policy.messageFor(listOf(detection(1, .9f, "Masa"), detection(2, .8f, "Sandalye")), 10_000L),
        )
    }

    @Test
    fun `nms keeps strongest overlapping box but retains different class`() {
        val box = BoundingBox(.1f, .1f, .7f, .7f)
        val overlap = BoundingBox(.12f, .12f, .68f, .68f)
        val output = NonMaximumSuppression.apply(
            listOf(
                DetectionCandidate(0, .8f, box),
                DetectionCandidate(0, .95f, overlap),
                DetectionCandidate(1, .7f, box),
            ),
            DemoModelConfig.yolo.iouThreshold,
        )
        assertEquals(2, output.size)
        assertEquals(.95f, output.first().confidence, .001f)
        assertEquals(1, output.last().classId)
    }

    private fun detection(id: Int, confidence: Float, name: String) =
        ObjectDetection(id, confidence, BoundingBox(.1f, .1f, .7f, .7f), displayName = name)
}
