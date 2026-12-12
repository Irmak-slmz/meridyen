package com.smartcane.app.presentation.components

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.smartcane.app.data.caption.CaptionState
import com.smartcane.app.data.detection.VoiceAlertStatus

@Composable
fun GlobalCaptionBar(state: CaptionState, voice: VoiceAlertStatus, onReplay: () -> Unit) {
    if (!state.preferences.visible) return
    val caption = state.current ?: return
    val text = caption.text(state.preferences.detailed)
    val urgent = caption.urgent
    val scheme = MaterialTheme.colorScheme
    Surface(
        color = if (urgent) scheme.errorContainer else scheme.surface,
        contentColor = if (urgent) scheme.onErrorContainer else scheme.onSurface,
        tonalElevation = 3.dp,
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            val scroll = rememberScrollState()
            LaunchedEffect(text) { scroll.scrollTo(0) }
            Text(
                text,
                modifier = Modifier.weight(1f).heightIn(max = 128.dp)
                    .verticalScroll(scroll).padding(vertical = 10.dp)
                    .semantics {
                        if (state.touchExploration && state.description != null) {
                            liveRegion = if (urgent) LiveRegionMode.Assertive else LiveRegionMode.Polite
                        }
                    },
                style = MaterialTheme.typography.bodyLarge,
            )
            IconButton(onClick = onReplay, enabled = voice == VoiceAlertStatus.Ready) {
                Icon(Icons.Filled.PlayArrow, contentDescription = "Açıklamayı tekrar dinle")
            }
        }
    }
}
