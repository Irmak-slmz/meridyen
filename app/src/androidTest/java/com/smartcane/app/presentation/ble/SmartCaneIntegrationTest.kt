package com.smartcane.app.presentation.ble

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.smartcane.app.CameraPermissionRule
import com.smartcane.app.MainActivity
import com.smartcane.app.data.ble.CaneBuzzerMode
import com.smartcane.app.data.ble.CaneConnectionState
import com.smartcane.app.data.ble.CaneDistancePacket
import com.smartcane.app.data.ble.CaneStatusPacket
import com.smartcane.app.data.ble.CaneZone
import com.smartcane.app.data.ble.SmartCaneTelemetryState
import com.smartcane.app.data.ble.SmartCaneProtocol
import com.smartcane.app.di.SmartCaneBleModule
import com.smartcane.app.domain.ble.SmartCaneAlertPolicy
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SmartCaneStatusCardTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    @Test fun connectedCardShowsMeasurementFallAndSensorFault() {
        val status = CaneStatusPacket(1, true, true, true, true, true, CaneBuzzerMode.AUTO, 10, 100, 15, 5)
        var state by mutableStateOf(SmartCaneTelemetryState(
            CaneConnectionState.Connected("ESP32S3-Hackathon", "00:00"),
            CaneDistancePacket(120, CaneZone.DANGER, 1), status = status,
        ))
        var cleared = 0
        var mode: CaneBuzzerMode? = null
        ui.setContent { SmartCaneStatusCard(state, {}, {}, {}, { mode = it }, { cleared++ }) }
        ui.onNodeWithText("Mesafe: 12 cm, tehlike").assertIsDisplayed()
        ui.onNodeWithText("Düşme uyarısını sıfırla").performClick()
        ui.onNodeWithText("Bastonu sustur").performClick()
        assertEquals(1, cleared)
        assertEquals(CaneBuzzerMode.MUTE, mode)
        ui.runOnIdle { state = state.copy(status = status.copy(sonarOk = false, fallDetected = false)) }
        ui.onNodeWithText("Mesafe sensörü yanıt vermiyor").assertIsDisplayed()
        ui.onNodeWithText("Düşme uyarısını sıfırla").assertDoesNotExist()
    }
}

@RunWith(AndroidJUnit4::class)
class SmartCaneFeedbackTest {
    @get:Rule(order = 0) val permissions = CameraPermissionRule()
    @get:Rule(order = 1) val ui = createAndroidComposeRule<MainActivity>()

    @Test fun rawFallPacketReachesGlobalCaptionAheadOfNavigation() {
        val audio = ui.activity.audio
        val previous = audio.captions.state.value.preferences
        // proto 1, flags sonar|imu|oled|fall|ble, auto, 10 Hz, 100 cm, 15 cm, uptime 5
        val packet = byteArrayOf(1, 0x1F, 0, 10, 100, 0, 15, 0, 5, 0, 0, 0)
        val state = SmartCaneTelemetryState(CaneConnectionState.Connected("test", "00:00"), status = SmartCaneProtocol.parseStatus(packet))
        try {
            ui.runOnIdle {
                audio.updatePreferences { it.copy(visible = true, automatic = false) }
                ui.activity.closeCamera()
                audio.say("Sıradaki yönlendirme.")
                val bridge = SmartCaneBleModule.provideMeridyenFeedbackBridge(audio)
                SmartCaneAlertPolicy().evaluate(state, 1_000).forEach(bridge::publishCaneFeedback)
            }
            ui.onNodeWithText("Acil durum: Baston düşmesi algılandı!").assertIsDisplayed()
        } finally {
            ui.runOnIdle { audio.updatePreferences { previous } }
        }
    }

    @Test fun caneVoiceCommandAnswersWhenDisconnected() {
        ui.runOnIdle { ui.activity.closeCamera(); ui.activity.cane.disconnect(); ui.activity.acceptCommand("Baston durumu.") }
        ui.onNodeWithText("Akıllı baston bağlı değil.").assertIsDisplayed()
    }
}
