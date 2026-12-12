package com.smartcane.app.presentation.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartcane.app.R
import com.smartcane.app.domain.model.ModuleState
import com.smartcane.app.domain.model.SessionStatus
import com.smartcane.app.domain.model.WalkSession
import com.smartcane.app.domain.model.WalkSessionState
import com.smartcane.app.presentation.components.LargeActionButton
import com.smartcane.app.presentation.components.toVisual
import com.smartcane.app.presentation.theme.SmartCaneTheme
import kotlinx.coroutines.delay

object HomeTestTags {
    const val START_WALK = "home_start_walk"
    const val STOP_WALK = "home_stop_walk"
    const val WALK_STATUS = "home_walk_status"
    const val PROTOTYPE_BANNER = "home_prototype_banner"
    const val DETECTION_SECTION = "home_detection_section"
    const val NAVIGATION_SECTION = "home_navigation_section"
    const val VOICE_SECTION = "home_voice_section"
}

data class HomeNavigation(
    val onOpenCane: () -> Unit,
    val onOpenCamera: () -> Unit,
    val onOpenAi: () -> Unit,
    val onOpenGps: () -> Unit,
    val onOpenHistory: () -> Unit,
    val onOpenSettings: () -> Unit,
    val onOpenEmergency: () -> Unit = {},
)

@Composable
fun HomeRoute(
    navigation: HomeNavigation,
    viewModel: HomeViewModel = hiltViewModel(),
    caneContent: @Composable () -> Unit = {},
    detectionContent: @Composable () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    HomeScreen(state = state, onAction = viewModel::onAction, navigation = navigation, caneContent = caneContent, detectionContent = detectionContent)
}

@Composable
fun HomeScreen(state: HomeUiState, onAction: (HomeAction) -> Unit, navigation: HomeNavigation, caneContent: @Composable () -> Unit = {}, detectionContent: @Composable () -> Unit = {}) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Header(state.cane)
        caneContent()
        Column(Modifier.fillMaxWidth().testTag(HomeTestTags.DETECTION_SECTION)) { detectionContent() }
        VoiceAssistantSection()
        if (state.errorMessage != null) {
            ErrorCard(state.errorMessage, onDismiss = { onAction(HomeAction.DismissError) })
        }
    }
}

@Composable
private fun VoiceAssistantSection() {
    Column(Modifier.fillMaxWidth().testTag(HomeTestTags.VOICE_SECTION), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeading(stringResource(R.string.home_voice_heading), "Uygulama açıkken Türkçe komutları dinler.")
        Text("Yardım için “Yardım et” deyin.", style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun Header(cane: ModuleState) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.padding(top = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)) {
                Icon(Icons.Filled.Star, contentDescription = stringResource(R.string.app_logo_description), tint = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(12.dp).size(30.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.greeting), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.semantics { heading() })
            }
        }
        StatePill(text = stringResource(R.string.connection_summary, cane.toVisual().text), icon = Icons.Filled.Info, modifier = Modifier.fillMaxWidth())
        Text(stringResource(R.string.home_compact_summary), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun PrototypeBanner() {
    Card(
        modifier = Modifier.fillMaxWidth().testTag(HomeTestTags.PROTOTYPE_BANNER).semantics(mergeDescendants = true) {},
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.7f)),
    ) {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
            Icon(Icons.Filled.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(26.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.prototype_banner_title), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                Text(stringResource(R.string.prototype_banner_body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun DeviceStatusCard(state: ModuleState, onClick: () -> Unit) {
    val visual = state.toVisual()
    val description = stringResource(R.string.device_accessibility, visual.text)
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {
            contentDescription = description
        },
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)),
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Filled.Build, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(30.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.device_heading), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
                    Text(stringResource(R.string.device_name), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            StatePill(text = visual.text, icon = visual.icon, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                DeviceMetric(stringResource(R.string.metric_ble), stringResource(R.string.waiting_data), Modifier.weight(1f))
                DeviceMetric(stringResource(R.string.metric_battery), stringResource(R.string.waiting_data), Modifier.weight(1f))
            }
            DeviceMetric(stringResource(R.string.metric_last_data), stringResource(R.string.no_data_yet), Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun DeviceMetric(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier
            .heightIn(min = 68.dp)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun SensorCard(title: String, detail: String, icon: ImageVector) {
    val waiting = stringResource(R.string.waiting_data)
    val description = "$title. $detail. $waiting"
    Card(
        modifier = Modifier.fillMaxWidth().heightIn(min = 88.dp).semantics(mergeDescendants = true) {
            contentDescription = description
        },
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)),
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(28.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Icon(Icons.Filled.Info, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(20.dp))
                Text(stringResource(R.string.waiting_data), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.tertiary)
            }
        }
    }
}

@Composable
private fun AiCard(camera: ModuleState, ai: ModuleState, onOpenDetection: () -> Unit, onOpenModel: () -> Unit) {
    val cameraStatus = camera.toVisual().text
    val aiStatus = ai.toVisual().text
    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)),
    ) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            SectionHeading(stringResource(R.string.ai_heading), stringResource(R.string.ai_summary))
            StateLine(stringResource(R.string.module_camera), cameraStatus, Icons.Filled.Face)
            StateLine(stringResource(R.string.object_detection), aiStatus, Icons.Filled.Star)
            StateLine(stringResource(R.string.model_name), stringResource(R.string.model_not_configured), Icons.Filled.Info)
            Button(
                onClick = onOpenDetection,
                modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary),
            ) {
                Icon(Icons.Filled.Face, contentDescription = null)
                Spacer(Modifier.width(10.dp))
                Text(stringResource(R.string.action_open_detection), style = MaterialTheme.typography.labelLarge)
            }
            TextButtonLine(text = stringResource(R.string.ai_details), onClick = onOpenModel)
        }
    }
}

