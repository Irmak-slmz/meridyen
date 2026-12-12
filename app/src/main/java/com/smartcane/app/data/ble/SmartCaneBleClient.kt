package com.smartcane.app.data.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.ArrayDeque
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * ESP32-S3 akıllı baston modülü için tekil BLE GATT istemcisi.
 * SDK 35 (Android 15) uyumlu izin denetimi, sıralı CCCD abonelik kuyruğu ve
 * otomatik yeniden bağlanma içerir. Tüm durum ana iş parçacığında tutulur: GATT geri
 * çağrıları da [mainHandler] üzerinden gelir. [CaneConnectionState.Connected] yalnızca
 * ilk mesafe paketi alındığında yayınlanır.
 */
@Singleton
class SmartCaneBleClient @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val tag = "SmartCaneBleClient"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val bluetoothManager: BluetoothManager? =
        context.getSystemService(BluetoothManager::class.java)
    private val bluetoothAdapter: BluetoothAdapter?
        get() = bluetoothManager?.adapter
    private val scanner: BluetoothLeScanner?
        get() = bluetoothAdapter?.bluetoothLeScanner

    private val _telemetry = MutableStateFlow(SmartCaneTelemetryState())
    val telemetry: StateFlow<SmartCaneTelemetryState> = _telemetry.asStateFlow()

    private var gatt: BluetoothGatt? = null
    private var commandCharacteristic: BluetoothGattCharacteristic? = null

    private var scanJob: Job? = null
    private var reconnectJob: Job? = null
    private var shouldStayConnected: Boolean = false
    private var lastDistanceSeq: Int? = null

    private val gattOpQueue: ArrayDeque<() -> Boolean> = ArrayDeque()
    private var gattOpInFlight: Boolean = false
    private val mainHandler = Handler(Looper.getMainLooper())
    private val settings = context.getSharedPreferences("cane-ble", Context.MODE_PRIVATE)
    private var watchdogJob: Job? = null
    private var lastDistanceAtMs = 0L
    private var failedAttempts = 0

    /** Kullanıcı bastona bağlanmayı seçtiyse uygulama her açılışta yeniden bağlanır. */
    val autoConnect: Boolean get() = settings.getBoolean("auto-connect", false)

    init {
        ContextCompat.registerReceiver(
            context,
            object : BroadcastReceiver() {
                override fun onReceive(receiverContext: Context, intent: Intent) {
                    when (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)) {
                        BluetoothAdapter.STATE_ON -> if (shouldStayConnected) startConnection()
                        BluetoothAdapter.STATE_TURNING_OFF, BluetoothAdapter.STATE_OFF ->
                            if (shouldStayConnected) release(CaneConnectionState.BluetoothDisabled)
                    }
                }
            },
            IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    /** Kullanıcının açık isteğiyle bağlanır ve tercihi saklar. */
    fun connect() {
        settings.edit().putBoolean("auto-connect", true).apply()
        startConnection()
    }

    /** Kullanıcının açık isteğiyle bağlantıyı keser ve otomatik bağlanmayı kapatır. */
    fun disconnect() {
        settings.edit().putBoolean("auto-connect", false).apply()
        suspendConnection()
    }

    /** Uygulama arka plana geçerken bağlantıyı bırakır; tercih korunur. */
    fun suspendConnection() {
        shouldStayConnected = false
        failedAttempts = 0
        release(CaneConnectionState.Disconnected)
    }

    fun startConnection() {
        shouldStayConnected = true
        reconnectJob?.cancel()

        if (!BlePermissionHelper.hasAllPermissions(context)) {
            _telemetry.update { it.copy(connectionState = CaneConnectionState.PermissionRequired) }
            return
        }

        val adapter = bluetoothAdapter
        if (adapter == null || !adapter.isEnabled) {
            _telemetry.update { it.copy(connectionState = CaneConnectionState.BluetoothDisabled) }
            return
        }

        val currentState = _telemetry.value.connectionState
        if (currentState is CaneConnectionState.Connected ||
            currentState is CaneConnectionState.Connecting ||
            currentState is CaneConnectionState.Scanning
        ) {
            return
        }

        startScan()
    }

    /** Taramayı ve GATT'ı kapatır; eski telemetri asla güncel veri gibi gösterilmez. */
    @SuppressLint("MissingPermission")
    private fun release(state: CaneConnectionState) {
        scanJob?.cancel()
        reconnectJob?.cancel()
        watchdogJob?.cancel()
        stopScanInternal()

        gattOpQueue.clear()
        gattOpInFlight = false
        commandCharacteristic = null
        lastDistanceSeq = null

        val activeGatt = gatt
        gatt = null
        activeGatt?.let {
            runCatching { it.disconnect() }
            runCatching { it.close() }
        }
        _telemetry.value = SmartCaneTelemetryState(connectionState = state)
    }

    private fun fail(message: String) {
        Log.w(tag, message)
        release(CaneConnectionState.Error(message))
        scheduleReconnectIfNeeded()
    }

    fun setBuzzerMode(mode: CaneBuzzerMode): Boolean =
        enqueueCommand(SmartCaneProtocol.cmdSetBuzzerMode(mode))

    fun setThresholds(warnCm: Int, dangerCm: Int): Boolean =
        enqueueCommand(SmartCaneProtocol.cmdSetThresholds(warnCm, dangerCm))

    fun beep(durationMs: Int = 250): Boolean =
        enqueueCommand(SmartCaneProtocol.cmdBeep(durationMs))

    fun sendOledText(text: String): Boolean =
        enqueueCommand(SmartCaneProtocol.cmdSetOledText(text))

    fun clearOledText(): Boolean =
        enqueueCommand(SmartCaneProtocol.cmdClearOledText())

    fun setNotifyHz(hz: Int): Boolean =
        enqueueCommand(SmartCaneProtocol.cmdSetNotifyHz(hz))

    fun clearFallAlert(): Boolean =
        enqueueCommand(SmartCaneProtocol.cmdClearFall())

    fun calibrateImu(): Boolean =
        enqueueCommand(SmartCaneProtocol.cmdCalibrateImu())

    fun requestStatus(): Boolean =
        enqueueCommand(SmartCaneProtocol.cmdRequestStatus())

    @SuppressLint("MissingPermission")
    private fun startScan() {
        if (!BlePermissionHelper.hasAllPermissions(context)) {
            _telemetry.update { it.copy(connectionState = CaneConnectionState.PermissionRequired) }
            return
        }
        val leScanner = scanner
        if (leScanner == null) {
            _telemetry.update { it.copy(connectionState = CaneConnectionState.BluetoothDisabled) }
            return
        }

        _telemetry.update { it.copy(connectionState = CaneConnectionState.Scanning) }

        val scanSettings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()

        // Cihaz adı ve 128 bit UUID birlikte 31 baytlık reklam paketine sığmadığından biri eksik
        // kalabilir. Bu yüzden filtresiz taranır, UUID veya ad geri çağrıda denetlenir.
        runCatching {
            leScanner.startScan(null, scanSettings, scanCallback)
        }.onFailure { err ->
            fail("BLE taraması başlatılamadı: ${err.message}")
            return
        }

        scanJob?.cancel()
        scanJob = scope.launch {
            delay(SCAN_TIMEOUT_MS)
            fail("Akıllı baston modülü bulunamadı")
        }
    }

    @SuppressLint("MissingPermission")
    private fun stopScanInternal() {
        if (!BlePermissionHelper.hasAllPermissions(context)) return
        runCatching { scanner?.stopScan(scanCallback) }
    }

    private fun isMatchingDevice(result: ScanResult): Boolean {
        val record = result.scanRecord
        val hasServiceUuid = record?.serviceUuids?.any {
            it.uuid == SmartCaneProtocol.SERVICE_UUID
        } == true
        if (hasServiceUuid) return true

        val name = record?.deviceName ?: runCatching {
            if (BlePermissionHelper.hasAllPermissions(context)) result.device.name else null
        }.getOrNull()

        return name != null && SmartCaneProtocol.SUPPORTED_DEVICE_NAME_PREFIXES.any { prefix ->
            name.startsWith(prefix, ignoreCase = true)
        }
    }

    private val scanCallback = object : ScanCallback() {
        @SuppressLint("MissingPermission")
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            if (_telemetry.value.connectionState !is CaneConnectionState.Scanning || !isMatchingDevice(result)) return
            scanJob?.cancel()
            stopScanInternal()
            connectToDevice(result.device)
        }

        override fun onScanFailed(errorCode: Int) {
            fail("BLE tarama hatası (kod=$errorCode)")
        }
    }

    @SuppressLint("MissingPermission")
    private fun connectToDevice(device: BluetoothDevice) {
        if (!BlePermissionHelper.hasAllPermissions(context)) {
            _telemetry.update { it.copy(connectionState = CaneConnectionState.PermissionRequired) }
            return
        }

        val deviceName = runCatching { device.name }.getOrNull()
        _telemetry.update {
            it.copy(connectionState = CaneConnectionState.Connecting(deviceName, device.address))
        }

        gatt = runCatching {
            device.connectGatt(
                context, false, gattCallback, BluetoothDevice.TRANSPORT_LE,
                BluetoothDevice.PHY_LE_1M_MASK, mainHandler,
            )
        }.getOrNull()
        if (gatt == null) fail("BLE bağlantısı başlatılamadı") else startWatchdog()
    }

    private val gattCallback = object : BluetoothGattCallback() {
        @SuppressLint("MissingPermission")
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            if (gatt !== this@SmartCaneBleClient.gatt) return
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                if (!gatt.discoverServices()) fail("GATT servis keşfi başlatılamadı")
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED || status != BluetoothGatt.GATT_SUCCESS) {
                fail("BLE bağlantısı koptu (durum=$status)")
            }
        }

        @SuppressLint("MissingPermission")
        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            if (gatt !== this@SmartCaneBleClient.gatt) return
            if (status != BluetoothGatt.GATT_SUCCESS) {
                fail("GATT servis keşfi başarısız ($status)")
                return
            }

            val service = gatt.getService(SmartCaneProtocol.SERVICE_UUID)
            if (service == null) {
                fail("Meridyen BLE servisi bulunamadı")
                return
            }

            val distChar = service.getCharacteristic(SmartCaneProtocol.DISTANCE_CHAR_UUID)
            val imuChar = service.getCharacteristic(SmartCaneProtocol.IMU_CHAR_UUID)
            val statChar = service.getCharacteristic(SmartCaneProtocol.STATUS_CHAR_UUID)
            val cmdChar = service.getCharacteristic(SmartCaneProtocol.COMMAND_CHAR_UUID)

            commandCharacteristic = cmdChar

            // Sırayla Distance, Status ve IMU bildirimlerini etkinleştir, ardından ilk Status'u iste
            listOfNotNull(distChar, statChar, imuChar).forEach { chr ->
                enqueueNotificationEnable(gatt, chr)
            }
            if (statChar != null) {
                enqueueReadCharacteristic(gatt, statChar)
            }
            drainGattQueue()
        }

        override fun onDescriptorWrite(
            gatt: BluetoothGatt,
            descriptor: BluetoothGattDescriptor,
            status: Int
        ) {
            if (status != BluetoothGatt.GATT_SUCCESS) Log.w(tag, "Bildirim aboneliği başarısız ($status)")
            if (gatt === this@SmartCaneBleClient.gatt) onGattOpFinished()
        }

        override fun onCharacteristicWrite(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int
        ) {
            if (status != BluetoothGatt.GATT_SUCCESS) Log.w(tag, "Baston komutu iletilemedi ($status)")
            if (gatt === this@SmartCaneBleClient.gatt) onGattOpFinished()
        }

        @Deprecated("API < 33")
        override fun onCharacteristicRead(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int
        ) {
            if (gatt !== this@SmartCaneBleClient.gatt) return
            if (status == BluetoothGatt.GATT_SUCCESS) {
                @Suppress("DEPRECATION")
                val value = characteristic.value
                if (value != null) handleIncomingPacket(characteristic.uuid, value)
            }
            onGattOpFinished()
        }

        override fun onCharacteristicRead(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
            status: Int
        ) {
            if (gatt !== this@SmartCaneBleClient.gatt) return
            if (status == BluetoothGatt.GATT_SUCCESS) {
                handleIncomingPacket(characteristic.uuid, value)
            }
            onGattOpFinished()
        }

        @Deprecated("API < 33")
        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic
        ) {
            if (gatt !== this@SmartCaneBleClient.gatt) return
            @Suppress("DEPRECATION")
            val value = characteristic.value ?: return
            handleIncomingPacket(characteristic.uuid, value)
        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray
        ) {
            if (gatt !== this@SmartCaneBleClient.gatt) return
            handleIncomingPacket(characteristic.uuid, value)
        }
    }

    private fun handleIncomingPacket(uuid: UUID, bytes: ByteArray) {
        val now = System.currentTimeMillis()
        when (uuid) {
            SmartCaneProtocol.DISTANCE_CHAR_UUID -> {
                val packet = SmartCaneProtocol.parseDistance(bytes) ?: return
                val dropped = computeDroppedPackets(lastDistanceSeq, packet.sequence)
                lastDistanceSeq = packet.sequence
                lastDistanceAtMs = SystemClock.elapsedRealtime()
                failedAttempts = 0
                _telemetry.update { state ->
                    val link = state.connectionState
                    state.copy(
                        connectionState = if (link is CaneConnectionState.Connecting) {
                            CaneConnectionState.Connected(link.deviceName, link.address)
                        } else link,
                        distance = packet,
                        lastUpdateEpochMs = now,
                        droppedPacketCount = state.droppedPacketCount + dropped
                    )
                }
            }

            SmartCaneProtocol.IMU_CHAR_UUID -> {
                val packet = SmartCaneProtocol.parseImu(bytes) ?: return
                _telemetry.update { state ->
                    state.copy(imu = packet, lastUpdateEpochMs = now)
                }
            }

            SmartCaneProtocol.STATUS_CHAR_UUID -> {
                val packet = SmartCaneProtocol.parseStatus(bytes) ?: return
                _telemetry.update { state ->
                    state.copy(status = packet, lastUpdateEpochMs = now)
                }
            }
        }
    }

    private fun computeDroppedPackets(prevSeq: Int?, currSeq: Int): Int {
        if (prevSeq == null) return 0
        val expected = (prevSeq + 1) and 0xFF
        if (currSeq == expected) return 0
        return (currSeq - expected) and 0xFF
    }

    @SuppressLint("MissingPermission")
    private fun enqueueNotificationEnable(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic
    ) {
        gattOpQueue.addLast {
            if (!BlePermissionHelper.hasAllPermissions(context)) return@addLast false
            gatt.setCharacteristicNotification(characteristic, true)
            val cccd = characteristic.getDescriptor(SmartCaneProtocol.CCCD_UUID) ?: return@addLast false
            writeDescriptorCompat(gatt, cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
        }
    }

    @SuppressLint("MissingPermission")
    private fun enqueueReadCharacteristic(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic
    ) {
        gattOpQueue.addLast {
            if (!BlePermissionHelper.hasAllPermissions(context)) return@addLast false
            gatt.readCharacteristic(characteristic)
        }
    }

    @SuppressLint("MissingPermission")
    private fun enqueueCommand(payload: ByteArray): Boolean {
        val activeGatt = gatt ?: return false
        val chr = commandCharacteristic ?: return false
        if (!BlePermissionHelper.hasAllPermissions(context)) return false

        gattOpQueue.addLast {
            writeCharacteristicCompat(
                activeGatt,
                chr,
                payload,
                BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            )
        }
        drainGattQueue()
        return true
    }

    private fun onGattOpFinished() {
        gattOpInFlight = false
        drainGattQueue()
    }

    private fun drainGattQueue() {
        if (gattOpInFlight) return
        while (gattOpQueue.isNotEmpty()) {
            val op = gattOpQueue.removeFirst()
            gattOpInFlight = true
            val started = runCatching { op.invoke() }.getOrDefault(false)
            if (started) {
                return
            }
            gattOpInFlight = false
        }
    }

    @SuppressLint("MissingPermission")
    private fun writeDescriptorCompat(
        gatt: BluetoothGatt,
        descriptor: BluetoothGattDescriptor,
        value: ByteArray
    ): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            gatt.writeDescriptor(descriptor, value) == BluetoothGatt.GATT_SUCCESS
        } else {
            @Suppress("DEPRECATION")
            descriptor.value = value
            @Suppress("DEPRECATION")
            gatt.writeDescriptor(descriptor)
        }
    }

    @SuppressLint("MissingPermission")
    private fun writeCharacteristicCompat(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        value: ByteArray,
        writeType: Int
    ): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            gatt.writeCharacteristic(characteristic, value, writeType) == BluetoothGatt.GATT_SUCCESS
        } else {
            @Suppress("DEPRECATION")
            characteristic.writeType = writeType
            @Suppress("DEPRECATION")
            characteristic.value = value
            @Suppress("DEPRECATION")
            gatt.writeCharacteristic(characteristic)
        }
    }

    /** Bağlantı açık görünürken mesafe akışı durursa bağlantıyı yeniler. */
    private fun startWatchdog() {
        watchdogJob?.cancel()
        lastDistanceAtMs = SystemClock.elapsedRealtime()
        watchdogJob = scope.launch {
            while (true) {
                delay(1_000)
                val limit = if (_telemetry.value.isConnected) DATA_TIMEOUT_MS else CONNECT_TIMEOUT_MS
                if (SystemClock.elapsedRealtime() - lastDistanceAtMs > limit) {
                    fail("Bastondan veri alınamıyor")
                    return@launch
                }
            }
        }
    }

    private fun scheduleReconnectIfNeeded() {
        if (!shouldStayConnected) return
        failedAttempts++
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            // Android, 30 saniyede 5'ten fazla tarama başlatan uygulamayı sessizce engeller.
            delay((RECONNECT_DELAY_MS * failedAttempts).coerceAtMost(MAX_RECONNECT_DELAY_MS))
            startConnection()
        }
    }

    private companion object {
        const val SCAN_TIMEOUT_MS = 12_000L
        const val RECONNECT_DELAY_MS = 3_000L
        const val MAX_RECONNECT_DELAY_MS = 15_000L
        const val CONNECT_TIMEOUT_MS = 15_000L
        const val DATA_TIMEOUT_MS = 4_000L
    }
}
