package com.smartcane.app.data.ble

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID

/**
 * ESP32-S3 Akıllı Baston (Meridyen) BLE GATT protokol sözleşmesi (Protokol v1).
 * Kaynak sözleşme: hackathon-esp32/include/protocol.h & docs/BLE_PROTOKOL.md
 */
object SmartCaneProtocol {
    const val PROTO_VERSION: Int = 1

    const val DEFAULT_DEVICE_NAME: String = "ESP32S3-Hackathon"
    val SUPPORTED_DEVICE_NAME_PREFIXES: List<String> = listOf(
        "ESP32S3-Hackathon",
        "Meridyen",
        "SmartCane"
    )

    val SERVICE_UUID: UUID = UUID.fromString("7a1e0001-3c5b-4f8e-9a2d-1b6c0e4f5a70")
    val DISTANCE_CHAR_UUID: UUID = UUID.fromString("7a1e0002-3c5b-4f8e-9a2d-1b6c0e4f5a70")
    val IMU_CHAR_UUID: UUID = UUID.fromString("7a1e0003-3c5b-4f8e-9a2d-1b6c0e4f5a70")
    val STATUS_CHAR_UUID: UUID = UUID.fromString("7a1e0004-3c5b-4f8e-9a2d-1b6c0e4f5a70")
    val COMMAND_CHAR_UUID: UUID = UUID.fromString("7a1e0005-3c5b-4f8e-9a2d-1b6c0e4f5a70")

    val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    const val DISTANCE_NONE_RAW: Int = 0xFFFF
    const val MAX_OLED_TEXT_BYTES: Int = 21

    private const val DISTANCE_PACKET_SIZE = 4
    private const val IMU_PACKET_SIZE = 16
    private const val STATUS_PACKET_SIZE = 12

    private const val FLAG_SONAR_OK = 1 shl 0
    private const val FLAG_IMU_OK = 1 shl 1
    private const val FLAG_OLED_OK = 1 shl 2
    private const val FLAG_FALL = 1 shl 3
    private const val FLAG_BLE_CONNECTED = 1 shl 4

    private const val CMD_SET_BUZZER_MODE: Byte = 0x01
    private const val CMD_SET_THRESHOLDS: Byte = 0x02
    private const val CMD_BEEP: Byte = 0x03
    private const val CMD_SET_TEXT: Byte = 0x04
    private const val CMD_SET_NOTIFY_HZ: Byte = 0x05
    private const val CMD_CLEAR_FALL: Byte = 0x06
    private const val CMD_CALIBRATE_IMU: Byte = 0x07
    private const val CMD_REQUEST_STATUS: Byte = 0x08

    fun parseDistance(bytes: ByteArray): CaneDistancePacket? {
        if (bytes.size < DISTANCE_PACKET_SIZE) return null
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val rawMm = bb.short.toInt() and 0xFFFF
        val zoneCode = bb.get().toInt() and 0xFF
        val seq = bb.get().toInt() and 0xFF
        return CaneDistancePacket(
            distanceMm = if (rawMm == DISTANCE_NONE_RAW) null else rawMm,
            zone = CaneZone.fromCode(zoneCode),
            sequence = seq
        )
    }

    fun parseImu(bytes: ByteArray): CaneImuPacket? {
        if (bytes.size < IMU_PACKET_SIZE) return null
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        return CaneImuPacket(
            axG = bb.short / 1000f,
            ayG = bb.short / 1000f,
            azG = bb.short / 1000f,
            gxDps = bb.short / 10f,
            gyDps = bb.short / 10f,
            gzDps = bb.short / 10f,
            pitchDeg = bb.short / 100f,
            rollDeg = bb.short / 100f
        )
    }

    fun parseStatus(bytes: ByteArray): CaneStatusPacket? {
        if (bytes.size < STATUS_PACKET_SIZE) return null
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val protoVersion = bb.get().toInt() and 0xFF
        val flags = bb.get().toInt() and 0xFF
        val buzzerModeCode = bb.get().toInt() and 0xFF
        val notifyHz = bb.get().toInt() and 0xFF
        val warnCm = bb.short.toInt() and 0xFFFF
        val dangerCm = bb.short.toInt() and 0xFFFF
        val uptimeSeconds = bb.int.toLong() and 0xFFFFFFFFL

        return CaneStatusPacket(
            protoVersion = protoVersion,
            sonarOk = (flags and FLAG_SONAR_OK) != 0,
            imuOk = (flags and FLAG_IMU_OK) != 0,
            oledOk = (flags and FLAG_OLED_OK) != 0,
            fallDetected = (flags and FLAG_FALL) != 0,
            bleConnectedFlag = (flags and FLAG_BLE_CONNECTED) != 0,
            buzzerMode = CaneBuzzerMode.fromCode(buzzerModeCode),
            notifyHz = notifyHz,
            warnCm = warnCm,
            dangerCm = dangerCm,
            uptimeSeconds = uptimeSeconds
        )
    }

