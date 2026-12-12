package com.smartcane.app.domain.ble

import com.smartcane.app.data.ble.CaneBuzzerMode
import com.smartcane.app.data.ble.CaneConnectionState
import com.smartcane.app.data.ble.CaneDistancePacket
import com.smartcane.app.data.ble.CaneStatusPacket
import com.smartcane.app.data.ble.CaneZone
import com.smartcane.app.data.ble.SmartCaneTelemetryState
import com.akillibaston.domain.nav.NavPriority
import com.smartcane.app.di.toNavPriority
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartCaneAlertPolicyTest {

    private val connected = CaneConnectionState.Connected("ESP32S3-Hackathon", "AA:BB:CC:DD:EE:FF")

    @Test
    fun `danger zone respects cooldown and does not flood TTS`() {
        val policy = SmartCaneAlertPolicy(dangerCooldownMs = 2_500L, dangerRepeatMs = 2_500L)

        val state1 = SmartCaneTelemetryState(
            connectionState = connected,
            distance = CaneDistancePacket(120, CaneZone.DANGER, 1)
        )
        val firstEvents = policy.evaluate(state1, nowMs = 1_000L)
        assertTrue(firstEvents.any { it.key == "ble_connected" })
        assertTrue(firstEvents.any { it.key == "obstacle_danger" })

        val state2 = state1.copy(distance = CaneDistancePacket(110, CaneZone.DANGER, 2))
        val throttled = policy.evaluate(state2, nowMs = 2_000L)
        assertEquals(0, throttled.size)

        val state3 = state1.copy(distance = CaneDistancePacket(100, CaneZone.DANGER, 3))
        val afterCooldown = policy.evaluate(state3, nowMs = 3_600L)
        assertEquals(1, afterCooldown.size)
        assertEquals("obstacle_danger", afterCooldown[0].key)
    }

    @Test
    fun `fall detection emits critical interrupting alert`() {
        val policy = SmartCaneAlertPolicy()
        val baseStatus = CaneStatusPacket(
            protoVersion = 1,
            sonarOk = true,
            imuOk = true,
            oledOk = true,
            fallDetected = false,
            bleConnectedFlag = true,
            buzzerMode = CaneBuzzerMode.AUTO,
            notifyHz = 10,
            warnCm = 100,
            dangerCm = 15,
            uptimeSeconds = 10
        )

        policy.evaluate(
            SmartCaneTelemetryState(connectionState = connected, status = baseStatus),
            nowMs = 1_000L
        )

        val fallEvents = policy.evaluate(
            SmartCaneTelemetryState(
                connectionState = connected,
                status = baseStatus.copy(fallDetected = true)
            ),
            nowMs = 1_500L
        )

        assertEquals(1, fallEvents.size)
        assertEquals(CaneAlertPriority.CRITICAL, fallEvents[0].priority)
        assertTrue(fallEvents[0].interruptSpeech)
    }

    private val healthy = CaneStatusPacket(1, true, true, true, false, true, CaneBuzzerMode.AUTO, 10, 100, 15, 10)
    private fun keys(events: List<CaneFeedbackEvent>) = events.map { it.key }

    @Test
    fun `zone jitter at threshold does not flood alerts`() {
        val policy = SmartCaneAlertPolicy()
        val alerts = (0L until 50L).flatMap { tick ->
            val zone = if (tick % 2 == 0L) CaneZone.DANGER else CaneZone.WARN
            policy.evaluate(SmartCaneTelemetryState(connected, CaneDistancePacket(150, zone, tick.toInt())), tick * 100)
        }.filter { it.key == "obstacle_danger" }
        assertEquals(1, alerts.size)
    }

    @Test
    fun `still obstacle leaves room for voice commands but approaching one repeats`() {
        val policy = SmartCaneAlertPolicy()
        fun danger(mm: Int, now: Long) = policy.evaluate(
            SmartCaneTelemetryState(connected, CaneDistancePacket(mm, CaneZone.DANGER, 0)), now,
        ).any { it.key == "obstacle_danger" }
        assertTrue(danger(120, 0))
        val still = (1L..250L).filter { danger(if (it % 2 == 0L) 118 else 123, it * 100) }
        assertEquals(listOf(200L), still)
        assertTrue(danger(80, 25_100))
        policy.evaluate(SmartCaneTelemetryState(connected, CaneDistancePacket(900, CaneZone.CLEAR, 0)), 25_200)
        assertTrue(danger(140, 28_000))
    }

    @Test
    fun `link loss is announced once but requested disconnect stays silent`() {
        val policy = SmartCaneAlertPolicy()
        policy.evaluate(SmartCaneTelemetryState(connected), 0)
        assertEquals(listOf("ble_disconnected"), keys(policy.evaluate(SmartCaneTelemetryState(CaneConnectionState.Error("koptu")), 100)))
        assertTrue(policy.evaluate(SmartCaneTelemetryState(CaneConnectionState.Scanning), 200).isEmpty())
        policy.evaluate(SmartCaneTelemetryState(connected), 300)
        assertTrue(policy.evaluate(SmartCaneTelemetryState(CaneConnectionState.Disconnected), 400).isEmpty())
    }

    @Test
    fun `sensor already broken when connecting is announced`() {
        val events = SmartCaneAlertPolicy().evaluate(SmartCaneTelemetryState(connected, status = healthy.copy(sonarOk = false)), 0)
        assertTrue("sonar_fault" in keys(events))
    }

    @Test
    fun `missing measurement is never described as a clear path`() {
        val none = SmartCaneTelemetryState(connected, CaneDistancePacket(null, CaneZone.CLEAR, 1), status = healthy)
        assertEquals("Akıllı baston bağlı. Menzilde ölçüm yok.", describeCane(none))
        assertTrue(describeCane(none.copy(status = healthy.copy(sonarOk = false))).contains("sensörü yanıt vermiyor"))
    }

    @Test
    fun `cane priorities use safety ranks and oled hint fits the display`() {
        assertEquals(NavPriority.P0_ESP32_CRITICAL, CaneAlertPriority.CRITICAL.toNavPriority())
        assertEquals(NavPriority.P1_NEAR_OBSTACLE, CaneAlertPriority.HIGH.toNavPriority())
        assertEquals("40m SAGA DON", caneOledHint("Sağınızda", 47.9))
        assertTrue(caneOledHint("Sağ çaprazınızda", 99_999.0).length <= 21)
    }
}
