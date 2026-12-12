package com.akillibaston.domain.nav

import java.util.PriorityQueue
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

object GeoMath {
    private const val EARTH_RADIUS_M = 6_371_000.0

    fun haversineM(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val p1 = Math.toRadians(lat1)
        val p2 = Math.toRadians(lat2)
        val dp = Math.toRadians(lat2 - lat1)
        val dl = Math.toRadians(lon2 - lon1)
        val a = sin(dp / 2.0) * sin(dp / 2.0) +
            cos(p1) * cos(p2) * sin(dl / 2.0) * sin(dl / 2.0)
        return 2.0 * EARTH_RADIUS_M * atan2(sqrt(a), sqrt(1.0 - a))
    }

    fun initialBearingDeg(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val p1 = Math.toRadians(lat1)
        val p2 = Math.toRadians(lat2)
        val dl = Math.toRadians(lon2 - lon1)
        val y = sin(dl) * cos(p2)
        val x = cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(dl)
        val deg = Math.toDegrees(atan2(y, x))
        return (deg + 360.0) % 360.0
    }

    fun bearingToClock(userHeadingDeg: Double, targetBearingDeg: Double): Int {
        val rel = (targetBearingDeg - userHeadingDeg + 360.0) % 360.0
        val hour = ((rel + 15.0) / 30.0).toInt() % 12
        return if (hour == 0) 12 else hour
    }

    fun relativeSideTr(userHeadingDeg: Double, targetBearingDeg: Double): String {
        val rel = (targetBearingDeg - userHeadingDeg + 360.0) % 360.0
        return when {
            rel < 22.5 || rel >= 337.5 -> "Önünüzde"
            rel < 67.5 -> "Sağ çaprazınızda"
            rel < 112.5 -> "Sağınızda"
            rel < 157.5 -> "Sağ arka çaprazınızda"
            rel < 202.5 -> "Arkanızda"
            rel < 247.5 -> "Sol arka çaprazınızda"
            rel < 292.5 -> "Solunuzda"
            else -> "Sol çaprazınızda"
        }
    }
}

data class MapMatchResult(
    val nodeIdx: Int,
    val distanceM: Double
)

class MapMatcher(private val graph: WalkGraph) {

    fun matchNearestNode(lat: Double, lon: Double, maxRing: Int = 4): MapMatchResult {
        val latSpan = max(1e-6, graph.maxLat - graph.minLat)
        val lonSpan = max(1e-6, graph.maxLon - graph.minLon)
        val r0 = min(graph.gridRows - 1, max(0, ((lat - graph.minLat) / latSpan * graph.gridRows).toInt()))
        val c0 = min(graph.gridCols - 1, max(0, ((lon - graph.minLon) / lonSpan * graph.gridCols).toInt()))

        var bestIdx = -1
        var bestDist = Double.POSITIVE_INFINITY

        for (ring in 0..maxRing) {
            for (r in max(0, r0 - ring)..min(graph.gridRows - 1, r0 + ring)) {
                for (c in max(0, c0 - ring)..min(graph.gridCols - 1, c0 + ring)) {
                    val cell = r * graph.gridCols + c
                    val start = graph.gridOffsets[cell]
                    val end = graph.gridOffsets[cell + 1]
                    for (k in start until end) {
                        val nidx = graph.gridNodes[k]
                        val nd = graph.nodes[nidx]
                        val d = GeoMath.haversineM(lat, lon, nd.lat, nd.lon)
                        if (d < bestDist) {
                            bestDist = d
                            bestIdx = nidx
                        }
                    }
                }
            }
            if (bestIdx != -1 && ring >= 1) break
        }

        if (bestIdx == -1) {
            for (nd in graph.nodes) {
                val d = GeoMath.haversineM(lat, lon, nd.lat, nd.lon)
                if (d < bestDist) {
                    bestDist = d
                    bestIdx = nd.idx
                }
            }
        }
        return MapMatchResult(bestIdx, bestDist)
    }

