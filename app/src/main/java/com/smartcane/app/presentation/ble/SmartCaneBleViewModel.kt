package com.smartcane.app.presentation.ble

import androidx.lifecycle.ViewModel
import com.smartcane.app.data.ble.CaneBuzzerMode
import com.smartcane.app.data.ble.SmartCaneBleClient
import com.smartcane.app.data.ble.SmartCaneTelemetryState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

@HiltViewModel
class SmartCaneBleViewModel @Inject constructor(private val bleClient: SmartCaneBleClient) : ViewModel() {
    val telemetry: StateFlow<SmartCaneTelemetryState> = bleClient.telemetry

    fun disconnectCane() = bleClient.disconnect()
    fun setBuzzerMode(mode: CaneBuzzerMode) = bleClient.setBuzzerMode(mode)
    fun testBeep() = bleClient.beep(300)
    fun acknowledgeFallAlert() = bleClient.clearFallAlert()
}
