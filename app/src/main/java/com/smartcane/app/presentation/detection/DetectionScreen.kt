package com.smartcane.app.presentation.detection

import android.graphics.Paint
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartcane.app.R
import com.smartcane.app.data.detection.ModelReadiness
import com.smartcane.app.data.detection.VoiceAlertStatus
import com.smartcane.app.domain.model.BoundingBox
import com.smartcane.app.domain.model.DetectionClass
import com.smartcane.app.domain.model.DetectionResult
import com.smartcane.app.domain.model.ModuleState
import com.smartcane.app.domain.model.PreviewCoordinateMapper
import com.smartcane.app.domain.model.PreviewRect
import kotlin.math.roundToInt
import java.util.Locale

@Composable
fun DetectionPanelRoute(
    viewModel: DetectionViewModel,
    preview: PreviewView,
    startCamera: () -> Unit,
    stopCamera: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    DetectionScreen(state, preview, startCamera, stopCamera, viewModel::onVoiceAlertsEnabledChanged)
}

@Composable
private fun DetectionScreen(
    state: DetectionUiState,
    previewView: PreviewView,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onVoiceAlertsChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(1.12f),
        ) {
            AndroidView(
                factory = { previewView },
                modifier = Modifier.fillMaxSize().clipToBounds().clip(RoundedCornerShape(24.dp)).background(Color.Black),
            )
            DetectionOverlay(state.latestResult, Modifier.fillMaxSize())
            if (state.cameraState != ModuleState.Active) {
                Column(
                    Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.84f), RoundedCornerShape(24.dp)).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(Icons.Filled.Face, contentDescription = null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(44.dp))
                    Spacer(Modifier.height(12.dp))
                    Text(cameraMessage(state), style = MaterialTheme.typography.titleMedium, color = Color.White)
                }
            }
        }

        StatusSummaryCard(state)
        DetectionResultsCard(state)
        VoiceAlertControls(state, onVoiceAlertsChanged)
        if (state.permissionDenied) {
            NoticeCard(stringResource(R.string.camera_permission_denied), error = true)
        }
        if (state.cameraState is ModuleState.Error && !state.permissionDenied) {
            NoticeCard((state.cameraState as ModuleState.Error).reason, error = true)
        }
        if (state.modelReadiness is ModelReadiness.Missing || state.modelReadiness is ModelReadiness.DecoderRequired || state.modelReadiness is ModelReadiness.LoadError) {
            NoticeCard(state.modelStatusText, error = false)
        }

        Button(
            onClick = if (state.cameraState == ModuleState.Active || state.cameraState == ModuleState.InProgress) onStop else onStart,
            modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp),
            shape = RoundedCornerShape(20.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (state.cameraState == ModuleState.Active || state.cameraState == ModuleState.InProgress) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                contentColor = if (state.cameraState == ModuleState.Active || state.cameraState == ModuleState.InProgress) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onPrimary,
            ),
        ) {
            val running = state.cameraState == ModuleState.Active || state.cameraState == ModuleState.InProgress
            Icon(if (running) Icons.Filled.Close else Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(28.dp))
            Spacer(Modifier.width(10.dp))
            Text(stringResource(if (running) R.string.camera_stop else R.string.camera_start), style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun StatusSummaryCard(state: DetectionUiState) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            DetectionStatusLine(stringResource(R.string.camera_connection_status), state.cameraState.toDisplayStatus(), Icons.Filled.Face)
            DetectionStatusLine(stringResource(R.string.model_status), state.modelStatusText, Icons.Filled.Info)
        }
    }
}

