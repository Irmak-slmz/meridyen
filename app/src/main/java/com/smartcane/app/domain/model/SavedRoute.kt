package com.smartcane.app.domain.model

import java.util.UUID

enum class TravelMode { WALKING }

data class GeoPoint(val latitude: Double, val longitude: Double) {
    init {
        require(latitude.isFinite() && latitude in -90.0..90.0)
        require(longitude.isFinite() && longitude in -180.0..180.0)
    }
}

data class RouteWaypoint(val point: GeoPoint, val instruction: String? = null)

/** Persisted route intent; calculated distance/duration are deliberately not stored as estimates. */
data class SavedRoute(
    val id: String = UUID.randomUUID().toString(),
    val routeName: String,
    val origin: GeoPoint,
    val destinationName: String,
    val destination: GeoPoint,
    val waypoints: List<RouteWaypoint> = emptyList(),
    val travelMode: TravelMode = TravelMode.WALKING,
    val createdAt: Long,
    val updatedAt: Long = createdAt,
    val isFavorite: Boolean = false,
    val avoidSteps: Boolean = false,
) {
    init {
        require(id.isNotBlank())
        require(routeName.isNotBlank())
        require(destinationName.isNotBlank())
        require(createdAt >= 0 && updatedAt >= createdAt)
    }
}

