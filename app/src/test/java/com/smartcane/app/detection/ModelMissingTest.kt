package com.smartcane.app.detection

import com.smartcane.app.data.detection.AndroidModelAssetSource
import com.smartcane.app.data.detection.YoloDecoder
import com.smartcane.app.data.detection.YoloPreprocessor
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelMissingTest {
    @Test
    fun `android asset source points to the bundled model`() {
        assertTrue(File("src/main/assets", AndroidModelAssetSource.MODEL_ASSET).isFile)
    }

    @Test
    fun `decoder maps pixel boxes to verified labels and suppresses duplicates`() {
        val n = YoloDecoder.ANCHORS
        val raw = FloatArray(7 * n)
        // Kutular 0..1 yazılır, model pikseline çevrilir.
        fun anchor(i: Int, vararg values: Float) = values.forEachIndexed { channel, value ->
            raw[channel * n + i] = if (channel < 4) value * YoloPreprocessor.SIZE else value
        }
        anchor(10, .5f, .5f, .2f, .4f, .1f, .2f, .9f)
        anchor(11, .503f, .5f, .2f, .4f, .1f, .2f, .8f)
        anchor(20, .02f, .94f, .16f, .16f, .7f, .1f, .1f)
        anchor(30, .16f, .16f, .08f, .08f, .54f, .1f, .1f)

        val detections = YoloDecoder.decode(raw)

        assertEquals(listOf("sandalye", "çöp kutusu"), detections.map { it.displayName })
        assertTrue(detections.all { it.labelVerified && it.distanceMeters == null })
        assertEquals(0.4f, detections[0].box.left, 1e-4f)
        assertEquals(0.3f, detections[0].box.top, 1e-4f)
        assertEquals(0f, detections[1].box.left, 0f)
        assertEquals(1f, detections[1].box.bottom, 0.02f)
    }
}
