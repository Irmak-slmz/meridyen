package com.akillibaston.domain.nav

enum class AlertLevel { NONE, MEDIUM, HIGH, CRITICAL }

enum class Direction { LEFT, FRONT_LEFT, FRONT, FRONT_RIGHT, RIGHT }

fun Direction.spokenLabelTr(): String = when (this) {
    Direction.LEFT -> "Solunuzda"
    Direction.FRONT_LEFT -> "Sol çaprazınızda"
    Direction.FRONT -> "Önünüzde"
    Direction.FRONT_RIGHT -> "Sağ çaprazınızda"
    Direction.RIGHT -> "Sağınızda"
}

/** Feedback ranks put navigation ahead of ordinary camera detections. */
enum class NavPriority(val rank: Int, val defaultTtlMs: Long) {
    P0_ESP32_CRITICAL(0, 0L),
    P1_NEAR_OBSTACLE(1, 2_000L),
    P3_NAVIGATION(2, 5_000L),
    P2_CAMERA_OBJECT(3, 3_000L),
    P4_ASSISTANT_POI(4, 30_000L),
    /** Kullanıcıya verilen yanıtlar; uzun bir yol tarifi bitene kadar sırada beklemeli. */
    P5_SCREEN(5, 20_000L)
}

interface Clock {
    fun nowNs(): Long
    fun nowMs(): Long = nowNs() / 1_000_000L
}

sealed interface SpokenMessage {
    data class MetricDistance(val label: String?, val direction: Direction, val meters: Float) : SpokenMessage
    data class ApproxDistance(val label: String, val direction: Direction, val minM: Float, val maxM: Float) : SpokenMessage
    data class Approaching(val label: String, val direction: Direction) : SpokenMessage
    data class NavigationInstruction(
        val text: String,
        val directionText: String,
        val distanceMeters: Int,
        val streetName: String,
        val hasCrossing: Boolean,
        val hasSteps: Boolean
    ) : SpokenMessage
    data class PoiNarration(
        val placeId: Long,
        val placeName: String,
        val sideText: String,
        val text: String,
        val isDetailed: Boolean,
        val audioAssetPath: String?,
        val expandedText: String = text
    ) : SpokenMessage
    data class System(
        val key: String,
        val text: String,
        val detailedText: String = text,
        val automatic: Boolean = true,
        val manual: Boolean = false,
    ) : SpokenMessage
}

data class PrioritizedAlert(
    val id: String,
    val priority: NavPriority,
    val message: SpokenMessage,
    val createdNs: Long,
    val ttlMs: Long
)

object RoadType {
    const val PEDESTRIAN = 0
    const val RESIDENTIAL = 1
    const val TERTIARY = 2
    const val SECONDARY = 3
    const val PRIMARY = 4
    const val STEPS = 5
    const val PATH = 6
}

object EdgeAttr {
    const val STEPS = 1 shl 0
    const val CROSSING = 1 shl 1
    const val TRAFFIC_SIGNALS = 1 shl 2
    const val SIDEWALK = 1 shl 3
    const val TACTILE_PAVING = 1 shl 4
    const val LIT = 1 shl 5
    const val INTERSECTION = 1 shl 6
}

data class GraphNode(
    val idx: Int,
    val osmId: Long,
    val lat: Double,
    val lon: Double,
    val flags: Int
)

data class GraphEdge(
    val idx: Int,
    val u: Int,
    val v: Int,
    val lengthM: Double,
    val costM: Double,
    val bearingDeg: Int,
    val roadType: Int,
    val attrMask: Int,
    val nameIdx: Int
)

class WalkGraph(
    val minLat: Double,
    val minLon: Double,
    val maxLat: Double,
    val maxLon: Double,
    val nodes: List<GraphNode>,
    val edges: List<GraphEdge>,
    val csrOffsets: IntArray,
    val gridRows: Int,
    val gridCols: Int,
    val gridOffsets: IntArray,
    val gridNodes: IntArray,
    val streetNames: List<String>
) {
    fun streetName(nameIdx: Int): String =
        if (nameIdx in streetNames.indices) streetNames[nameIdx] else ""

    fun neighbors(nodeIdx: Int): List<GraphEdge> {
        val start = csrOffsets[nodeIdx]
        val end = csrOffsets[nodeIdx + 1]
        return edges.subList(start, end)
    }
}

data class Place(
    val id: Long,
    val osmId: Long,
    val name: String,
    val nameNorm: String,
    val category: String,
    val subcategory: String,
    val lat: Double,
    val lon: Double,
    val nearestNodeIdx: Int,
    val priorityScore: Int,
    val hasNarration: Boolean
)

data class PoiNarrationContent(
    val placeId: Long,
    val shortText: String,
    val detailedText: String,
    val sourceTitle: String,
    val sourceUrl: String,
    val license: String,
    val verifiedByHuman: Boolean,
    val shortAudio: String,
    val detailedAudio: String
)

data class RouteStep(
    val fromNode: Int,
    val toNode: Int,
    val lat: Double,
    val lon: Double,
    val distanceM: Double,
    val bearingDeg: Int,
    val streetName: String,
    val attrMask: Int,
    val roadType: Int,
    val instructionTr: String
)

data class OfflineRoute(
    val startNode: Int,
    val endNode: Int,
    val totalDistanceM: Double,
    val totalCostM: Double,
    val nodeIndices: List<Int>,
    val steps: List<RouteStep>
)

data class CityPackManifest(
    val packId: String,
    val packVersion: Int,
    val cityId: String,
    val cityName: String,
    val osmDataTimestamp: String,
    val mapAttribution: String,
    val wikiAttribution: String,
    val sha256: Map<String, String>
)
