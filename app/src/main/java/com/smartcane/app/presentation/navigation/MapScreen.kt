package com.smartcane.app.presentation.navigation

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.contentDescription
import kotlinx.coroutines.delay
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartcane.app.data.detection.VoiceAlertStatus
import com.smartcane.app.domain.model.SavedRoute
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun MapScreen(viewModel: MapViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val audio by viewModel.audioStatus.collectAsStateWithLifecycle()
    val captions by viewModel.captions.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var resumed by remember(lifecycle) { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    val trackingByUser = state.trackingActive
    var packagesVisible by remember { mutableStateOf(false) }
    var commandsVisible by remember { mutableStateOf(false) }
    var edit by remember { mutableStateOf<SavedRoute?>(null) }
    var delete by remember { mutableStateOf<SavedRoute?>(null) }

    val location = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        val granted = it.values.any { granted -> granted }
        viewModel.setTracking(granted)
        if (!granted) viewModel.status("Konum izni verilmedi. Harita ve yer arama kullanılabilir.")
    }
    val zip = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(viewModel::import) }

    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, _ ->
            resumed = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(resumed, state.city != null) {
        if (resumed && state.city != null) {
            while (true) {
                viewModel.checkUpdates(quiet = true)
                delay(15 * 60 * 1000L)
            }
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Harita", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.semantics { heading() })
        Text(state.status, Modifier.semantics {
            val visibleCaption = captions.current?.text(captions.preferences.detailed)
                ?.takeIf { captions.preferences.visible }
            if (visibleCaption != state.status) liveRegion = LiveRegionMode.Polite
        })
        if (audio is VoiceAlertStatus.Unavailable) Text((audio as VoiceAlertStatus.Unavailable).reason)
        val city = state.city
        if (city != null) {
            Text("${city.manifest.cityName} · v${city.manifest.packVersion}", style = MaterialTheme.typography.titleMedium)
            CityDrawing(state)
            Text(city.manifest.mapAttribution, style = MaterialTheme.typography.bodySmall)
            val fix = state.position
            Text(when {
                fix != null && fix.accuracy.isFinite() -> "GPS doğruluğu: yaklaşık ${fix.accuracy.roundToInt()} m"
                trackingByUser -> "GPS konumu bekleniyor."
                else -> "Konum takibi kapalı."
            })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    if (trackingByUser) viewModel.setTracking(false) else location.launch(arrayOf(
                        Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                    Text(if (trackingByUser) "Konumu durdur" else "Konumu aç")
                }
                OutlinedButton(onClick = viewModel::toggleVoice, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                    Text(if (state.voicesEnabled) "Sesi durdur" else "Sesi aç")
                }
            }
            OutlinedTextField(state.query, viewModel::query, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Hedef ara") })
            val places = if (state.query.isBlank() && state.results.isEmpty()) {
                city.points.asSequence().filter { it.historical }.take(12).map { it.place }.toList()
            } else state.results
            if (places.isNotEmpty()) Text("Yerler", modifier = Modifier.semantics { heading() })
            places.forEach { place ->
                OutlinedButton(onClick = { viewModel.select(place) }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(place.name) }
            }
            state.target?.let { Text("Hedef: ${it.name}", style = MaterialTheme.typography.titleMedium) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Switch(checked = state.avoidSteps, onCheckedChange = viewModel::avoidSteps,
                    modifier = Modifier.semantics { contentDescription = "Merdivenden kaçın" })
                Text("Merdivenden kaçın")
            }
            Button(onClick = { viewModel.start() }, enabled = state.target != null, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Rotayı başlat") }
            state.route?.let { route ->
                Text("Rota uzunluğu: ${route.totalDistanceM.roundToInt()} m")
                route.steps.forEachIndexed { i, step ->
                    Text("${i + 1}. ${step.streetName.ifBlank { "Yaya yolu" }} · ${step.distanceM.roundToInt()} m")
                }
                Button(onClick = { viewModel.stop() }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Navigasyonu durdur") }
            }
            OutlinedButton(onClick = viewModel::nameRoute, enabled = state.target != null, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Yeni rota kaydet") }
            OutlinedButton(onClick = viewModel::showSaved, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Kayıtlı rotalar") }
            OutlinedButton(onClick = viewModel::readSavedRoutes, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Kayıtlı rotaları sesli oku") }
            if (state.savedVisible) {
                if (state.saved.isEmpty()) Text("Henüz kayıtlı rota yok.")
                state.saved.forEach { route ->
                    Text(route.routeName, style = MaterialTheme.typography.titleMedium)
                    Text(route.destinationName)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { viewModel.startSaved(route) }) { Text("Başlat") }
                        OutlinedButton(onClick = { edit = route }) { Text("Düzenle") }
                        OutlinedButton(onClick = { delete = route }) { Text("Sil") }
                    }
                }
            }
            OutlinedButton(onClick = { commandsVisible = !commandsVisible }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Yazılı komut") }
            if (commandsVisible) {
                var command by remember { mutableStateOf("") }
                OutlinedTextField(command, { command = it }, Modifier.fillMaxWidth(), label = { Text("Komutu yaz") }, singleLine = true)
                OutlinedButton(onClick = { viewModel.command(command) }, enabled = command.isNotBlank(), modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Komutu çalıştır") }
            }
        }
        OutlinedButton(onClick = { packagesVisible = !packagesVisible }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Şehir paketleri") }
        if (packagesVisible) {
            var source by remember { mutableStateOf(viewModel.updateSource()) }
            OutlinedTextField(source, { source = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("HTTPS güncelleme manifesti") })
            OutlinedButton(onClick = { viewModel.checkUpdates(source) }, enabled = source.isNotBlank()) { Text("Güncellemeyi kontrol et") }
            OutlinedButton(onClick = { zip.launch(arrayOf("application/zip", "application/octet-stream")) }) { Text("ZIP ekle") }
            state.packages.forEach { pack ->
                Text("${pack.cityName} · v${pack.packVersion}")
                if (pack.packId == state.city?.manifest?.packId) {
                    val bounds = state.city?.coverageBounds
                    Text(if (bounds == null) "Etkin paket" else "Paket kapsamı: ${bounds[0]}, ${bounds[1]} – ${bounds[2]}, ${bounds[3]}")
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { viewModel.activate(pack.packId) }) { Text("Etkinleştir") }
                        if (pack.packId != "erzurum_sehir_merkezi_v4") OutlinedButton(onClick = { viewModel.deletePack(pack.packId) }) { Text("Paketi sil") }
                    }
                }
            }
        }
    }

    if (state.naming) RouteNameDialog("", null, state.avoidSteps, viewModel::cancelNaming) { name, _, _ -> viewModel.save(name) }
    edit?.let { route ->
        RouteNameDialog(route.routeName, route.isFavorite, route.avoidSteps, { edit = null }) { name, favorite, avoid ->
            viewModel.saveRecord(route.copy(routeName = name, isFavorite = favorite, avoidSteps = avoid))
            edit = null
        }
    }
    delete?.let { saved ->
        AlertDialog(onDismissRequest = { delete = null }, title = { Text("Rota silinsin mi?") }, text = { Text(saved.routeName) },
            confirmButton = { Button(onClick = { viewModel.deleteSaved(saved.id); delete = null }) { Text("Sil") } },
            dismissButton = { OutlinedButton(onClick = { delete = null }) { Text("Vazgeç") } })
    }
}

@Composable
private fun CityDrawing(state: MapState) {
    val city = state.city ?: return
    val index by produceState<RoadIndex?>(null, city) {
        value = withContext(Dispatchers.Default) { RoadIndex(city).build() }
    }
    var viewport by remember(city) {
        val (south, west, north, east) = city.viewBounds
        mutableStateOf(MapViewport(MapCoordinate((south + north) / 2, (west + east) / 2)))
    }
    index?.let { OfflineMapCanvas(city, it, viewport, { viewport = it }, state.position, state.target, state.route) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { viewport = viewport.copy(zoom = (viewport.zoom * 1.5).coerceAtMost(80.0)) }) { Text("Yakınlaştır") }
        OutlinedButton(onClick = { viewport = viewport.copy(zoom = (viewport.zoom / 1.5).coerceAtLeast(.5)) }) { Text("Uzaklaştır") }
    }
    OutlinedButton(onClick = {
        state.position?.let { viewport = viewport.move(MapCoordinate(it.latitude, it.longitude)) }
    }, enabled = state.position != null) { Text("Konumuma dön") }
}

@Composable
private fun RouteNameDialog(
    initial: String,
    favorite: Boolean?,
    avoidSteps: Boolean,
    close: () -> Unit,
    save: (String, Boolean, Boolean) -> Unit,
) {
    var value by remember(initial) { mutableStateOf(initial) }
    var starred by remember(favorite) { mutableStateOf(favorite ?: false) }
    var stairs by remember(avoidSteps) { mutableStateOf(avoidSteps) }
    AlertDialog(onDismissRequest = close, title = { Text("Rota adı") }, text = {
        Column {
            OutlinedTextField(value, { value = it }, singleLine = true, label = { Text("Ad") })
            if (favorite != null) {
                Row { Switch(starred, { starred = it }); Text("Favori") }
                Row { Switch(stairs, { stairs = it }); Text("Merdivenden kaçın") }
            }
        }
    }, confirmButton = { Button(onClick = { save(value, starred, stairs) }, enabled = value.isNotBlank()) { Text("Kaydet") } },
        dismissButton = { OutlinedButton(onClick = close) { Text("Vazgeç") } })
}



