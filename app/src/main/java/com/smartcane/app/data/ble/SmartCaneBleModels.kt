package com.smartcane.app.data.ble

sealed interface CaneConnectionState {
    data object Disconnected : CaneConnectionState
    data object Scanning : CaneConnectionState
    data class Connecting(val deviceName: String?, val address: String) : CaneConnectionState
    data class Connected(val deviceName: String?, val address: String) : CaneConnectionState
    data object PermissionRequired : CaneConnectionState
    data object BluetoothDisabled : CaneConnectionState
    data class Error(val message: String) : CaneConnectionState
}

data class SmartCaneTelemetryState(
    val connectionState: CaneConnectionState = CaneConnectionState.Disconnected,
    val distance: CaneDistancePacket? = null,
    val imu: CaneImuPacket? = null,
    val status: CaneStatusPacket? = null,
    val lastUpdateEpochMs: Long = 0L,
    val droppedPacketCount: Int = 0
) {
    val isConnected: Boolean
        get() = connectionState is CaneConnectionState.Connected
}
