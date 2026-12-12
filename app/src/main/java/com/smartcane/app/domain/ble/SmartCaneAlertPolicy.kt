package com.smartcane.app.domain.ble

import com.smartcane.app.data.ble.CaneConnectionState
import com.smartcane.app.data.ble.CaneZone
import com.smartcane.app.data.ble.SmartCaneTelemetryState
import kotlin.math.roundToInt

enum class CaneAlertPriority {
    CRITICAL,   // Acil düşme olayı -> diğer konuşmaları kesebilir
    HIGH,       // Çok yakın engel (<= dangerCm) veya donanım hatası
    NORMAL,     // Uyarı bölgesi girişi veya bağlantı durumu
}

data class CaneFeedbackEvent(
    val key: String,
    val priority: CaneAlertPriority,
    val messageTr: String,
    val interruptSpeech: Boolean = false
)

/**
 * 10 Hz gelen BLE telemetrisinin TTS ve altyazı akışını boğmasını önleyen deterministik politika.
 * ESP32 üzerindeki buzzer birincil yakın engel uyarısını verirken, uygulama tamamlayıcı sesli
 * uyarı ve acil düşme bildirimi üretir.
 */
class SmartCaneAlertPolicy(
    private val dangerCooldownMs: Long = 2_500L,
    /** Engel yaklaşmayı sürdürürken tekrar aralığı. */
    private val dangerRepeatMs: Long = 2_500L,
    /** Engel sabitken tekrar aralığı; sürekli konuşma mikrofonu kapalı tutmasın. */
    private val stillRepeatMs: Long = 20_000L,
    private val warnCooldownMs: Long = 5_000L,
    private val fallCooldownMs: Long = 8_000L,
    private val announceWarnZone: Boolean = false
) {
    private var wasConnected: Boolean = false
    private var prevZone: CaneZone = CaneZone.CLEAR
    private var prevFall: Boolean = false
    private var prevSonarOk: Boolean? = null
    private var prevImuOk: Boolean? = null

    private var lastDangerAtMs: Long = Long.MIN_VALUE / 4
    private var lastDangerSeenAtMs: Long = Long.MIN_VALUE / 4
    private var lastDangerMm: Int? = null
    private var lastWarnAtMs: Long = Long.MIN_VALUE / 4
    private var lastFallAtMs: Long = Long.MIN_VALUE / 4

    fun reset() {
        wasConnected = false
        prevZone = CaneZone.CLEAR
        prevFall = false
        prevSonarOk = null
        prevImuOk = null
        lastDangerAtMs = Long.MIN_VALUE / 4
        lastDangerSeenAtMs = Long.MIN_VALUE / 4
        lastDangerMm = null
        lastWarnAtMs = Long.MIN_VALUE / 4
        lastFallAtMs = Long.MIN_VALUE / 4
    }

    private companion object {
        const val ZONE_EXIT_MS = 1_500L
        const val CLOSER_MM = 20
    }

    fun evaluate(state: SmartCaneTelemetryState, nowMs: Long): List<CaneFeedbackEvent> {
        val events = mutableListOf<CaneFeedbackEvent>()
        val isConnected = state.connectionState is CaneConnectionState.Connected

        if (isConnected && !wasConnected) {
            wasConnected = true
            events += CaneFeedbackEvent(
                key = "ble_connected",
                priority = CaneAlertPriority.NORMAL,
                messageTr = "Akıllı baston bağlandı."
            )
        } else if (!isConnected && wasConnected) {
            wasConnected = false
            prevZone = CaneZone.CLEAR
            prevFall = false
            prevSonarOk = null
            prevImuOk = null
            // Kullanıcının kestiği veya arka planda bırakılan bağlantı arıza olarak duyurulmaz.
            if (state.connectionState == CaneConnectionState.Disconnected) return events
            events += CaneFeedbackEvent(
                key = "ble_disconnected",
                priority = CaneAlertPriority.HIGH,
                messageTr = "Baston bağlantısı kesildi."
            )
            return events
        }

        if (!isConnected) return events

        // 1) Acil düşme uyarısı (en yüksek öncelik)
        val status = state.status
        if (status != null) {
            if (status.fallDetected && (!prevFall || nowMs - lastFallAtMs >= fallCooldownMs)) {
                lastFallAtMs = nowMs
                events += CaneFeedbackEvent(
                    key = "fall_detected",
                    priority = CaneAlertPriority.CRITICAL,
                    messageTr = "Acil durum: Baston düşmesi algılandı!",
                    interruptSpeech = true
                )
            }
            prevFall = status.fallDetected

            if (prevSonarOk != false && !status.sonarOk) {
                events += CaneFeedbackEvent(
                    key = "sonar_fault",
                    priority = CaneAlertPriority.HIGH,
                    messageTr = "Baston mesafe sensörü yanıt vermiyor."
                )
            }
            prevSonarOk = status.sonarOk

            if (prevImuOk != false && !status.imuOk) {
                events += CaneFeedbackEvent(
                    key = "imu_fault",
                    priority = CaneAlertPriority.HIGH,
                    messageTr = "Baston hareket sensörü yanıt vermiyor."
                )
            }
            prevImuOk = status.imuOk
        }

        // 2) Yakın engel uyarısı (ESP32 buzzer'a ek sesli/altyazı tamamlayıcı uyarı)
        val dist = state.distance
        if (dist != null) {
            when (dist.zone) {
                CaneZone.DANGER -> {
                    // Eşikteki titreşim yeni bir engel sayılmaz.
                    val zoneEntered = nowMs - lastDangerSeenAtMs > ZONE_EXIT_MS
                    lastDangerSeenAtMs = nowMs
                    val announced = lastDangerMm
                    val closer = announced != null && dist.distanceMm != null && announced - dist.distanceMm >= CLOSER_MM
                    val interval = if (zoneEntered) dangerCooldownMs else if (closer) dangerRepeatMs else stillRepeatMs
                    if (nowMs - lastDangerAtMs >= interval) {
                        lastDangerAtMs = nowMs
                        lastDangerMm = dist.distanceMm
                        val cmText = dist.distanceCm?.roundToInt()?.let { "$it santimetre" } ?: "yakın"
                        events += CaneFeedbackEvent(
                            key = "obstacle_danger",
                            priority = CaneAlertPriority.HIGH,
                            messageTr = "Dikkat, önünüzde $cmText mesafede engel var."
                        )
                    }
                }

                CaneZone.WARN -> {
                    if (announceWarnZone && prevZone == CaneZone.CLEAR && nowMs - lastWarnAtMs >= warnCooldownMs) {
                        lastWarnAtMs = nowMs
                        val cmText = dist.distanceCm?.roundToInt()?.let { "$it santimetre" } ?: "yakın"
                        events += CaneFeedbackEvent(
                            key = "obstacle_warn",
                            priority = CaneAlertPriority.NORMAL,
                            messageTr = "Önde $cmText mesafede nesne algılandı."
                        )
                    }
                }

                CaneZone.CLEAR -> Unit
            }
            prevZone = dist.zone
        }

        return events
    }
}
