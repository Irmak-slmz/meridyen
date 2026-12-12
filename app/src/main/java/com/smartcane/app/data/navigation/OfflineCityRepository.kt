package com.smartcane.app.data.navigation

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.akillibaston.data.nav.BinaryGraphLoader
import com.akillibaston.data.nav.CityPackManager
import com.akillibaston.data.nav.SqlitePlaceRepository
import com.akillibaston.domain.nav.CityPackManifest
import com.akillibaston.domain.nav.MapMatcher
import com.akillibaston.domain.nav.OfflineRouter
import com.akillibaston.domain.nav.Place
import com.akillibaston.domain.nav.PoiNarrationContent
import com.akillibaston.domain.nav.WalkGraph
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.InputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

data class CityPoint(val place: Place, val historical: Boolean)

class OfflineCity(
    val manifest: CityPackManifest,
    val graph: WalkGraph,
    val points: List<CityPoint>,
    val narrations: List<Pair<Place, PoiNarrationContent>>,
    private val database: File,
    val viewBounds: List<Double>,
    val coverageBounds: List<Double>,
) {
    val router = OfflineRouter(graph)
    val matcher = MapMatcher(graph)

    fun search(query: String): List<Place> =
        SqlitePlaceRepository(database).use { it.search(query, 30) }
}

@Singleton
class OfflineCityRepository @Inject constructor(@ApplicationContext private val context: Context) {
    private val root = File(context.filesDir, "city-packs")
    private val manager = CityPackManager(root)
    private val preferences = context.getSharedPreferences("navigation-packs", Context.MODE_PRIVATE)
    private val lock = Mutex()
    private var cached: OfflineCity? = null

    suspend fun openActive(): OfflineCity = withContext(Dispatchers.IO) {
        lock.withLock {
            cached?.let { return@withLock it }
            val bundled = File(root, BUNDLED_ID)
            if (!bundled.isDirectory) {
                context.assets.open("city-packs/erzurum-v4.zip").use { manager.installFromZip(it, BUNDLED_ID, ::validate).getOrThrow() }
            }
            val active = preferences.getString("active", null)
            readCity(File(root, active ?: BUNDLED_ID)).also { cached = it }
        }
    }

    suspend fun import(open: () -> InputStream): CityPackManifest = withContext(Dispatchers.IO) {
        lock.withLock { open().use { manager.installFromZip(it, validate = ::validate).getOrThrow() } }
    }

    suspend fun installUpdate(file: File, city: String, id: String, version: Int): CityPackManifest =
        withContext(Dispatchers.IO) {
            lock.withLock {
                file.inputStream().use {
                    manager.installFromZip(it) { dir, manifest ->
                        require(manifest.cityId == city && manifest.packId == id && manifest.packVersion == version)
                        validate(dir, manifest)
                    }.getOrThrow()
                }
            }
        }

    suspend fun installed(): List<CityPackManifest> = withContext(Dispatchers.IO) {
        lock.withLock {
            root.listFiles().orEmpty().filter { it.isDirectory && !it.name.startsWith('.') }
                .mapNotNull { manager.verifyInstalledPack(it).getOrNull() }
                .sortedWith(compareBy({ it.cityName }, { -it.packVersion }))
        }
    }

    suspend fun activate(id: String): OfflineCity = withContext(Dispatchers.IO) {
        lock.withLock {
            require(id.matches(Regex("[a-zA-Z0-9_-]{1,100}")))
            readCity(File(root, id)).also {
                check(preferences.edit().putString("active", id).commit())
                cached = it
            }
        }
    }

    suspend fun delete(id: String) = withContext(Dispatchers.IO) {
        lock.withLock {
            require(id.matches(Regex("[a-zA-Z0-9_-]{1,100}")) && id != BUNDLED_ID)
            require(id != cached?.manifest?.packId && id != preferences.getString("active", null))
            check(File(root, id).deleteRecursively())
        }
    }

