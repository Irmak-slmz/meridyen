package com.smartcane.app.data.camera

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.Surface
import android.view.View
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/** Owns one lifecycle-bound CameraX preview and analyzer session. */
class CameraXSession(
    context: Context,
    lifecycleOwner: LifecycleOwner,
    private val previewView: PreviewView,
    private val onFrame: (ImageProxy) -> Unit,
    private val onRunning: () -> Unit,
    private val onError: (String) -> Unit,
) : AutoCloseable {
    private val appContext = context.applicationContext
    private val mainExecutor = ContextCompat.getMainExecutor(appContext)
    private val analysisExecutor: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "smartcane-image-analysis").apply { priority = Thread.NORM_PRIORITY - 1 }
    }
    private val closed = AtomicBoolean(false)
    private val firstFrameReceived = AtomicBoolean(false)
    private val frameTimeoutHandler = Handler(Looper.getMainLooper())
    private val frameTimeout = Runnable {
        if (firstFrameReceived.compareAndSet(false, true) && !closed.get()) {
            onError("Kamera bağlandı ancak görüntü karesi alınamadı.")
            close()
        }
    }
    private val lastAnalysisNanos = AtomicLong(0L)
    private var provider: ProcessCameraProvider? = null
    private var previewUseCase: Preview? = null
    private var analysisUseCase: ImageAnalysis? = null
    private val previewAttachment = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(view: View) {
            view.display?.rotation?.let { rotation ->
                previewUseCase?.targetRotation = rotation
                analysisUseCase?.targetRotation = rotation
            }
            previewUseCase?.setSurfaceProvider(previewView.surfaceProvider)
        }

        override fun onViewDetachedFromWindow(view: View) {
            previewUseCase?.setSurfaceProvider(null)
        }
    }

    init {
        previewView.addOnAttachStateChangeListener(previewAttachment)
        val providerFuture = ProcessCameraProvider.getInstance(appContext)
        providerFuture.addListener({
            if (closed.get()) return@addListener
            try {
                val cameraProvider = providerFuture.get()
                provider = cameraProvider
                val rotation = previewView.display?.rotation ?: Surface.ROTATION_0
                val preview = Preview.Builder().setTargetRotation(rotation).build().also {
                    if (previewView.isAttachedToWindow) it.setSurfaceProvider(previewView.surfaceProvider)
                }
                val analysis = ImageAnalysis.Builder()
                    .setTargetRotation(rotation)
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
                    .build()
                previewUseCase = preview
                analysisUseCase = analysis
                analysis.setAnalyzer(analysisExecutor, SafeImageAnalyzer(
                    onFrame = { image ->
                        val now = System.nanoTime()
                        val previous = lastAnalysisNanos.get()
                        if (!closed.get() && now - previous >= MIN_FRAME_INTERVAL_NANOS) {
                            lastAnalysisNanos.set(now)
                            if (firstFrameReceived.compareAndSet(false, true)) {
                                frameTimeoutHandler.removeCallbacks(frameTimeout)
                                mainExecutor.execute { if (!closed.get()) onRunning() }
                            }
                            onFrame(image)
                        }
                    },
                    onError = { error ->
                        mainExecutor.execute {
                            if (!closed.get()) onError(error.message ?: "Görüntü analiz edilemedi.")
                        }
                    },
                ))
                cameraProvider.bindToLifecycle(
                    lifecycleOwner,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    analysis,
                )
                if (!closed.get()) frameTimeoutHandler.postDelayed(frameTimeout, FRAME_TIMEOUT_MILLIS)
            } catch (error: Exception) {
                if (!closed.get()) onError(error.message ?: "Arka kamera başlatılamadı.")
                close()
            }
        }, mainExecutor)
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        frameTimeoutHandler.removeCallbacks(frameTimeout)
        previewView.removeOnAttachStateChangeListener(previewAttachment)
        analysisUseCase?.clearAnalyzer()
        val bound = listOfNotNull(previewUseCase, analysisUseCase).toTypedArray()
        if (bound.isNotEmpty()) provider?.unbind(*bound)
        analysisExecutor.shutdown()
    }

    private companion object {
        const val MIN_FRAME_INTERVAL_NANOS = 400_000_000L // en çok 2,5 analiz/sn: yürüyüşe yeter, pili korur
        const val FRAME_TIMEOUT_MILLIS = 8_000L
    }
}

/** Guarantees CameraX can recycle each frame after success or failure. */
class SafeImageAnalyzer(
    private val onFrame: (ImageProxy) -> Unit,
    private val onError: (Exception) -> Unit,
) : ImageAnalysis.Analyzer {
    override fun analyze(image: ImageProxy) {
        try {
            onFrame(image)
        } catch (error: Exception) {
            onError(error)
        } finally {
            image.close()
        }
    }
}
