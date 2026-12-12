package com.smartcane.app.presentation.navigation

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import androidx.camera.view.PreviewView
import com.smartcane.app.domain.model.ModuleState
import com.smartcane.app.presentation.detection.DetectionViewModel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.smartcane.app.R
import com.smartcane.app.data.navigation.NavigationVoiceManager
import com.smartcane.app.presentation.ble.SmartCaneStatusCard
import com.smartcane.app.presentation.components.GlobalCaptionBar
import com.smartcane.app.presentation.components.NotYetAvailableScreen
import com.smartcane.app.presentation.detection.DetectionPanelRoute
import com.smartcane.app.presentation.home.HomeNavigation
import com.smartcane.app.presentation.home.HomeRoute

/** Uygulama rotaları. [stage]: ekranın geliştirileceği aşama. */
enum class Destination(val route: String, val stage: Int) {
    Home("home", 1),
    Map("map", 6),
    Cane("cane", 2),
    AiModel("ai_model", 4),
    History("history", 7),
    Settings("settings", 7),
    Voice("voice", 6),
    Emergency("emergency", 2),
}

private data class Tab(val destination: Destination, val label: Int, val icon: androidx.compose.ui.graphics.vector.ImageVector)

private val tabs = listOf(
    Tab(Destination.Home, R.string.tab_home, Icons.Filled.Home),
    Tab(Destination.Map, R.string.tab_map, Icons.Filled.LocationOn),
    Tab(Destination.History, R.string.tab_history, Icons.AutoMirrored.Filled.List),
    Tab(Destination.Settings, R.string.tab_settings, Icons.Filled.Settings),
)

@Composable
fun SmartCaneNavHost(
    audio: NavigationVoiceManager,
    detection: DetectionViewModel,
    preview: PreviewView,
    startCamera: () -> Unit,
    stopCamera: () -> Unit,
    microphone: StateFlow<String>,
    map: MapViewModel,
    connectCane: () -> Unit,
    onlineInitial: Boolean,
    setOnline: (Boolean) -> Unit,
    navController: NavHostController = rememberNavController(),
) {
    val caption = audio.captions.state.collectAsStateWithLifecycle().value
    val voice = audio.status.collectAsStateWithLifecycle().value
    val backStackEntry = navController.currentBackStackEntryAsState().value
    val currentRoute = backStackEntry?.destination?.route
    val back: () -> Unit = { navController.popBackStack() }
    fun go(d: Destination) = navController.navigate(d.route) { launchSingleTop = true }
    fun selectTab(d: Destination) {
        navController.navigate(d.route) {
            popUpTo(Destination.Home.route) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    LaunchedEffect(currentRoute) {
        audio.captions.showScreen(when (currentRoute) {
            Destination.Home.route -> "Ana sayfa. Kamera ve uygulama durumunu buradan takip edebilirsiniz."
            Destination.Map.route -> "Harita. Yer arayıp yaya rotası oluşturabilirsiniz."
            Destination.History.route -> "Geçmiş. Henüz algılama kaydı yok."
            Destination.Settings.route -> "Ayarlar. Altyazı ve seslendirme tercihlerini değiştirebilirsiniz."
            Destination.Cane.route -> "Akıllı baston bağlantısını buradan yönetebilirsiniz."
            Destination.AiModel.route -> "Modelin çalışma durumu Ana Sayfa’daki kamera bölümünde gösterilir."
            Destination.Voice.route -> "Uygulama açıkken Türkçe sesli komut verebilirsiniz."
            Destination.Emergency.route -> "Acil durum ekranı henüz kullanılamıyor."
            else -> ""
        })
    }

    Scaffold(
        bottomBar = {
            Column {
                MediaStatus(detection, microphone)
                GlobalCaptionBar(caption, voice, audio::replay)
                NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                    tabs.forEach { tab ->
                        NavigationBarItem(
                            selected = currentRoute == tab.destination.route,
                            onClick = { selectTab(tab.destination) },
                            icon = { Icon(tab.icon, contentDescription = null) },
                            label = { Text(stringResource(tab.label), maxLines = 1) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.primary,
                                selectedTextColor = MaterialTheme.colorScheme.primary,
                                indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            ),
                        )
                    }
                }
            }
        },
    ) { padding: PaddingValues ->
        NavHost(
            navController = navController,
            startDestination = Destination.Home.route,
            modifier = Modifier.padding(padding).consumeWindowInsets(padding),
        ) {
            composable(Destination.Home.route) {
                HomeRoute(
                    HomeNavigation(
                        onOpenCane = { go(Destination.Cane) },
                        onOpenCamera = {},
                        onOpenAi = { go(Destination.AiModel) },
                        onOpenGps = {},
                        onOpenHistory = { go(Destination.History) },
                        onOpenSettings = { go(Destination.Settings) },
                        onOpenEmergency = { go(Destination.Emergency) },
                    ),
                    caneContent = { SmartCaneStatusCard(connectCane) },
                    detectionContent = { DetectionPanelRoute(detection, preview, startCamera, stopCamera) },
                )
            }
            composable(Destination.Cane.route) {
                Column(Modifier.padding(20.dp)) { SmartCaneStatusCard(connectCane) }
            }
            placeholder(Destination.AiModel, R.string.module_ai, back)
            composable(Destination.Map.route) { MapScreen(map) }
            composable(Destination.History.route) { HistoryScreen() }
            composable(Destination.Settings.route) {
                val settings = audio.captions.state.collectAsStateWithLifecycle().value
                val speechStatus = audio.status.collectAsStateWithLifecycle().value
                var online by rememberSaveable { mutableStateOf(onlineInitial) }
                SettingsScreen(settings, speechStatus, audio::updatePreferences, audio::replay, online) {
                    online = it
                    setOnline(it)
                }
            }
            placeholder(Destination.Voice, R.string.quick_voice, back)
            placeholder(Destination.Emergency, R.string.quick_emergency, back)
        }
    }
}

@Composable
private fun MediaStatus(detection: DetectionViewModel, microphone: StateFlow<String>) {
    val cameraStates = remember(detection) { detection.uiState.map { it.cameraState }.distinctUntilChanged() }
    val camera = cameraStates.collectAsStateWithLifecycle(detection.uiState.value.cameraState).value
    val mic = microphone.collectAsStateWithLifecycle().value
    val label = when (camera) {
        ModuleState.Active -> "Arka kamera açık"
        ModuleState.InProgress -> "Arka kamera başlatılıyor"
        is ModuleState.Error -> "Arka kamera kullanılamıyor"
        else -> "Arka kamera kapalı"
    }
    Text(
        "$label · $mic",
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurface,
    )
}

private fun NavGraphBuilder.placeholder(d: Destination, titleRes: Int, onBack: () -> Unit) {
    composable(d.route) { NotYetAvailableScreen(stringResource(titleRes), d.stage, onBack) }
}