    private fun readCity(dir: File): OfflineCity {
        val manifest = manager.verifyInstalledPack(dir).getOrThrow()
        val graph = loadGraph(dir)
        val database = File(dir, "places.sqlite")
        val points = readPoints(database, graph)
        val narrations = SqlitePlaceRepository(database).use { it.getAllNarratedPois() }
        val metadata = JSONObject(File(dir, "manifest.json").readText())
        val stats = metadata.getJSONObject("stats")
        require(stats.getInt("node_count") == graph.nodes.size && stats.getInt("edge_count") == graph.edges.size)
        val coverage = readBounds(metadata.getJSONArray("bbox"))
        val view = metadata.optJSONArray("map_view_bbox")?.let(::readBounds) ?: coverage
        return OfflineCity(manifest, graph, points, narrations, database, view, coverage)
    }

    private fun readBounds(values: org.json.JSONArray): List<Double> = (0..3).map { values.getDouble(it) }.also {
        require(it[0] in -90.0..90.0 && it[2] in -90.0..90.0 && it[1] in -180.0..180.0 && it[3] in -180.0..180.0)
        require(it[0] < it[2] && it[1] < it[3])
    }

    private fun validate(dir: File, manifest: CityPackManifest) {
        require(dir.isDirectory && manifest.packVersion > 0)
        val metadata = JSONObject(File(dir, "manifest.json").readText())
        readBounds(metadata.getJSONArray("bbox"))
        metadata.optJSONArray("map_view_bbox")?.let(::readBounds)
        val graph = loadGraph(dir)
        val stats = metadata.getJSONObject("stats")
        require(stats.getInt("node_count") == graph.nodes.size && stats.getInt("edge_count") == graph.edges.size)
        readPoints(File(dir, "places.sqlite"), graph)
        SqlitePlaceRepository(File(dir, "places.sqlite")).use { it.getAllNarratedPois() }
    }

    private fun loadGraph(dir: File): WalkGraph = BinaryGraphLoader.load(File(dir, "graph.bin")).also { graph ->
        require(graph.nodes.isNotEmpty() && graph.edges.isNotEmpty())
        require(graph.csrOffsets.first() == 0 && graph.csrOffsets.last() == graph.edges.size)
        require((1 until graph.csrOffsets.size).all { graph.csrOffsets[it] >= graph.csrOffsets[it - 1] })
        require(graph.edges.all { it.u in graph.nodes.indices && it.v in graph.nodes.indices && it.costM > 0 })
        require(graph.nodes.all { it.lat in -90.0..90.0 && it.lon in -180.0..180.0 })
    }

    private fun readPoints(file: File, graph: WalkGraph): List<CityPoint> =
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            db.rawQuery("PRAGMA quick_check", null).use { cursor ->
                require(cursor.moveToFirst() && cursor.getString(0) == "ok") { "Yer veritabanı okunamadı." }
            }
            db.rawQuery("SELECT COUNT(*) FROM places WHERE nearest_node_idx IS NULL OR nearest_node_idx < 0 OR nearest_node_idx >= ?", arrayOf(graph.nodes.size.toString())).use { cursor ->
                require(cursor.moveToFirst() && cursor.getInt(0) == 0) { "Grafik ve yer veritabanı eşleşmiyor." }
            }
            val sql = """
                SELECT id, osm_id, name, name_norm, category, subcategory, lat, lon,
                    nearest_node_idx, priority_score, has_narration, is_historical
                FROM places WHERE category <> 'street' ORDER BY priority_score DESC, id
            """.trimIndent()
            db.rawQuery(sql, null).use { cursor ->
                buildList {
                    while (cursor.moveToNext()) {
                        val place = Place(cursor.getLong(0), cursor.getLong(1), cursor.getString(2), cursor.getString(3),
                            cursor.getString(4), cursor.getString(5), cursor.getDouble(6), cursor.getDouble(7),
                            cursor.getInt(8), cursor.getInt(9), cursor.getInt(10) != 0)
                        require(place.lat in -90.0..90.0 && place.lon in -180.0..180.0)
                        add(CityPoint(place, cursor.getInt(11) != 0))
                    }
                }
            }
        }

    companion object {
        const val BUNDLED_ID = "erzurum_sehir_merkezi_v4"
    }
}


