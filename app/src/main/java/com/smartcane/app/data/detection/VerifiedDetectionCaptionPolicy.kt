package com.smartcane.app.data.detection

import com.akillibaston.domain.nav.NavPriority
import com.smartcane.app.data.caption.Caption
import com.smartcane.app.domain.model.ObjectDetection
import kotlin.math.abs
import kotlin.math.roundToInt

/** Consumes verified detector metadata. Missing track IDs fall back to class-level deduplication. */
internal class VerifiedDetectionCaptionPolicy(
    private val minimumConfidence: Float = DemoModelConfig.yolo.confidenceThreshold,
    private val cooldownMillis: Long = DemoModelConfig.yolo.repeatCooldownMillis,
) {
    private data class Observation(
        val classId: Int,
        val centerX: Float,
        val distance: Float?,
        val announcedAt: Long,
        val lastSeenAt: Long,
    )

    private val seen = mutableMapOf<String, Observation>()

    @Synchronized
    fun captionFor(detections: List<ObjectDetection>, now: Long): Caption? {
        seen.entries.removeAll { now - it.value.lastSeenAt >= cooldownMillis }
        val eligible = detections.asSequence()
            .filter { it.labelVerified && it.confidence >= minimumConfidence }
            .sortedByDescending { it.confidence }
            .distinctBy(::key)
            .filter { detection ->
                val key = key(detection)
                val previous = seen[key] ?: return@filter true
                seen[key] = previous.copy(lastSeenAt = now)
                now - previous.announcedAt >= cooldownMillis &&
                    (previous.classId != detection.classId ||
                        abs(previous.centerX - center(detection)) >= 0.25f ||
                        distanceChanged(previous.distance, detection.distanceMeters))
            }
            .toList().take(3)
        if (eligible.isEmpty()) return null
        eligible.forEach {
            seen[key(it)] = Observation(it.classId, center(it), it.distanceMeters, now, now)
        }
        val short = eligible.map { detection ->
            val position = when {
                center(detection) < 1f / 3 -> "Görüntünün solunda"
                center(detection) > 2f / 3 -> "Görüntünün sağında"
                else -> "Görüntünün ortasında"
            }
            val distance = detection.distanceMeters?.let { " yaklaşık ${it.roundToInt().coerceAtLeast(1)} metre uzaklıkta" }.orEmpty()
            "$position$distance ${detection.displayName} var."
        }
        val detailed = eligible.mapIndexed { index, detection ->
            "${short[index]} Model güveni yüzde ${(detection.confidence * 100).roundToInt()}."
        }
        return Caption(short.joinToString(" "), detailed.joinToString(" "), NavPriority.P2_CAMERA_OBJECT)
    }

    @Synchronized
    fun reset() = seen.clear()

    private fun key(detection: ObjectDetection): String =
        detection.trackId?.let { "track:$it" } ?: "class:${detection.classId}"

    private fun center(detection: ObjectDetection) = (detection.box.left + detection.box.right) * 0.5f

    private fun distanceChanged(previous: Float?, current: Float?): Boolean =
        if (previous != null && current != null) abs(previous - current) >= 1f else previous != current
}
