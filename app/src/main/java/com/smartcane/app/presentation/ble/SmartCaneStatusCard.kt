package com.smartcane.app.presentation.ble

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartcane.app.data.ble.CaneBuzzerMode
import com.smartcane.app.data.ble.CaneConnectionState
import com.smartcane.app.data.ble.CaneZone
import com.smartcane.app.data.ble.SmartCaneTelemetryState
import kotlin.math.roundToInt

/** [onConnect] izin akışını da yürütür. */
@Composable
fun SmartCaneStatusCard(onConnect: () -> Unit, viewModel: SmartCaneBleViewModel = hiltViewModel()) {
    val state by viewModel.telemetry.collectAsStateWithLifecycle()
    SmartCaneStatusCard(
        state = state,
        onConnect = onConnect,
        onDisconnect = viewModel::disconnectCane,
        onBeep = { viewModel.testBeep() },
        onBuzzerMode = { viewModel.setBuzzerMode(it) },
        onClearFall = { viewModel.acknowledgeFallAlert() },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SmartCaneStatusCard(
    state: SmartCaneTelemetryState,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onBeep: () -> Unit,
    onBuzzerMode: (CaneBuzzerMode) -> Unit,
    onClearFall: () -> Unit,
) {
    val link = state.connectionState
    val searching = link is CaneConnectionState.Scanning || link is CaneConnectionState.Connecting
    Card(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Akıllı baston", style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
            Text(link.label(), style = MaterialTheme.typography.bodyLarge)
            if (state.isConnected) {
                Text(state.distanceLabel(), style = MaterialTheme.typography.bodyLarge)
                state.status?.let { status ->
                    Text(
                        "Baston sesi: ${status.buzzerMode.labelTr}. Uyarı ${status.warnCm} cm, tehlike ${status.dangerCm} cm.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (!status.imuOk) Text("Hareket sensörü yanıt vermiyor.", color = MaterialTheme.colorScheme.error)
                    if (status.fallDetected) {
                        Button(
                            onClick = onClearFall,
                            modifier = Modifier.heightIn(min = 48.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError,
                            ),
                        ) { Text("Düşme uyarısını sıfırla") }
                    }
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (state.isConnected) {
                    val muted = state.status?.buzzerMode == CaneBuzzerMode.MUTE
                    OutlinedButton(onClick = onBeep, Modifier.heightIn(min = 48.dp)) { Text("Test bip") }
                    OutlinedButton(
                        onClick = { onBuzzerMode(if (muted) CaneBuzzerMode.AUTO else CaneBuzzerMode.MUTE) },
                        Modifier.heightIn(min = 48.dp),
                    ) { Text(if (muted) "Baston sesini aç" else "Bastonu sustur") }
                    OutlinedButton(onClick = onDisconnect, Modifier.heightIn(min = 48.dp)) { Text("Bağlantıyı kes") }
                } else if (searching) {
                    OutlinedButton(onClick = onDisconnect, Modifier.heightIn(min = 48.dp)) { Text("Aramayı durdur") }
                } else {
                    Button(onClick = onConnect, Modifier.heightIn(min = 48.dp)) {
                        Text(if (link == CaneConnectionState.PermissionRequired) "Bluetooth izni ver" else "Bastona bağlan")
                    }
                }
            }
        }
    }
}

private fun CaneConnectionState.label(): String = when (this) {
    CaneConnectionState.Disconnected -> "Bağlı değil"
    CaneConnectionState.Scanning -> "Baston aranıyor"
    is CaneConnectionState.Connecting -> "Bağlanıyor"
    is CaneConnectionState.Connected -> "Bağlı: ${deviceName ?: address}"
    CaneConnectionState.PermissionRequired -> "Bluetooth izni gerekli"
    CaneConnectionState.BluetoothDisabled -> "Bluetooth kapalı"
    is CaneConnectionState.Error -> message
}

private fun SmartCaneTelemetryState.distanceLabel(): String {
    if (status?.sonarOk == false) return "Mesafe sensörü yanıt vermiyor"
    val cm = distance?.distanceCm?.roundToInt() ?: return "Mesafe: menzilde ölçüm yok"
    return when (distance.zone) {
        CaneZone.DANGER -> "Mesafe: $cm cm, tehlike"
        CaneZone.WARN -> "Mesafe: $cm cm, uyarı"
        CaneZone.CLEAR -> "Mesafe: $cm cm"
    }
}