@Composable
private fun DetectionStatusLine(label: String, value: String, icon: androidx.compose.ui.graphics.vector.ImageVector) {
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(22.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun DetectionResultsCard(state: DetectionUiState) {
    Card(
        modifier = Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Algılanan nesneler", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
            val result = state.latestResult
            MetricLine("Tespit sayısı", state.detectedObjectCount?.toString() ?: "—")
            MetricLine("Model inference", state.inferenceTimeMillis?.let { "$it ms" } ?: "—")
            MetricLine("Inference hızı", state.inferenceFps?.let { String.format(Locale.forLanguageTag("tr-TR"), "%.1f FPS", it) } ?: "ölçülüyor")
            if (result == null || result.detections.isEmpty()) {
                Text("Güven eşiği üzerinde nesne algılanmadı.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                result.detections.forEach { detection ->
                    Text(
                        (detection.displayName ?: detection.detectionClass?.let { stringResource(it.toStringResource()) } ?: "Nesne") + " · " + (detection.confidence * 100).roundToInt() + "%",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}

@Composable
private fun VoiceAlertControls(state: DetectionUiState, onEnabledChanged: (Boolean) -> Unit) {
    Card(shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("Türkçe sesli uyarılar", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                    Text("Tespit edilen nesneleri seslendir", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(
                    checked = state.voiceAlertsEnabled,
                    onCheckedChange = onEnabledChanged,
                    modifier = Modifier.semantics { contentDescription = "Türkçe sesli uyarıları aç veya kapat" },
                )
            }
            val statusText = when (val status = state.voiceAlertStatus) {
                VoiceAlertStatus.Initializing -> "Türkçe ses motoru kontrol ediliyor."
                VoiceAlertStatus.Ready -> "Türkçe sesli uyarılar hazır."
                is VoiceAlertStatus.Unavailable -> status.reason
            }
            Text(statusText, style = MaterialTheme.typography.bodyMedium, color = if (state.voiceAlertStatus is VoiceAlertStatus.Unavailable) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun MetricLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun NoticeCard(text: String, error: Boolean) {
    val tint = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary
    Surface(shape = RoundedCornerShape(16.dp), color = tint.copy(alpha = 0.12f)) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(if (error) Icons.Filled.Warning else Icons.Filled.Info, contentDescription = null, tint = tint)
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}

@Composable
private fun DetectionOverlay(result: DetectionResult?, modifier: Modifier = Modifier) {
    if (result == null || result.detections.isEmpty()) return
    val color = MaterialTheme.colorScheme.primary
    val description = stringResource(R.string.detection_overlay_description, result.detections.size)
    Canvas(modifier.semantics { contentDescription = description }) {
        result.detections.forEach { detection ->
            val rect = PreviewCoordinateMapper.map(
                box = detection.box,
                sourceWidth = result.sourceWidth,
                sourceHeight = result.sourceHeight,
                rotationDegrees = result.rotationDegrees,
                viewWidth = size.width,
                viewHeight = size.height,
            )
            drawDetection(rect, color, detection.displayName ?: detection.detectionClass?.modelLabel ?: "Nesne", detection.confidence)
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawDetection(
    rect: PreviewRect,
    color: Color,
    label: String,
    confidence: Float,
) {
    val left = rect.left.coerceIn(0f, size.width)
    val top = rect.top.coerceIn(0f, size.height)
    val right = rect.right.coerceIn(0f, size.width)
    val bottom = rect.bottom.coerceIn(0f, size.height)
    if (right <= left || bottom <= top) return
    drawRect(color, topLeft = androidx.compose.ui.geometry.Offset(left, top), size = androidx.compose.ui.geometry.Size(right - left, bottom - top), style = Stroke(width = 3.dp.toPx()))
    val text = "$label ${(confidence * 100).roundToInt()}%"
    drawContext.canvas.nativeCanvas.drawText(
        text,
        left,
        (top - 8.dp.toPx()).coerceAtLeast(20.dp.toPx()),
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color.toArgb()
            textSize = 16.dp.toPx()
            style = Paint.Style.FILL
            setShadowLayer(4f, 0f, 1f, android.graphics.Color.BLACK)
        },
    )
}

private fun cameraMessage(state: DetectionUiState): String = when {
    state.permissionDenied -> "Kamera izni gerekli."
    state.cameraState is ModuleState.Error -> state.cameraState.reason
    state.cameraState == ModuleState.InProgress -> "Kamera başlatılıyor…"
    else -> "Canlı görüntüyü başlatmak için dokun."
}

@Composable
private fun ModuleState.toDisplayStatus(): String = when (this) {
    ModuleState.Active -> stringResource(R.string.camera_streaming)
    ModuleState.Inactive -> stringResource(R.string.camera_stopped)
    ModuleState.InProgress -> stringResource(R.string.camera_starting)
    is ModuleState.Error -> stringResource(R.string.camera_error)
    is ModuleState.NotImplemented -> stringResource(R.string.camera_not_started)
}

private fun DetectionClass.toStringResource(): Int = when (this) {
    DetectionClass.PERSON -> R.string.class_person
    DetectionClass.CAR -> R.string.class_car
    DetectionClass.BICYCLE -> R.string.class_bicycle
    DetectionClass.MOTORCYCLE -> R.string.class_motorcycle
    DetectionClass.BOLLARD -> R.string.class_bollard
    DetectionClass.TRASH_BIN -> R.string.class_trash_bin
    DetectionClass.POLE -> R.string.class_pole
}





