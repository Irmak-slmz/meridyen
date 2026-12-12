package com.smartcane.app.navigation

import androidx.test.platform.app.InstrumentationRegistry
import com.smartcane.app.data.repository.JsonSavedRouteRepository
import com.smartcane.app.domain.model.GeoPoint
import com.smartcane.app.domain.model.RouteWaypoint
import com.smartcane.app.domain.model.SavedRoute
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SavedRoutePersistenceTest {
    @Test fun routeAndWaypointsSurviveRepositoryRecreation() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val repository = JsonSavedRouteRepository(context)
        val id = "instrumented-${System.currentTimeMillis()}"
        val route = SavedRoute(
            id = id,
            routeName = "Test route",
            origin = GeoPoint(39.90, 41.27),
            destinationName = "Test destination",
            destination = GeoPoint(39.91, 41.28),
            waypoints = listOf(RouteWaypoint(GeoPoint(39.905, 41.275), "Test waypoint")),
            createdAt = System.currentTimeMillis(),
            isFavorite = true,
        )
        try {
            repository.save(route)
            val reopened = JsonSavedRouteRepository(context).getAll().single { it.id == id }
            assertEquals(route, reopened)
        } finally {
            repository.delete(id)
            assertTrue(repository.getAll().none { it.id == id })
        }
    }
}
