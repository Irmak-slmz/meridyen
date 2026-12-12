package com.smartcane.app.presentation.navigation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.smartcane.app.data.caption.CaptionPreferences
import com.smartcane.app.data.caption.CaptionSpeed
import com.smartcane.app.data.caption.CaptionState
import com.smartcane.app.data.detection.VoiceAlertStatus

@Composable
fun HistoryScreen() {
    FeatureScreen(
        title = "Geçmiş",
        intro = "Önceki algılama kayıtları",
        message = "Henüz kayıt yok. Algılama geçmişini saklayan bir kayıt altyapısı bu sürümde bağlı değil.",
    )
}

@Composable
fun SettingsScreen(
    state: CaptionState,
    voice: VoiceAlertStatus,
    update: ((CaptionPreferences) -> CaptionPreferences) -> Unit,
    replay: () -> Unit,
    onlineRecognition: Boolean,
    setOnlineRecognition: (Boolean) -> Unit,
) {
    val preferences = state.preferences
    var speedMenu by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("Ayarlar", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.semantics { heading() })
        Text("Erişilebilirlik ve uygulama tercihleri", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        SettingsCategory("Erişilebilirlik", "Yazı boyutu ve TalkBack, Android cihaz ayarlarını izler.")
        CaptionToggle("Altyazı gösterimi", preferences.visible) { value ->
            update { it.copy(visible = value) }
        }
        CaptionToggle("Çevrimiçi konuşma tanımaya izin ver", onlineRecognition, setOnlineRecognition)
        if (onlineRecognition) {
            Text("Cihaz üzerinde Türkçe tanıma kullanılamadığında ses, Android tanıma sağlayıcısına gönderilebilir.")
        }
        CaptionToggle("Otomatik seslendirme", preferences.automatic) { value ->
            update { it.copy(automatic = value) }
        }
        CaptionToggle(
            if (preferences.detailed) "Açıklama ayrıntısı: Ayrıntılı" else "Açıklama ayrıntısı: Kısa",
            preferences.detailed,
        ) { value -> update { it.copy(detailed = value) } }
        Box {
            OutlinedButton(onClick = { speedMenu = true }) {
                Text("Seslendirme hızı: ${preferences.speed.label()}")
            }
            DropdownMenu(expanded = speedMenu, onDismissRequest = { speedMenu = false }) {
                CaptionSpeed.entries.forEach { speed ->
                    DropdownMenuItem(text = { Text(speed.label()) }, onClick = {
                        speedMenu = false
                        update { it.copy(speed = speed) }
                    })
                }
            }
        }
        Button(onClick = replay, enabled = state.current != null && voice == VoiceAlertStatus.Ready) {
            Text("Açıklamayı tekrar dinle")
        }
        when (voice) {
            VoiceAlertStatus.Initializing -> Text("Android seslendirmesi başlatılıyor.")
            is VoiceAlertStatus.Unavailable -> Text(voice.reason)
            VoiceAlertStatus.Ready -> Unit
        }
        SettingsCategory("Kamera ve mikrofon izinleri", "İzinleri Android Ayarlar’da Meridyen uygulamasının İzinler bölümünden yönetebilirsiniz.")
        SettingsCategory("Bildirimler", "Uygulama bildirim tercihleri henüz yapılandırılmadı.")
        SettingsCategory("Uygulama hakkında", "Meridyen · com.smartcane.app")
    }
}

@Composable
private fun CaptionToggle(label: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = change)
            .heightIn(min = 48.dp).padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Switch(checked = checked, onCheckedChange = null)
    }
}

private fun CaptionSpeed.label(): String = when (this) {
    CaptionSpeed.SYSTEM -> "Sistem"
    CaptionSpeed.SLOW -> "Yavaş"
    CaptionSpeed.NORMAL -> "Normal"
    CaptionSpeed.FAST -> "Hızlı"
}

@Composable
private fun FeatureScreen(title: String, intro: String, message: String) {
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Text(title, style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.semantics { heading() })
        Text(intro, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Row(Modifier.fillMaxWidth().padding(20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Icon(Icons.Filled.Info, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                Text(message, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}

@Composable
private fun SettingsCategory(title: String, details: String) {
    Card(shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
            Text(details, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
