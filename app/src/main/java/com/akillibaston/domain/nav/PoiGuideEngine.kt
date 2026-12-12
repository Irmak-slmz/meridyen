package com.akillibaston.domain.nav

/**
 * Proximity + orientation-triggered historical POI guide engine.
 * - Triggers within [triggerRadiusM] (40..60 m, default 55 m)
 * - Suppresses narration when GPS accuracy > 20 m or near crossings/intersections
 * - Enforces one-shot cooldown per POI and supports "Daha fazla" detailed layer
 */
class PoiGuideEngine(
    private val mapMatcher: MapMatcher,
    private val clock: Clock,
    private val triggerRadiusM: Double = 55.0,
    private val cooldownMs: Long = 300_000L
) {
    private val lastTriggeredMs = mutableMapOf<Long, Long>()
    private var lastAnnouncedPoi: Pair<Place, PoiNarrationContent>? = null

    fun evaluatePosition(
        lat: Double,
        lon: Double,
        headingDeg: Double,
        gpsAccuracyM: Float,
        candidates: List<Pair<Place, PoiNarrationContent>>
    ): PrioritizedAlert? {
        if (gpsAccuracyM > 20f) return null
        if (mapMatcher.isNearIntersectionOrCrossing(lat, lon, radiusM = 15.0)) return null

        val nowMs = clock.nowMs()
        var best: Triple<Place, PoiNarrationContent, Double>? = null

        for ((place, content) in candidates) {
            val prev = lastTriggeredMs[place.id]
            if (prev != null && (nowMs - prev) < cooldownMs) continue

            val dist = GeoMath.haversineM(lat, lon, place.lat, place.lon)
            if (dist <= triggerRadiusM) {
                if (best == null || dist < best.third) {
                    best = Triple(place, content, dist)
                }
            }
        }

        val chosen = best ?: return null
        val (place, content, dist) = chosen
        lastTriggeredMs[place.id] = nowMs
        lastAnnouncedPoi = place to content

        val bearing = GeoMath.initialBearingDeg(lat, lon, place.lat, place.lon)
        val side = GeoMath.relativeSideTr(headingDeg, bearing)
        val roundedM = ((dist / 5.0).toInt() * 5).coerceAtLeast(5)
        val spokenText = "$side ${place.name}, yaklaşık $roundedM metre. ${content.shortText}"

        return PrioritizedAlert(
            id = "poi_short_${place.id}_$nowMs",
            priority = NavPriority.P4_ASSISTANT_POI,
            message = SpokenMessage.PoiNarration(
                placeId = place.id,
                placeName = place.name,
                sideText = side,
                text = spokenText,
                isDetailed = false,
                audioAssetPath = content.shortAudio.ifEmpty { null },
                expandedText = "$side ${place.name}, yaklaşık $roundedM metre. ${content.detailedText}"
            ),
            createdNs = clock.nowNs(),
            ttlMs = NavPriority.P4_ASSISTANT_POI.defaultTtlMs
        )
    }

    /** Triggered by voice command "Daha fazla" / "Detaylı anlat". */
    fun requestDetailForLastPoi(): PrioritizedAlert? {
        val (place, content) = lastAnnouncedPoi ?: return null
        val nowMs = clock.nowMs()
        return PrioritizedAlert(
            id = "poi_detail_${place.id}_$nowMs",
            priority = NavPriority.P4_ASSISTANT_POI,
            message = SpokenMessage.PoiNarration(
                placeId = place.id,
                placeName = place.name,
                sideText = "",
                text = content.detailedText,
                isDetailed = true,
                audioAssetPath = content.detailedAudio.ifEmpty { null }
            ),
            createdNs = clock.nowNs(),
            ttlMs = NavPriority.P4_ASSISTANT_POI.defaultTtlMs
        )
    }

    fun resetSession() {
        lastTriggeredMs.clear()
        lastAnnouncedPoi = null
    }
}
