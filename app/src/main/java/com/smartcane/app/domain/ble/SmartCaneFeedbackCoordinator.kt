package com.smartcane.app.domain.ble

import android.os.SystemClock
import com.smartcane.app.data.ble.SmartCaneBleClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/** Baston olaylarını uygulamanın tek TTS/öncelik kuyruğuna ve ortak altyazıya taşır. */
fun interface MeridyenFeedbackBridge {
    fun publishCaneFeedback(event: CaneFeedbackEvent)
}

@Singleton
class SmartCaneFeedbackCoordinator @Inject constructor(
    private val bleClient: SmartCaneBleClient,
    private val feedbackBridge: MeridyenFeedbackBridge
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val policy = SmartCaneAlertPolicy()
    private var observerJob: Job? = null
    private var oledHint = ""
    private var sentOledHint: String? = null

    fun startObserving() {
        if (observerJob?.isActive == true) return
        observerJob = scope.launch {
            bleClient.telemetry.collect { state ->
                policy.evaluate(state, SystemClock.elapsedRealtime()).forEach(feedbackBridge::publishCaneFeedback)
                if (state.isConnected) syncOled() else sentOledHint = null
            }
        }
    }

    /**
     * Dönüş bilgisini ESP32 OLED ekranının alt satırında tutar; boş metin satırı siler.
     * Bağlantı yokken saklanır ve bağlanınca gönderilir.
     */
    fun setNavigationHint(hint: String) {
        oledHint = hint
        if (bleClient.telemetry.value.isConnected) syncOled()
    }

    private fun syncOled() {
        if (sentOledHint != oledHint && bleClient.sendOledText(oledHint)) sentOledHint = oledHint
    }
}

/** OLED'in 21 karakterlik satırına sığan yönlendirme metni. */
fun caneOledHint(direction: String, meters: Double): String {
    val turn = when (direction) {
        "Önünüzde" -> "DUZ"
        "Sağ çaprazınızda" -> "HAFIF SAG"
        "Sağınızda" -> "SAGA DON"
        "Sol çaprazınızda" -> "HAFIF SOL"
        "Solunuzda" -> "SOLA DON"
        else -> "GERI DON"
    }
    // 10 m adımları, GPS titremesinin her konumda BLE yazımı üretmesini önler.
    return "${(meters / 10).toInt() * 10}m $turn"
}
