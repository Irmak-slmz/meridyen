package com.smartcane.app.presentation.detection

import androidx.camera.core.ImageProxy
import com.smartcane.app.data.camera.SafeImageAnalyzer
import io.mockk.mockk
import io.mockk.verify
import org.junit.Assert.assertEquals
import org.junit.Test

class SafeImageAnalyzerTest {
    @Test
    fun `image proxy closes after successful analyzer callback`() {
        val image = mockk<ImageProxy>(relaxed = true)
        SafeImageAnalyzer(onFrame = {}, onError = {}).analyze(image)
        verify(exactly = 1) { image.close() }
    }

    @Test
    fun `image proxy closes and reports analyzer errors`() {
        val image = mockk<ImageProxy>(relaxed = true)
        var reported: Exception? = null
        val analyzer = SafeImageAnalyzer(
            onFrame = { error("frame failure") },
            onError = { reported = it },
        )
        analyzer.analyze(image)
        verify(exactly = 1) { image.close() }
        assertEquals("frame failure", reported?.message)
    }
}