    fun cmdSetBuzzerMode(mode: CaneBuzzerMode): ByteArray =
        byteArrayOf(CMD_SET_BUZZER_MODE, mode.code.toByte())

    fun cmdSetThresholds(warnCm: Int, dangerCm: Int): ByteArray {
        require(warnCm in 2..400) { "warnCm 2..400 aralığında olmalı" }
        require(dangerCm in 2 until warnCm) { "dangerCm 2..(warnCm-1) aralığında olmalı" }
        return ByteBuffer.allocate(5)
            .order(ByteOrder.LITTLE_ENDIAN)
            .put(CMD_SET_THRESHOLDS)
            .putShort(warnCm.toShort())
            .putShort(dangerCm.toShort())
            .array()
    }

    fun cmdBeep(durationMs: Int): ByteArray {
        val clamped = durationMs.coerceIn(20, 5000)
        return ByteBuffer.allocate(3)
            .order(ByteOrder.LITTLE_ENDIAN)
            .put(CMD_BEEP)
            .putShort(clamped.toShort())
            .array()
    }

    /**
     * SSD1306 varsayılan fontu Türkçe karakter içermediği için ASCII'ye dönüştürür.
     */
    fun cmdSetOledText(text: String): ByteArray {
        val ascii = toOledAscii(text).take(MAX_OLED_TEXT_BYTES)
        val payload = ascii.toByteArray(Charsets.US_ASCII)
        return byteArrayOf(CMD_SET_TEXT) + payload
    }

    fun cmdClearOledText(): ByteArray = byteArrayOf(CMD_SET_TEXT)

    fun cmdSetNotifyHz(hz: Int): ByteArray =
        byteArrayOf(CMD_SET_NOTIFY_HZ, hz.coerceIn(1, 20).toByte())

    fun cmdClearFall(): ByteArray = byteArrayOf(CMD_CLEAR_FALL)

    fun cmdCalibrateImu(): ByteArray = byteArrayOf(CMD_CALIBRATE_IMU)

    fun cmdRequestStatus(): ByteArray = byteArrayOf(CMD_REQUEST_STATUS)

    internal fun toOledAscii(input: String): String {
        if (input.isEmpty()) return ""
        val sb = StringBuilder(input.length)
        for (ch in input) {
            when (ch) {
                'ç' -> sb.append('c')
                'Ç' -> sb.append('C')
                'ğ' -> sb.append('g')
                'Ğ' -> sb.append('G')
                'ı' -> sb.append('i')
                'İ' -> sb.append('I')
                'ö' -> sb.append('o')
                'Ö' -> sb.append('O')
                'ş' -> sb.append('s')
                'Ş' -> sb.append('S')
                'ü' -> sb.append('u')
                'Ü' -> sb.append('U')
                in ' '..'~' -> sb.append(ch)
                else -> sb.append('?')
            }
        }
        return sb.toString()
    }
}

enum class CaneZone(val code: Int) {
    CLEAR(0),
    WARN(1),
    DANGER(2);

    companion object {
        fun fromCode(code: Int): CaneZone =
            entries.firstOrNull { it.code == code } ?: CLEAR
    }
}

enum class CaneBuzzerMode(val code: Int, val labelTr: String) {
    AUTO(0, "Otomatik"),
    MUTE(1, "Sessiz"),
    ALWAYS_ON(2, "Sürekli Açık");

    companion object {
        fun fromCode(code: Int): CaneBuzzerMode =
            entries.firstOrNull { it.code == code } ?: AUTO
    }
}

data class CaneDistancePacket(
    val distanceMm: Int?,
    val zone: CaneZone,
    val sequence: Int
) {
    val distanceCm: Float? get() = distanceMm?.let { it / 10f }
}

data class CaneImuPacket(
    val axG: Float,
    val ayG: Float,
    val azG: Float,
    val gxDps: Float,
    val gyDps: Float,
    val gzDps: Float,
    val pitchDeg: Float,
    val rollDeg: Float
)

data class CaneStatusPacket(
    val protoVersion: Int,
    val sonarOk: Boolean,
    val imuOk: Boolean,
    val oledOk: Boolean,
    val fallDetected: Boolean,
    val bleConnectedFlag: Boolean,
    val buzzerMode: CaneBuzzerMode,
    val notifyHz: Int,
    val warnCm: Int,
    val dangerCm: Int,
    val uptimeSeconds: Long
)
