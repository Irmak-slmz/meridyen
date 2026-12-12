package com.smartcane.app.navigation

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.akillibaston.data.nav.CityPackManager
import com.akillibaston.domain.nav.Clock
import com.akillibaston.domain.nav.FeedbackArbiter
import com.akillibaston.domain.nav.PoiGuideEngine
import com.akillibaston.feature.navigation.NavigationSessionController
import com.akillibaston.feature.navigation.distanceToRouteMeters
import com.smartcane.app.data.navigation.OfflineCityRepository
import com.smartcane.app.domain.model.GeoPoint
import com.smartcane.app.domain.model.SavedRoute
import com.smartcane.app.data.repository.JsonSavedRouteRepository
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OfflineNavigationTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun packageSearchAndPythonVectors() = runBlocking {
        val city = OfflineCityRepository(context).openActive()
        assertEquals(4, city.manifest.packVersion)
        assertEquals(39171, city.graph.nodes.size)
        assertEquals(87622, city.graph.edges.size)
        assertEquals(311, city.points.count { it.historical })
        assertEquals(40, city.narrations.size)
        assertTrue(city.search("ÇİFTE MİNARELİ").any { it.name.contains("Medrese") })
        val fixture = context.assets.open("city-packs/erzurum-v4.zip").use { input ->
            ZipInputStream(input).use { zip ->
                generateSequence { zip.nextEntry }.first { it.name == "test_vectors.json" }
                JSONObject(zip.readBytes().decodeToString())
            }
        }
        val matches = fixture.getJSONArray("map_match_vectors")
        assertEquals(4, matches.length())
        for (i in 0 until matches.length()) {
            val expected = matches.getJSONObject(i)
            val actual = city.matcher.matchNearestNode(expected.getDouble("probe_lat"), expected.getDouble("probe_lon"))
            assertEquals(expected.getInt("expected_node_idx"), actual.nodeIdx)
            assertEquals(expected.getDouble("expected_dist_m"), actual.distanceM, 0.1)
        }
        val routes = fixture.getJSONArray("route_vectors")
        assertEquals(4, routes.length())
        for (i in 0 until routes.length()) {
            val expected = routes.getJSONObject(i)
            val actual = checkNotNull(city.router.route(expected.getInt("start_node"), expected.getInt("end_node"),
                expected.getBoolean("avoid_steps"), 90.0))
            assertEquals(expected.getDouble("total_distance_m"), actual.totalDistanceM, .11)
            assertEquals(expected.getDouble("total_cost_m"), actual.totalCostM, .11)
            val nodes = expected.getJSONArray("node_indices")
            assertEquals((0 until nodes.length()).map(nodes::getInt), actual.nodeIndices)
            if (actual.nodeIndices.size > 1) {
                val start = city.graph.nodes[actual.startNode]
                assertEquals(0.0, distanceToRouteMeters(city.graph, actual.nodeIndices, start.lat, start.lon), .001)
            }
        }
    }

    @Test fun corruptPackDoesNotReplaceValidPack() {
        val root = File(context.cacheDir, "pack-test-${System.nanoTime()}")
        try {
            val manager = CityPackManager(root)
            val installed = context.assets.open("city-packs/erzurum-v4.zip").use { manager.installFromZip(it).getOrThrow() }
            val invalid = ByteArrayOutputStream().apply {
                ZipOutputStream(this).use {
                    it.putNextEntry(ZipEntry("../outside-${root.name}"))
                    it.write(1)
                    it.closeEntry()
                }
            }
            assertTrue(manager.installFromZip(ByteArrayInputStream(invalid.toByteArray()), installed.packId).isFailure)
            assertTrue(manager.installFromZip(ByteArrayInputStream(byteArrayOf(1, 2, 3)), installed.packId).isFailure)
            assertEquals(installed, manager.verifyInstalledPack(File(root, installed.packId)).getOrThrow())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun savedRoutesSurviveRepositoryRecreation() = runBlocking {
        val name = "Instrumentation ${System.nanoTime()}"
        JsonSavedRouteRepository(context).save(SavedRoute(routeName = name, destinationName = "Erzurum",
            destination = GeoPoint(39.9, 41.2), origin = GeoPoint(39.91, 41.21), avoidSteps = true,
            createdAt = System.currentTimeMillis()))
        val reopened = JsonSavedRouteRepository(context)
        val saved = reopened.getAll().single { it.routeName == name }
        try {
            assertEquals("Erzurum", saved.destinationName)
            assertTrue(saved.avoidSteps)
        } finally {
            reopened.delete(saved.id)
        }
    }

    @Test fun reroutesFromAConnectedOffRouteNodeAndKeepsStairPreference() = runBlocking {
        val city = OfflineCityRepository(context).openActive()
        val clock = object : Clock {
            var elapsed = 0L
            override fun nowNs() = elapsed * 1_000_000
        }
        val controller = NavigationSessionController(city.graph, city.matcher, city.router,
            PoiGuideEngine(city.matcher, clock), FeedbackArbiter(clock), clock, emptyList())
        val target = city.points.first { it.place.name.contains("Çifte Minareli Medrese") }.place
        val origin = city.graph.nodes[26072]
        controller.startNavigation(origin.lat, origin.lon, 90.0, target, avoidSteps = true)
        val old = checkNotNull(controller.route)
        val next = checkNotNull(controller.nextStep)
        val off = city.graph.nodes.asSequence().filter { it.idx !in old.nodeIndices }.first {
            distanceToRouteMeters(city.graph, old.nodeIndices, it.lat, it.lon) in 35.0..200.0 &&
                com.akillibaston.domain.nav.GeoMath.haversineM(next.lat, next.lon, it.lat, it.lon) > 20
        }
        controller.onLocationUpdate(off.lat, off.lon, 90.0, 4f)
        assertEquals(old, controller.route)
        clock.elapsed = 11_000
        controller.onLocationUpdate(off.lat, off.lon, 90.0, 4f)
        val refreshed = checkNotNull(controller.route)
        assertEquals(off.idx, refreshed.startNode)
        assertEquals(city.router.route(off.idx, target.nearestNodeIdx, true, 90.0), refreshed)
    }
    @Test fun cannotRouteFromOutsideCity() = runBlocking {
        val city = OfflineCityRepository(context).openActive()
        val clock = object : Clock { override fun nowNs() = 0L }
        val controller = NavigationSessionController(city.graph, city.matcher, city.router,
            PoiGuideEngine(city.matcher, clock), FeedbackArbiter(clock), clock, emptyList())
        controller.startNavigation(0.0, 0.0, null, city.points.first().place)
        assertEquals(null, controller.route)
        assertNotNull(city.points.first().place)
    }
}


