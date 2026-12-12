package com.smartcane.app.data.detection

import com.smartcane.app.domain.model.DetectionClass
import com.smartcane.app.domain.model.ObjectDetection

/** Debounces repeated frame detections and speaks one short phrase for newly eligible classes. */
class DetectionAnnouncementPolicy(
    private val minimumConfidence: Float = DemoModelConfig.yolo.confidenceThreshold,
    private val cooldownMillis: Long = DemoModelConfig.yolo.repeatCooldownMillis,
) {
    private val lastAnnouncedAt = mutableMapOf<String, Long>()

    init {
        require(minimumConfidence in 0f..1f)
        require(cooldownMillis >= 0L)
    }

    @Synchronized
    fun messageFor(detections: List<ObjectDetection>, nowMillis: Long): String? {
        val names = detections.asSequence()
            .filter { it.confidence >= minimumConfidence }
            .mapNotNull { detection ->
                val name = detection.displayName ?: legacySpokenName(detection.classId) ?: return@mapNotNull null
                val key = detection.displayName ?: "legacy-${detection.classId}"
                val last = lastAnnouncedAt[key]
                if (last != null && nowMillis - last < cooldownMillis) return@mapNotNull null
                key to name
            }
            .distinctBy { it.first }
            .toList()
        if (names.isEmpty()) return null
        names.forEach { (key, _) -> lastAnnouncedAt[key] = nowMillis }
        val spoken = when (names.size) {
            1 -> names.single().second
            2 -> "${names[0].second} ve ${names[1].second}"
            else -> names.dropLast(1).joinToString(", ") { it.second } + " ve ${names.last().second}"
        }
        return "Önünüzde $spoken var."
    }

    private fun legacySpokenName(id: Int): String? = when (DetectionClass.fromId(id)) {
        DetectionClass.PERSON -> "kişi"
        DetectionClass.CAR -> "araba"
        DetectionClass.BICYCLE -> "bisiklet"
        DetectionClass.MOTORCYCLE -> "motosiklet"
        DetectionClass.BOLLARD -> "baba"
        DetectionClass.TRASH_BIN -> "çöp kutusu"
        DetectionClass.POLE -> "direk"
        null -> null
    }
}