    fun isNearIntersectionOrCrossing(lat: Double, lon: Double, radiusM: Double = 15.0): Boolean {
        val m = matchNearestNode(lat, lon, maxRing = 2)
        if (m.nodeIdx < 0 || m.distanceM > radiusM) return false
        val flags = graph.nodes[m.nodeIdx].flags
        val hazardMask = EdgeAttr.CROSSING or EdgeAttr.TRAFFIC_SIGNALS or EdgeAttr.INTERSECTION
        return (flags and hazardMask) != 0
    }
}

object InstructionGenerator {
    fun formatDirectionalInstruction(
        direction: String,
        distanceM: Double,
        streetName: String,
        attrMask: Int
    ): String {
        val roundedDist = max(5, ((distanceM / 5.0).roundToInt() * 5))
        val cautions = mutableListOf<String>()
        if ((attrMask and EdgeAttr.TRAFFIC_SIGNALS) != 0) {
            cautions.add("ışıklı yaya geçidine dikkat edin")
        } else if ((attrMask and EdgeAttr.CROSSING) != 0) {
            cautions.add("yaya geçidine dikkat edin")
        }
        if ((attrMask and EdgeAttr.STEPS) != 0) {
            cautions.add("merdiven bulunuyor")
        }
        if ((attrMask and EdgeAttr.TACTILE_PAVING) != 0) {
            cautions.add("hissedilebilir yüzey mevcut")
        }

        val sb = StringBuilder("$direction, yaklaşık $roundedDist metre ileride")
        if (streetName.isNotEmpty()) {
            sb.append(", ").append(streetName)
        }
        if (cautions.isNotEmpty()) {
            val joined = cautions.joinToString(", ")
            sb.append(". ").append(joined.replaceFirstChar { it.uppercaseChar() })
        }
        sb.append(".")
        return sb.toString()
    }
}

class OfflineRouter(private val graph: WalkGraph) {

    private data class HeapEntry(val fScore: Double, val node: Int) : Comparable<HeapEntry> {
        override fun compareTo(other: HeapEntry): Int = fScore.compareTo(other.fScore)
    }

    fun route(
        startNode: Int,
        endNode: Int,
        avoidSteps: Boolean = false,
        initialHeadingDeg: Double? = null
    ): OfflineRoute? {
        if (startNode == endNode) {
            return OfflineRoute(startNode, endNode, 0.0, 0.0, listOf(startNode), emptyList())
        }

        val goal = graph.nodes[endNode]
        val hScale = 0.60
        val n = graph.nodes.size
        val gScore = DoubleArray(n) { Double.POSITIVE_INFINITY }
        val distAcc = DoubleArray(n) { 0.0 }
        val prevNode = IntArray(n) { -1 }
        val prevEdge = arrayOfNulls<GraphEdge>(n)
        val closed = BooleanArray(n)

        gScore[startNode] = 0.0
        val heap = PriorityQueue<HeapEntry>()
        heap.add(HeapEntry(0.0, startNode))

        while (heap.isNotEmpty()) {
            val cur = heap.remove().node
            if (closed[cur]) continue
            if (cur == endNode) {
                return reconstruct(
                    startNode = startNode,
                    endNode = endNode,
                    prevNode = prevNode,
                    prevEdge = prevEdge,
                    totalDist = distAcc[cur],
                    totalCost = gScore[cur],
                    initialHeadingDeg = initialHeadingDeg
                )
            }
            closed[cur] = true
            val curG = gScore[cur]

            for (edge in graph.neighbors(cur)) {
                val nxt = edge.v
                if (closed[nxt]) continue
                val stepCost = if (avoidSteps && (edge.attrMask and EdgeAttr.STEPS) != 0) {
                    edge.lengthM * 50.0
                } else {
                    edge.costM
                }
                val tentative = curG + stepCost
                if (tentative < gScore[nxt]) {
                    gScore[nxt] = tentative
                    distAcc[nxt] = distAcc[cur] + edge.lengthM
                    prevNode[nxt] = cur
                    prevEdge[nxt] = edge
                    val nxtNode = graph.nodes[nxt]
                    val h = GeoMath.haversineM(nxtNode.lat, nxtNode.lon, goal.lat, goal.lon) * hScale
                    heap.add(HeapEntry(tentative + h, nxt))
                }
            }
        }
        return null
    }

