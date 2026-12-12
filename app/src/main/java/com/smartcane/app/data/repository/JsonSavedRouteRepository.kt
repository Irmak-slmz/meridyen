package com.smartcane.app.data.repository

import android.content.Context
import android.util.AtomicFile
import com.smartcane.app.domain.model.GeoPoint
import com.smartcane.app.domain.model.RouteWaypoint
import com.smartcane.app.domain.model.SavedRoute
import com.smartcane.app.domain.model.TravelMode
import com.smartcane.app.domain.repository.SavedRouteRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Atomic local route storage. A malformed file is reported and never replaced with empty data. */
@Singleton
class JsonSavedRouteRepository @Inject constructor(
    @ApplicationContext context: Context,
) : SavedRouteRepository {
    private val file = AtomicFile(File(context.filesDir, FILE_NAME))
    private val mutex = Mutex()

    override suspend fun getAll(): List<SavedRoute> = withContext(Dispatchers.IO) {
        mutex.withLock { readRoutes() }
    }

    override suspend fun save(route: SavedRoute) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val routes = readRoutes().toMutableList()
            val index = routes.indexOfFirst { it.id == route.id }
            if (index == -1) routes += route else routes[index] = route
            writeRoutes(routes)
        }
    }

    override suspend fun delete(id: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val routes = readRoutes()
            if (routes.any { it.id == id }) writeRoutes(routes.filterNot { it.id == id })
        }
    }

    private fun readRoutes(): List<SavedRoute> {
        val stream = try { file.openRead() } catch (error: IOException) {
            if (!File(file.baseFile.path).exists()) return emptyList() else throw error
        }
        return try {
            val text = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val array = JSONArray(text)
            (0 until array.length()).map { array.getJSONObject(it).toRoute() }
        } catch (error: Exception) {
            throw IOException("Kayıtlı rota dosyası okunamadı; özgün dosya korundu.", error)
        }
    }

    private fun writeRoutes(routes: List<SavedRoute>) {
        val array = JSONArray()
        routes.forEach { array.put(it.toJson()) }
        var output: java.io.FileOutputStream? = null
        try {
            output = file.startWrite()
            output.write(array.toString().toByteArray(Charsets.UTF_8))
            output.fd.sync()
            file.finishWrite(output)
        } catch (error: Exception) {
            if (output != null) file.failWrite(output)
            throw IOException("Kayıtlı rotalar yazılamadı.", error)
        }
    }

    private fun SavedRoute.toJson() = JSONObject().apply {
        put("id", id); put("route_name", routeName)
        put("origin", origin.toJson()); put("destination_name", destinationName)
        put("destination", destination.toJson()); put("travel_mode", travelMode.name)
        put("created_at", createdAt); put("updated_at", updatedAt); put("is_favorite", isFavorite); put("avoid_steps", avoidSteps)
        put("waypoints", JSONArray().also { array -> waypoints.forEach { array.put(JSONObject().apply {
            put("point", it.point.toJson()); put("instruction", it.instruction)
        }) } })
    }

    private fun GeoPoint.toJson() = JSONObject().put("latitude", latitude).put("longitude", longitude)

    private fun JSONObject.toRoute(): SavedRoute {
        val points = getJSONArray("waypoints")
        return SavedRoute(
            id = getString("id"), routeName = getString("route_name"), origin = getJSONObject("origin").toPoint(),
            destinationName = getString("destination_name"), destination = getJSONObject("destination").toPoint(),
            waypoints = (0 until points.length()).map { index -> points.getJSONObject(index).let {
                RouteWaypoint(it.getJSONObject("point").toPoint(), it.optString("instruction").takeUnless(String::isEmpty))
            } }, travelMode = TravelMode.valueOf(getString("travel_mode")), createdAt = getLong("created_at"),
            updatedAt = getLong("updated_at"), isFavorite = getBoolean("is_favorite"),
            avoidSteps = optBoolean("avoid_steps", false),
        )
    }

    private fun JSONObject.toPoint() = GeoPoint(getDouble("latitude"), getDouble("longitude"))

    private companion object { const val FILE_NAME = "saved-routes-v1.json" }
}

