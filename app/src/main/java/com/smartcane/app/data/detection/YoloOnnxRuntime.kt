package com.smartcane.app.data.detection

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.util.Log
import androidx.camera.core.ImageProxy
import com.smartcane.app.domain.model.BoundingBox
import com.smartcane.app.domain.model.DetectionResult
import com.smartcane.app.domain.model.ObjectDetection
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * YOLOv8n girişi: 416x416 RGB, NCHW, 0..1.
 * Eğitim görüntüleri kareye esnetildiği için kare de letterbox yerine esnetilir; kutular
 * normalize kaldığından doğrudan dik kameraya eşlenir.
 */
object YoloPreprocessor {
    const val SIZE = 416
    private const val PLANE = SIZE * SIZE

    /** [rotationDegrees] uygulanmış ve kareye esnetilmiş girişi üretir. */
    fun fromBitmap(bitmap: Bitmap, rotationDegrees: Int = 0): FloatArray {
        require(rotationDegrees in setOf(0, 90, 180, 270))
        val upright = if (rotationDegrees == 0 && bitmap.width == SIZE && bitmap.height == SIZE) bitmap
        else Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888).also { target ->
            val matrix = Matrix().apply {
                postScale(SIZE.toFloat() / bitmap.width, SIZE.toFloat() / bitmap.height)
                postRotate(rotationDegrees.toFloat(), SIZE / 2f, SIZE / 2f)
            }
            Canvas(target).drawBitmap(bitmap, matrix, Paint(Paint.FILTER_BITMAP_FLAG))
        }
        val pixels = IntArray(PLANE)
        upright.getPixels(pixels, 0, SIZE, 0, 0, SIZE, SIZE)
        if (upright !== bitmap) upright.recycle()
        val out = FloatArray(3 * PLANE)
        for (i in pixels.indices) {
            val color = pixels[i]
            out[i] = ((color shr 16) and 0xff) / 255f
            out[PLANE + i] = ((color shr 8) and 0xff) / 255f
            out[2 * PLANE + i] = (color and 0xff) / 255f
        }
        return out
    }
}

/** YOLOv8 çıktısı [1, 4 + sınıf, 3549]: piksel cxcywh ve sigmoid uygulanmış sınıf puanları. */
object YoloDecoder {
    const val ANCHORS = 3549 // 52² + 26² + 13²

    fun decode(raw: FloatArray, config: YoloModelConfig = DemoModelConfig.yolo): List<ObjectDetection> {
        val labels = config.classLabels.ordered()
        require(raw.size == (4 + labels.size) * ANCHORS) { "Beklenmeyen YOLO çıktısı: ${raw.size}" }
        val candidates = ArrayList<DetectionCandidate>()
        for (i in 0 until ANCHORS) {
            var classIndex = 0
            var score = 0f
            for (c in labels.indices) {
                val value = raw[(4 + c) * ANCHORS + i]
                if (value > score) { score = value; classIndex = c }
            }
            if (score < config.confidenceThreshold) continue
            val centerX = raw[i]
            val centerY = raw[ANCHORS + i]
            val halfWidth = raw[2 * ANCHORS + i] / 2f
            val halfHeight = raw[3 * ANCHORS + i] / 2f
            fun normalized(pixel: Float) = (pixel / YoloPreprocessor.SIZE).coerceIn(0f, 1f)
            val left = normalized(centerX - halfWidth)
            val top = normalized(centerY - halfHeight)
            val right = normalized(centerX + halfWidth)
            val bottom = normalized(centerY + halfHeight)
            if (left < right && top < bottom) {
                candidates += DetectionCandidate(labels[classIndex].id, score.coerceAtMost(1f), BoundingBox(left, top, right, bottom))
            }
        }
        return NonMaximumSuppression.apply(candidates, config.iouThreshold).map {
            // Etiket sırası eğitim veri kümesinin data.yaml dosyasından doğrulandı.
            ObjectDetection(it.classId, it.confidence, it.box, config.classLabels[it.classId]!!.spokenName, labelVerified = true)
        }
    }
}