    private fun reconstruct(
        startNode: Int,
        endNode: Int,
        prevNode: IntArray,
        prevEdge: Array<GraphEdge?>,
        totalDist: Double,
        totalCost: Double,
        initialHeadingDeg: Double?
    ): OfflineRoute {
        val edgesRev = mutableListOf<GraphEdge>()
        val nodesRev = mutableListOf(endNode)
        var cur = endNode
        while (cur != startNode) {
            val edge = prevEdge[cur] ?: break
            edgesRev.add(edge)
            cur = prevNode[cur]
            nodesRev.add(cur)
        }
        val edges = edgesRev.asReversed()
        val nodes = nodesRev.asReversed()
        val steps = mutableListOf<RouteStep>()
        if (edges.isEmpty()) {
            return OfflineRoute(startNode, endNode, totalDist, totalCost, nodes, steps)
        }

        var curHeading = initialHeadingDeg ?: edges[0].bearingDeg.toDouble()
        var segStartU = edges[0].u
        var segDist = 0.0
        var segBearing = edges[0].bearingDeg
        var segName = graph.streetName(edges[0].nameIdx)
        var segAttr = edges[0].attrMask
        var segRtype = edges[0].roadType

        fun flushStep(endV: Int, headingBefore: Double): Double {
            val nd = graph.nodes[endV]
            val direction = GeoMath.relativeSideTr(headingBefore, segBearing.toDouble())
            val instr = InstructionGenerator.formatDirectionalInstruction(direction, segDist, segName, segAttr)
            steps.add(
                RouteStep(
                    fromNode = segStartU,
                    toNode = endV,
                    lat = nd.lat,
                    lon = nd.lon,
                    distanceM = round(segDist * 10.0) / 10.0,
                    bearingDeg = segBearing,
                    streetName = segName,
                    attrMask = segAttr,
                    roadType = segRtype,
                    instructionTr = instr
                )
            )
            return segBearing.toDouble()
        }

        val hazardBits = EdgeAttr.STEPS or EdgeAttr.CROSSING or EdgeAttr.TRAFFIC_SIGNALS
        for (edge in edges) {
            val ename = graph.streetName(edge.nameIdx)
            val angleDiff = abs((edge.bearingDeg - segBearing + 180) % 360 - 180)
            val hazardChange = ((edge.attrMask xor segAttr) and hazardBits) != 0
            val nameChange = ename.isNotEmpty() && segName.isNotEmpty() && ename != segName

            if (segDist > 0.0 && (angleDiff >= 35 || hazardChange || nameChange || segDist >= 80.0)) {
                curHeading = flushStep(edge.u, curHeading)
                segStartU = edge.u
                segDist = edge.lengthM
                segBearing = edge.bearingDeg
                segName = ename.ifEmpty { segName }
                segAttr = edge.attrMask
                segRtype = edge.roadType
            } else {
                segDist += edge.lengthM
                segAttr = segAttr or edge.attrMask
                if (segName.isEmpty() && ename.isNotEmpty()) {
                    segName = ename
                }
            }
        }
        flushStep(edges.last().v, curHeading)

        return OfflineRoute(
            startNode = startNode,
            endNode = endNode,
            totalDistanceM = round(totalDist * 10.0) / 10.0,
            totalCostM = round(totalCost * 10.0) / 10.0,
            nodeIndices = nodes,
            steps = steps
        )
    }
}

