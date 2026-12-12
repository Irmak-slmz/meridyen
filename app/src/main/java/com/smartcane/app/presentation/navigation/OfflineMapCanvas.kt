package com.smartcane.app.presentation.navigation

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.akillibaston.domain.nav.GraphEdge
import com.akillibaston.domain.nav.OfflineRoute
import com.akillibaston.domain.nav.Place
import com.akillibaston.domain.nav.RoadType
import com.smartcane.app.data.navigation.OfflineCity
import com.smartcane.app.data.location.Position
import kotlin.math.cos
import kotlin.math.floor

internal data class MapCoordinate(val lat: Double, val lon: Double)

internal data class MapViewport(val center: MapCoordinate, val zoom: Double = 1.0) {
    fun move(center: MapCoordinate) = copy(center = center)
}

private const val CELL = .008

internal class RoadIndex(private val city: OfflineCity) {
    private val cells = mutableMapOf<Pair<Int, Int>, MutableList<GraphEdge>>()
    fun build(): RoadIndex {
        for (edge in city.graph.edges) {
            if (edge.u >= edge.v) continue
            val start = city.graph.nodes[edge.u]
            val end = city.graph.nodes[edge.v]
            for (r in cell(minOf(start.lat, end.lat))..cell(maxOf(start.lat, end.lat))) {
                for (c in cell(minOf(start.lon, end.lon))..cell(maxOf(start.lon, end.lon))) {
                    cells.getOrPut(r to c) { ArrayList() }.add(edge)
                }
            }
        }
        return this
    }

    fun visible(south: Double, west: Double, north: Double, east: Double): Set<GraphEdge> = buildSet {
        val graph = city.graph
        for (r in cell(maxOf(south, graph.minLat))..cell(minOf(north, graph.maxLat))) {
            for (c in cell(maxOf(west, graph.minLon))..cell(minOf(east, graph.maxLon))) {
                cells[r to c]?.let { addAll(it) }
            }
        }
    }

    private fun cell(degrees: Double) = floor(degrees / CELL).toInt()
}

@Composable
internal fun OfflineMapCanvas(
    city: OfflineCity,
    index: RoadIndex,
    viewport: MapViewport,
    onViewport: (MapViewport) -> Unit,
    position: Position?,
    target: Place?,
    route: OfflineRoute?,
) {
    var dimensions by remember { mutableStateOf(IntSize.Zero) }
    val longitudeScale = cos(Math.toRadians(viewport.center.lat)).coerceAtLeast(.2)
    val scale = dimensions.width.coerceAtLeast(1) / (city.viewBounds[3] - city.viewBounds[1]) * viewport.zoom / longitudeScale
    val latSpan = dimensions.height / scale / 2
    val lonSpan = dimensions.width / (scale * longitudeScale) / 2
    val roads = remember(index, viewport, dimensions) {
        index.visible(viewport.center.lat - latSpan, viewport.center.lon - lonSpan,
            viewport.center.lat + latSpan, viewport.center.lon + lonSpan)
    }
    val points = remember(city, viewport, dimensions) {
        city.points.filter { point ->
            val p = point.place
            (point.historical || viewport.zoom >= 2) &&
                p.lat in viewport.center.lat - latSpan..viewport.center.lat + latSpan &&
                p.lon in viewport.center.lon - lonSpan..viewport.center.lon + lonSpan
        }
    }
    fun project(lat: Double, lon: Double) = Offset(
        (dimensions.width / 2.0 + (lon - viewport.center.lon) * scale * longitudeScale).toFloat(),
        (dimensions.height / 2.0 - (lat - viewport.center.lat) * scale).toFloat(),
    )
    val lines = remember(roads, viewport, dimensions) {
        roads.groupBy { it.roadType }.mapValues { (_, group) ->
            Path().apply {
                for (edge in group) {
                    val start = city.graph.nodes[edge.u]
                    val end = city.graph.nodes[edge.v]
                    val a = project(start.lat, start.lon)
                    val b = project(end.lat, end.lon)
                    moveTo(a.x, a.y)
                    lineTo(b.x, b.y)
                }
            }
        }
    }
    val routeLine = remember(city, route, viewport, dimensions) {
        route?.let {
            Path().apply {
                it.nodeIndices.forEachIndexed { i, nodeIndex ->
                    val node = city.graph.nodes[nodeIndex]
                    val pt = project(node.lat, node.lon)
                    if (i == 0) moveTo(pt.x, pt.y) else lineTo(pt.x, pt.y)
                }
            }
        }
    }
    val currentViewport by androidx.compose.runtime.rememberUpdatedState(viewport)
    val currentScale by androidx.compose.runtime.rememberUpdatedState(scale)
    val currentLonScale by androidx.compose.runtime.rememberUpdatedState(longitudeScale)
    Canvas(
        Modifier.fillMaxWidth().height(290.dp).background(Color(0xFF102129))
            .onSizeChanged { dimensions = it }
            .pointerInput(city) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val view = currentViewport
                    onViewport(MapViewport(MapCoordinate(
                        (view.center.lat + pan.y / currentScale).coerceIn(city.graph.minLat - .1, city.graph.maxLat + .1),
                        (view.center.lon - pan.x / (currentScale * currentLonScale)).coerceIn(city.graph.minLon - .1, city.graph.maxLon + .1),
                    ), (view.zoom * zoom).coerceIn(.5, 80.0)))
                }
            }
            .semantics { contentDescription = "Çevrimdışı harita. Yer adlarına haritanın altındaki listeden erişebilirsiniz." },
    ) {
        lines.forEach { (type, path) ->
            val color = when (type) {
                RoadType.PEDESTRIAN, RoadType.PATH -> Color(0xFF69C4A4)
                RoadType.PRIMARY, RoadType.SECONDARY -> Color(0xFFC2ABB1)
                RoadType.STEPS -> Color(0xFFFACA75)
                else -> Color(0xFF728C98)
            }
            drawPath(path, color, style = Stroke(if (viewport.zoom > 8) 2.dp.toPx() else 1.dp.toPx()))
        }
        routeLine?.let { drawPath(it, Color(0xFF50DBFF), style = Stroke(4.dp.toPx())) }
        points.forEach {
            drawCircle(if (it.historical) Color(0xFFFACA75) else Color(0xFFB7D4E9),
                if (it.historical) 3.dp.toPx() else 2.dp.toPx(), project(it.place.lat, it.place.lon))
        }
        target?.let {
            drawCircle(Color(0xFFFFCD64), 7.dp.toPx(), project(it.lat, it.lon), style = Stroke(2.dp.toPx()))
        }
        position?.let {
            val center = project(it.latitude, it.longitude)
            val radius = (it.accuracy * scale / 111_320).toFloat()
            if (radius.isFinite()) drawCircle(Color(0x4459D9FF), radius, center)
            drawCircle(Color(0xFF59D9FF), 6.dp.toPx(), center)
        }
    }
}

