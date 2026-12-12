package com.smartcane.app.data.ble

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class SmartCaneProtocolTest {

    @Test
    fun `parseDistance parses valid little-endian packet`() {
        val bytes = ByteBuffer.allocate(4)
            .order(ByteOrder.LITTLE_ENDIAN)
            .putShort(145.toShort())
            .put(2.toByte()) // ZONE_DANGER
            .put(42.toByte())
            .array()

        val packet = SmartCaneProtocol.parseDistance(bytes)!!
        assertEquals(145, packet.distanceMm)
        assertEquals(14.5f, packet.distanceCm!!, 0.01f)
        assertEquals(CaneZone.DANGER, packet.zone)
        assertEquals(42, packet.sequence)
    }

    @Test
    fun `parseDistance maps 0xFFFF to null distance`() {
        val bytes = byteArrayOf(0xFF.toByte(), 0xFF.toByte(), 0x00, 0x05)
        val packet = SmartCaneProtocol.parseDistance(bytes)!!
        assertNull(packet.distanceMm)
        assertNull(packet.distanceCm)
        assertEquals(CaneZone.CLEAR, packet.zone)
    }

    @Test
    fun `parseImu scales acceleration gyro and orientation`() {
        val bytes = ByteBuffer.allocate(16)
            .order(ByteOrder.LITTLE_ENDIAN)
            .putShort(1000)   // 1.0 g
            .putShort(-500)   // -0.5 g
            .putShort(250)    // 0.25 g
            .putShort(123)    // 12.3 dps
            .putShort(-45)    // -4.5 dps
            .putShort(0)      // 0.0 dps
            .putShort(1525)   // 15.25 deg
            .putShort(-350)   // -3.50 deg
            .array()

        val imu = SmartCaneProtocol.parseImu(bytes)!!
        assertEquals(1.0f, imu.axG, 0.001f)
        assertEquals(-0.5f, imu.ayG, 0.001f)
        assertEquals(0.25f, imu.azG, 0.001f)
        assertEquals(12.3f, imu.gxDps, 0.01f)
        assertEquals(-4.5f, imu.gyDps, 0.01f)
        assertEquals(15.25f, imu.pitchDeg, 0.01f)
        assertEquals(-3.5f, imu.rollDeg, 0.01f)
    }

    @Test
    fun `parseStatus decodes bitflags thresholds and uptime`() {
        val flags = (1 shl 0) or (1 shl 1) or (1 shl 3) or (1 shl 4) // sonar, imu, fall, ble
        val bytes = ByteBuffer.allocate(12)
            .order(ByteOrder.LITTLE_ENDIAN)
            .put(1) // proto_version
            .put(flags.toByte())
            .put(1) // MUTE
            .put(10) // 10 Hz
            .putShort(120) // warn_cm
            .putShort(20) // danger_cm
            .putInt(3600) // uptime_s
            .array()

        val st = SmartCaneProtocol.parseStatus(bytes)!!
        assertEquals(1, st.protoVersion)
        assertTrue(st.sonarOk)
        assertTrue(st.imuOk)
        assertFalse(st.oledOk)
        assertTrue(st.fallDetected)
        assertTrue(st.bleConnectedFlag)
        assertEquals(CaneBuzzerMode.MUTE, st.buzzerMode)
        assertEquals(10, st.notifyHz)
        assertEquals(120, st.warnCm)
        assertEquals(20, st.dangerCm)
        assertEquals(3600L, st.uptimeSeconds)
    }

    @Test
    fun `cmdSetThresholds encodes little-endian payload`() {
        val cmd = SmartCaneProtocol.cmdSetThresholds(warnCm = 150, dangerCm = 30)
        assertArrayEquals(
            byteArrayOf(0x02, 0x96.toByte(), 0x00, 0x1E, 0x00),
            cmd
        )
    }

    @Test
    fun `cmdSetOledText transliterates Turkish characters and truncates to 21 bytes`() {
        val cmd = SmartCaneProtocol.cmdSetOledText("Sağa dönün şğüıöç 12345")
        assertEquals(0x04.toByte(), cmd[0])
        val text = String(cmd.copyOfRange(1, cmd.size), Charsets.US_ASCII)
        assertEquals(21, text.length)
        assertEquals("Saga donun sguioc 123", text)
    }
}