@Composable
private fun StateLine(label: String, value: String, icon: ImageVector) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(22.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun TextButtonLine(text: String, onClick: () -> Unit) {
    androidx.compose.material3.TextButton(onClick = onClick, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.secondary)
    }
}

@Composable
private fun WalkSection(state: HomeUiState, onAction: (HomeAction) -> Unit) {
    val walkText = when (val walk = state.walk) {
        WalkSessionState.Idle -> stringResource(R.string.walk_idle)
        is WalkSessionState.Active -> stringResource(R.string.walk_active_prototype, rememberElapsed(walk.session.startTime))
    }
    val active = state.isWalkActive
    val walkDescription = stringResource(R.string.walk_accessibility, walkText)
    Card(
        modifier = Modifier.fillMaxWidth().testTag(HomeTestTags.WALK_STATUS).semantics {
            liveRegion = LiveRegionMode.Polite
            contentDescription = walkDescription
        },
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(30.dp))
            Column {
                Text(stringResource(R.string.module_walk), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                Text(walkText, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    LargeActionButton(
        text = stringResource(if (active) R.string.action_stop_walk else R.string.action_start_walk),
        icon = if (active) Icons.Filled.Close else Icons.Filled.PlayArrow,
        onClick = { onAction(if (active) HomeAction.StopWalk else HomeAction.StartWalk) },
        enabled = !state.isWalkActionInProgress,
        destructive = active,
        modifier = Modifier.then(if (active) Modifier.testTag(HomeTestTags.STOP_WALK) else Modifier.testTag(HomeTestTags.START_WALK)),
    )
}

@Composable
private fun ErrorCard(message: String, onDismiss: () -> Unit) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        modifier = Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Assertive },
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Filled.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error)
            Text(message, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onErrorContainer)
            androidx.compose.material3.TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.action_dismiss), color = MaterialTheme.colorScheme.onErrorContainer)
            }
        }
    }
}

@Composable
private fun SectionHeading(title: String, subtitle: String) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.semantics { heading() })
        Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun QuickAccessCard(title: String, detail: String, icon: ImageVector, onClick: () -> Unit, warning: Boolean = false) {
    val accent = if (warning) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary
    val description = stringResource(R.string.quick_access_accessibility, title, detail)
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = 88.dp).semantics(mergeDescendants = true) {
            contentDescription = description
        },
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Surface(shape = CircleShape, color = accent.copy(alpha = 0.14f)) {
                Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.padding(12.dp).size(24.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.Filled.Info, contentDescription = stringResource(R.string.action_opens_info), tint = MaterialTheme.colorScheme.outline, modifier = Modifier.size(22.dp))
        }
    }
}

@Composable
private fun StatePill(text: String, icon: ImageVector, modifier: Modifier = Modifier) {
    Surface(modifier = modifier, shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.14f)) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(18.dp))
            Text(text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.tertiary)
        }
    }
}

/** Dakika:saniye biçiminde geçen süre. Saniyede bir günceller (yalnızca ekran görünürken). */
@Composable
private fun rememberElapsed(startTime: Long): String {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(startTime) {
        while (true) { now = System.currentTimeMillis(); delay(1_000) }
    }
    val totalSec = ((now - startTime).coerceAtLeast(0)) / 1000
    return "%02d:%02d".format(totalSec / 60, totalSec % 60)
}

private val previewNav = HomeNavigation({}, {}, {}, {}, {}, {})

@Preview(showBackground = true, heightDp = 1400)
@Composable
private fun HomePreviewDark() = SmartCaneTheme(darkTheme = true) {
    HomeScreen(HomeUiState(cane = ModuleState.NotImplemented(2), camera = ModuleState.NotImplemented(3), ai = ModuleState.NotImplemented(4)), {}, previewNav)
}

@Preview(showBackground = true, heightDp = 1400)
@Composable
private fun HomePreviewLight() = SmartCaneTheme(darkTheme = false) {
    HomeScreen(HomeUiState(cane = ModuleState.NotImplemented(2)), {}, previewNav)
}


