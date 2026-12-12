package com.smartcane.app.domain.ble

import com.smartcane.app.data.ble.CaneBuzzerMode
import com.smartcane.app.data.ble.CaneConnectionState
import com.smartcane.app.data.ble.SmartCaneBleClient
import com.smartcane.app.data.ble.SmartCaneTelemetryState
import com.smartcane.app.domain.usecase.CaneAction
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

/** VoiceCommandRouter'ın tanıdığı baston komutlarını yürütür ve Türkçe yanıt döndürür. */
@Singleton
class SmartCaneVoiceCommandHandler @Inject constructor(
    private val bleClient: SmartCaneBleClient
) {
    fun execute(action: CaneAction): String = when (action) {
        CaneAction.CONNECT -> {
            bleClient.connect()
            when (bleClient.telemetry.value.connectionState) {
                is CaneConnectionState.Connected -> "Akıllı baston zaten bağlı."
                CaneConnectionState.BluetoothDisabled -> "Bluetooth kapalı. Bastona bağlanmak için Bluetooth'u açın."
                CaneConnectionState.PermissionRequired -> "Bastona bağlanmak için Bluetooth izni gerekiyor."
                else -> "Akıllı baston aranıyor."
            }
        }
        CaneAction.DISCONNECT -> {
            bleClient.disconnect()
            "Akıllı baston bağlantısı kesildi."
        }
        CaneAction.MUTE -> sent(bleClient.setBuzzerMode(CaneBuzzerMode.MUTE),
            "Baston sessize alınıyor. Yakın engelde bip sesi çalmayacak.")
        CaneAction.UNMUTE -> sent(bleClient.setBuzzerMode(CaneBuzzerMode.AUTO), "Baston uyarı sesi açılıyor.")
        CaneAction.CLEAR_FALL -> sent(bleClient.clearFallAlert(), "Baston düşme uyarısı sıfırlanıyor.")
        CaneAction.STATUS -> describeCane(bleClient.telemetry.value)
    }

    private fun sent(accepted: Boolean, message: String) = if (accepted) message else "Akıllı baston bağlı değil."
}

/** Ölçüm yokluğunu asla "yol açık" olarak bildirmez. */
fun describeCane(state: SmartCaneTelemetryState): String = when (val link = state.connectionState) {
    is CaneConnectionState.Connected -> buildString {
        append("Akıllı baston bağlı. ")
        val cm = state.distance?.distanceCm?.roundToInt()
        append(when {
            state.status?.sonarOk == false -> "Mesafe sensörü yanıt vermiyor."
            cm != null -> "Ön mesafe $cm santimetre."
            else -> "Menzilde ölçüm yok."
        })
        if (state.status?.buzzerMode == CaneBuzzerMode.MUTE) append(" Baston sesi kapalı.")
        if (state.status?.fallDetected == true) append(" Düşme uyarısı etkin.")
    }
    CaneConnectionState.Scanning, is CaneConnectionState.Connecting -> "Akıllı baston aranıyor."
    CaneConnectionState.BluetoothDisabled -> "Bluetooth kapalı. Akıllı baston bağlı değil."
    CaneConnectionState.PermissionRequired -> "Bluetooth izni gerekli. Akıllı baston bağlı değil."
    is CaneConnectionState.Error -> "Akıllı baston bağlı değil. ${link.message}."
    CaneConnectionState.Disconnected -> "Akıllı baston bağlı değil."
}
