package com.akillibaston.feature.navigation

import com.akillibaston.domain.nav.Clock
import com.akillibaston.domain.nav.FeedbackArbiter
import com.akillibaston.domain.nav.GeoMath
import com.akillibaston.domain.nav.InstructionGenerator
import com.akillibaston.domain.nav.MapMatcher
import com.akillibaston.domain.nav.NavPriority
import com.akillibaston.domain.nav.OfflineRoute
import com.akillibaston.domain.nav.OfflineRouter
import com.akillibaston.domain.nav.Place
import com.akillibaston.domain.nav.PoiGuideEngine
import com.akillibaston.domain.nav.PoiNarrationContent
import com.akillibaston.domain.nav.PrioritizedAlert
import com.akillibaston.domain.nav.SpokenMessage
import com.akillibaston.domain.nav.WalkGraph

/**
 * Coordinates offline A* routing, GPS accuracy filtering (PDF 11B),
 * off-route local recomputation (>25 m for 10 s), and POI Guide narration.
 *
 * Designed to run inside WalkSessionService when the `location` FGS type is active.
 */
class NavigationSessionController(
    private val graph: WalkGraph,
    private val mapMatcher: MapMatcher,
    private val router: OfflineRouter,
    private val poiGuide: PoiGuideEngine,
    private val arbiter: FeedbackArbiter,
    private val clock: Clock,
    private val narratedPois: List<Pair<Place, PoiNarrationContent>>
) {
    private var activeRoute: OfflineRoute? = null
    private var targetPlace: Place? = null
    private var currentStepIdx: Int = 0
    private var avoidStepsForRoute = false
    private var awaitingHeading = false
    val route: OfflineRoute? get() = activeRoute
    val nextStep get() = activeRoute?.steps?.getOrNull(currentStepIdx)

    fun stop() {
        activeRoute = null
        targetPlace = null
        currentStepIdx = 0
        offRouteStartMs = null
        awaitingHeading = false
        poiGuide.resetSession()
    }

    fun remainingMeters(lat: Double, lon: Double): Double? {
        val route = activeRoute ?: return null
        val step = nextStep ?: return 0.0
        return GeoMath.haversineM(lat, lon, step.lat, step.lon) +
            route.steps.drop(currentStepIdx + 1).sumOf { it.distanceM }
    }
    private var offRouteStartMs: Long? = null
    private var lastGpsWarningMs: Long = 0L

    fun startNavigation(
        userLat: Double,
        userLon: Double,
        userHeadingDeg: Double?,
        destination: Place,
        avoidSteps: Boolean = false
    ): FeedbackArbiter.ArbiterAction? {
        val startMatch = mapMatcher.matchNearestNode(userLat, userLon)
        if (startMatch.distanceM > 65 || destination.nearestNodeIdx !in graph.nodes.indices) return null
        val end = graph.nodes[destination.nearestNodeIdx]
        if (GeoMath.haversineM(end.lat, end.lon, destination.lat, destination.lon) > 75) return null
        val route = router.route(
            startNode = startMatch.nodeIdx,
            endNode = destination.nearestNodeIdx,
            avoidSteps = avoidSteps,
            initialHeadingDeg = userHeadingDeg ?: 0.0
        ) ?: return null

        avoidStepsForRoute = avoidSteps
        activeRoute = route
        targetPlace = destination
        currentStepIdx = 0
        offRouteStartMs = null

        val first = route.steps.firstOrNull()
        awaitingHeading = first != null && userHeadingDeg == null
        val firstDirection = if (userHeadingDeg != null && first != null) GeoMath.relativeSideTr(userHeadingDeg, first.bearingDeg.toDouble()) else ""
        val alert = PrioritizedAlert(
            id = "nav_start_${clock.nowMs()}",
            priority = NavPriority.P3_NAVIGATION,
            message = SpokenMessage.NavigationInstruction(
                text = when {
                    first == null -> "${destination.name} yakınındasınız."
                    userHeadingDeg == null -> "${destination.name} için rota oluşturuldu. Yön bilgisi bekleniyor."
                    else -> "${destination.name} rotası başlatıldı. ${first.instructionTr}"
                },
                directionText = firstDirection,
                distanceMeters = first?.distanceM?.toInt() ?: 0,
                streetName = first?.streetName.orEmpty(),
                hasCrossing = false,
                hasSteps = false
            ),
            createdNs = clock.nowNs(),
            ttlMs = NavPriority.P3_NAVIGATION.defaultTtlMs
        )
        return arbiter.submit(alert)
    }

    fun onLocationUpdate(
        lat: Double,
        lon: Double,
        headingDeg: Double?,
        accuracyM: Float
    ): List<FeedbackArbiter.ArbiterAction> {
        val actions = mutableListOf<FeedbackArbiter.ArbiterAction>()
        val nowMs = clock.nowMs()

        // PDF Section 11B: > 50 m pauses navigation; > 20 m suppresses turn guidance
        if (accuracyM > 50f) {
            if (nowMs - lastGpsWarningMs > 60_000L) {
                lastGpsWarningMs = nowMs
                actions += arbiter.submit(
                    PrioritizedAlert(
                        id = "gps_pause_$nowMs",
                        priority = NavPriority.P3_NAVIGATION,
                        message = SpokenMessage.System("gps_paused", "Konum doğruluğu düşük, navigasyon duraklatıldı."),
                        createdNs = clock.nowNs(),
                        ttlMs = 5_000L
                    )
                )
            }
            return actions
        }

        if (accuracyM > 20f) {
            if (nowMs - lastGpsWarningMs > 60_000L) {
                lastGpsWarningMs = nowMs
                actions += arbiter.submit(
                    PrioritizedAlert(
                        id = "gps_uncertain_$nowMs",
                        priority = NavPriority.P3_NAVIGATION,
                        message = SpokenMessage.System("gps_uncertain", "Konum belirsiz."),
                        createdNs = clock.nowNs(),
                        ttlMs = 5_000L
                    )
                )
            }
            return actions
        }

        // 1. Evaluate active route progress & local offline re-routing
        val route = activeRoute
        val dest = targetPlace
        if (route != null && dest != null && currentStepIdx < route.steps.size) {
            val step = route.steps[currentStepIdx]
            val distToStepEnd = GeoMath.haversineM(lat, lon, step.lat, step.lon)
            if (distToStepEnd <= 12.0) {
                currentStepIdx++
                awaitingHeading = headingDeg == null
                if (currentStepIdx >= route.steps.size) {
                    actions += arbiter.submit(
                        PrioritizedAlert(
                            id = "nav_arrived_$nowMs",
                            priority = NavPriority.P3_NAVIGATION,
                            message = SpokenMessage.System("arrived", "${dest.name} hedefine ulaştınız."),
                            createdNs = clock.nowNs(),
                            ttlMs = 5_000L
                        )
                    )
                    activeRoute = null
                } else if (headingDeg != null) {
                    awaitingHeading = false
                    val nextStep = route.steps[currentStepIdx]
                    val direction = GeoMath.relativeSideTr(headingDeg, nextStep.bearingDeg.toDouble())
                    val txt = InstructionGenerator.formatDirectionalInstruction(
                        direction, nextStep.distanceM, nextStep.streetName, nextStep.attrMask
                    )
                    actions += arbiter.submit(
                        PrioritizedAlert(
                            id = "nav_step_${currentStepIdx}_$nowMs",
                            priority = NavPriority.P3_NAVIGATION,
                            message = SpokenMessage.NavigationInstruction(
                                text = txt,
                                directionText = direction,
                                distanceMeters = nextStep.distanceM.toInt(),
                                streetName = nextStep.streetName,
                                hasCrossing = false,
                                hasSteps = false
                            ),
                            createdNs = clock.nowNs(),
                            ttlMs = 5_000L
                        )
                    )
                }
            } else {
                if (headingDeg != null && awaitingHeading) {
                    awaitingHeading = false
                    val direction = GeoMath.relativeSideTr(headingDeg, step.bearingDeg.toDouble())
                    val text = InstructionGenerator.formatDirectionalInstruction(direction, distToStepEnd, step.streetName, step.attrMask)
                    actions += arbiter.submit(PrioritizedAlert(
                        "nav_heading_$nowMs", NavPriority.P3_NAVIGATION, SpokenMessage.System("heading", text),
                        clock.nowNs(), NavPriority.P3_NAVIGATION.defaultTtlMs,
                    ))
                }
                if (distanceToRouteMeters(graph, route.nodeIndices, lat, lon) > 25.0) {
                    val started = offRouteStartMs ?: nowMs.also { offRouteStartMs = it }
                    if (nowMs - started >= 10_000L) {
                        offRouteStartMs = null
                        startNavigation(lat, lon, headingDeg, dest, avoidStepsForRoute)?.let { actions += it }
                    }
                } else {
                    offRouteStartMs = null
                }
            }
        }

        // 2. Evaluate historical POI proximity (P4)
        if (headingDeg != null) poiGuide.evaluatePosition(lat, lon, headingDeg, accuracyM, narratedPois)?.let { poiAlert ->
            actions += arbiter.submit(poiAlert)
        }

        return actions
    }

    fun onDetailRequested(): FeedbackArbiter.ArbiterAction? =
        poiGuide.requestDetailForLastPoi()?.let { arbiter.submit(it) }
}

/** Minimum distance to a route segment in a local metre projection. */
internal fun distanceToRouteMeters(graph: WalkGraph, indices: List<Int>, lat: Double, lon: Double): Double {
    val xScale = 111_320.0 * kotlin.math.cos(Math.toRadians(lat))
    val yScale = 111_320.0
    var best = Double.POSITIVE_INFINITY
    for (index in 1 until indices.size) {
        val a = graph.nodes[indices[index - 1]]
        val b = graph.nodes[indices[index]]
        val ax = (a.lon - lon) * xScale
        val ay = (a.lat - lat) * yScale
        val dx = (b.lon - a.lon) * xScale
        val dy = (b.lat - a.lat) * yScale
        val lengthSquared = dx * dx + dy * dy
        val fraction = if (lengthSquared == 0.0) 0.0 else (-(ax * dx + ay * dy) / lengthSquared).coerceIn(0.0, 1.0)
        best = minOf(best, kotlin.math.hypot(ax + fraction * dx, ay + fraction * dy))
    }
    return best
}