@Singleton
class YoloOnnxObjectDetector @Inject constructor(private val modelAssetSource: ModelAssetSource) : ObjectDetector {
    private val environment: OrtEnvironment = OrtEnvironment.getEnvironment()
    private val inputShape = longArrayOf(1, 3, YoloPreprocessor.SIZE.toLong(), YoloPreprocessor.SIZE.toLong())
    private val outputShape = longArrayOf(1, 4L + DemoModelConfig.yolo.classLabels.ordered().size, YoloDecoder.ANCHORS.toLong())
    private val reusableInput = ByteBuffer.allocateDirect(3 * YoloPreprocessor.SIZE * YoloPreprocessor.SIZE * 4)
        .order(ByteOrder.nativeOrder()).asFloatBuffer()
    @Volatile private var session: OrtSession? = null
    @Volatile private var readiness: ModelReadiness? = null
    @Volatile var lastInferenceMillis: Long = 0L
        private set
    override val canInfer: Boolean get() = session != null

    override suspend fun prepare(): ModelReadiness = withContext(Dispatchers.IO) {
        synchronized(this@YoloOnnxObjectDetector) {
            readiness?.let { return@synchronized it }
            val model = try { modelAssetSource.mapModel() } catch (e: Exception) {
                return@synchronized ModelReadiness.LoadError(e.message ?: "ONNX model dosyası okunamadı.")
            } ?: return@synchronized ModelReadiness.Missing
            try {
                val options = OrtSession.SessionOptions().apply {
                    // Redmi Note 11 Pro'da XNNPACK, varsayılan CPU yolundan yaklaşık 2,5 kat hızlı ölçüldü.
                    val accelerated = runCatching {
                        addXnnpack(mapOf("intra_op_num_threads" to "$INFERENCE_THREADS"))
                    }.isSuccess
                    setIntraOpNumThreads(if (accelerated) 1 else INFERENCE_THREADS)
                    setInterOpNumThreads(1)
                    // Kareler arasında iş parçacıkları boşta dönüp pil tüketmesin.
                    addConfigEntry("session.intra_op.allow_spinning", "0")
                }
                val opened = environment.createSession(model, options)
                try {
                    val input = opened.inputInfo[INPUT]?.info as? TensorInfo
                    val output = opened.outputInfo[OUTPUT]?.info as? TensorInfo
                    require(input?.shape.contentEquals(inputShape)) { "Beklenmeyen ONNX girişi: ${input?.shape.contentToString()}" }
                    require(output?.shape.contentEquals(outputShape)) { "Beklenmeyen ONNX çıkışı: ${output?.shape.contentToString()}" }
                } catch (e: Exception) {
                    opened.close()
                    throw e
                }
                session = opened
                ModelReadiness.Ready
            } catch (e: Exception) {
                ModelReadiness.LoadError(e.message ?: "ONNX Runtime modeli başlatamadı.")
            }.also { readiness = it }
        }
    }

    /** Canlı kareler ve cihaz üzerindeki referans testi aynı yolu kullanır. */
    @Synchronized
    fun infer(input: FloatArray): FloatArray {
        require(input.size == reusableInput.capacity())
        val current = checkNotNull(session) { "ONNX oturumu hazır değil." }
        reusableInput.clear()
        reusableInput.put(input)
        reusableInput.rewind()
        val start = System.nanoTime()
        return OnnxTensor.createTensor(environment, reusableInput, inputShape).use { tensor ->
            current.run(mapOf(INPUT to tensor)).use { result ->
                val buffer = (result.get(OUTPUT).get() as OnnxTensor).floatBuffer
                FloatArray(buffer.remaining()).also(buffer::get)
            }
        }.also { lastInferenceMillis = (System.nanoTime() - start) / 1_000_000L }
    }

    override fun detect(image: ImageProxy): DetectionResult? {
        if (!canInfer) return null
        val rotation = image.imageInfo.rotationDegrees
        val frame = image.toBitmap()
        val input = YoloPreprocessor.fromBitmap(frame, rotation)
        frame.recycle()
        val quarterTurn = rotation % 180 != 0
        val detections = YoloDecoder.decode(infer(input))
        if (Log.isLoggable(TAG, Log.DEBUG)) {
            Log.d(TAG, "inferenceMs=$lastInferenceMillis " + detections.joinToString { "${it.displayName}:${it.confidence}" })
        }
        return DetectionResult(
            detections = detections,
            sourceWidth = if (quarterTurn) image.height else image.width,
            sourceHeight = if (quarterTurn) image.width else image.height,
            rotationDegrees = 0,
            inferenceTimeMillis = lastInferenceMillis,
        )
    }

    override fun close() {
        synchronized(this) {
            session?.close()
            session = null
            readiness = null
        }
    }

    private companion object {
        const val TAG = "MeridyenYolo"
        const val INPUT = "images"
        const val OUTPUT = "output0"
        const val INFERENCE_THREADS = 4
    }
}
