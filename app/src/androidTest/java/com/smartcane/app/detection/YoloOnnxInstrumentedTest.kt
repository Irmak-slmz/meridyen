package com.smartcane.app.detection

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.smartcane.app.data.detection.AndroidModelAssetSource
import com.smartcane.app.data.detection.ModelReadiness
import com.smartcane.app.data.detection.YoloDecoder
import com.smartcane.app.data.detection.YoloOnnxObjectDetector
import com.smartcane.app.data.detection.YoloPreprocessor
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class YoloOnnxInstrumentedTest {
    @Test
    fun bundledModelMatchesPythonOnRealPhoto() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val assets = instrumentation.context.assets
        val reference = JSONObject(assets.open("yolo/reference.json").bufferedReader().use { it.readText() })
        val bitmap = assets.open("yolo/reference_416.png").use(BitmapFactory::decodeStream)
        val detector = YoloOnnxObjectDetector(AndroidModelAssetSource(instrumentation.targetContext))
        try {
            assertEquals(ModelReadiness.Ready, detector.prepare())
            val input = YoloPreprocessor.fromBitmap(bitmap)
            detector.infer(input)
            val output = detector.infer(input)
            val anchors = reference.getJSONArray("anchors")
            for (n in 0 until anchors.length()) {
                val anchor = anchors.getJSONObject(n)
                for (c in 0 until 7) {
                    val expected = anchor.getJSONArray("v").getDouble(c).toFloat()
                    val actual = output[c * YoloDecoder.ANCHORS + anchor.getInt("i")]
                    assertEquals("anchor ${anchor.getInt("i")} channel $c", expected, actual, if (c < 4) 0.5f else 0.01f)
                }
            }
            val expected = reference.getJSONArray("detections")
            val actual = YoloDecoder.decode(output)
            assertEquals(expected.length(), actual.size)
            actual.forEachIndexed { n, detection ->
                val item = expected.getJSONObject(n)
                assertEquals(item.getInt("classId"), detection.classId)
                assertEquals(item.getDouble("score").toFloat(), detection.confidence, 0.01f)
                assertEquals(item.getJSONArray("box").getDouble(0).toFloat(), detection.box.left, 0.002f)
                assertEquals(item.getJSONArray("box").getDouble(3).toFloat(), detection.box.bottom, 0.002f)
            }

            // Sensörün yan verdiği kare, dönüş bilgisiyle aynı nesneleri üretmeli.
            for (rotation in listOf(90, 180, 270)) {
                val sideways = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, Matrix().apply { postRotate(-rotation.toFloat()) }, false)
                val rotated = YoloDecoder.decode(detector.infer(YoloPreprocessor.fromBitmap(sideways, rotation)))
                assertEquals("rotation $rotation", actual.map { it.classId }, rotated.map { it.classId })
                assertTrue(kotlin.math.abs(actual[0].box.left - rotated[0].box.left) < 0.01f)
            }
            val start = System.nanoTime()
            repeat(10) { detector.infer(input) }
            Log.i("YoloOnnxTest", "YOLO_ANDROID_OK meanInferenceMs=${(System.nanoTime() - start) / 10_000_000}")
            Unit
        } finally {
            detector.close()
        }
    }
}
