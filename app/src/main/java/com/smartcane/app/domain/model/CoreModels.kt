package com.smartcane.app.domain.model

/**
 * Sonraki aşamalarda kullanılacak çekirdek domain modelleri.
 * Android tiplerine (RectF, Location vb.) bağımlı değildir.
 */

/** Normalize (0..1) koordinatlı sınırlayıcı kutu. */
data class BoundingBox(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    init {
        require(left.isFinite() && top.isFinite() && right.isFinite() && bottom.isFinite())
        require(left in 0f..1f && top in 0f..1f && right in 0f..1f && bottom in 0f..1f)
        require(left < right && top < bottom) { "Bounding box must have positive area." }
    }
}

data class DetectedObject(
    val classId: Int,
    val label: String,
    val confidence: Float,
    val boundingBox: BoundingBox,
    val timestamp: Long,
    val trackingId: Int? = null,
)

/**
 * ESP32'den gelen sensör paketi.
 * [distanceCm] null ise ultrasonik ölçüm geçersizdir (zaman aşımı / menzil dışı).
 * [deviceTimestamp] ESP32 saatidir; Android saatiyle doğrudan karşılaştırılmamalıdır.
 */
data class CaneSensorData(
    val distanceCm: Float?,
    val accelerationX: Float,
    val accelerationY: Float,
    val accelerationZ: Float,
    val gyroscopeX: Float,
    val gyroscopeY: Float,
    val gyroscopeZ: Float,
    val obstacleDetected: Boolean,
    val sequenceNumber: Long,
    val deviceTimestamp: Long,
    val receivedTimestamp: Long,
)

/** Yalnızca navigasyon/konum bağlamı içindir; engel algılamada kullanılmaz. */
data class LocationData(
    val latitude: Double,
    val longitude: Double,
    val accuracy: Float?,
    val speed: Float?,
    val bearing: Float?,
    val timestamp: Long,
)

enum class WarningPriority { CRITICAL, HIGH, NORMAL, INFORMATIONAL }

enum class WarningType { OBSTACLE, CONNECTION, OBJECT, NAVIGATION, SYSTEM }

enum class WarningSource { CANE, CAMERA, FUSION, GPS, SYSTEM }

data class Warning(
    val id: String,
    val type: WarningType,
    val message: String,
    val priority: WarningPriority,
    val source: WarningSource,
    val timestamp: Long,
    val expirationTime: Long,
) {
    fun isExpired(now: Long): Boolean = now >= expirationTime
}
