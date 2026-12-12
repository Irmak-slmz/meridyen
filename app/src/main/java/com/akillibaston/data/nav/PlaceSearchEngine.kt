package com.akillibaston.data.nav

import android.database.sqlite.SQLiteDatabase
import com.akillibaston.domain.nav.Place
import com.akillibaston.domain.nav.PoiNarrationContent
import com.akillibaston.domain.nav.TurkishNormalizer
import java.io.File

interface PlaceSearchEngine {
    fun search(query: String, limit: Int = 10): List<Place>
    fun searchNearby(latitude: Double, longitude: Double, query: String = "", radiusMeters: Double = 2_000.0, limit: Int = 10): List<Place>
    fun getAllNarratedPois(): List<Pair<Place, PoiNarrationContent>>
}

/**
 * Offline SQLite place & street search with Turkish character folding.
 * Uses Android's built-in SQLiteDatabase (zero extra dependencies).
 */
class SqlitePlaceRepository(sqliteFile: File) : PlaceSearchEngine, AutoCloseable {
    private val db: SQLiteDatabase = SQLiteDatabase.openDatabase(
        sqliteFile.absolutePath,
        null,
        SQLiteDatabase.OPEN_READONLY
    )

    override fun search(query: String, limit: Int): List<Place> {
        var norm = TurkishNormalizer.normalize(query)
        if (norm.isEmpty()) return emptyList()

        val intents = mapOf(
            "kafe" to ("food_drink" to listOf("cafe", "coffee")),
            "kahve" to ("food_drink" to listOf("cafe", "coffee")),
            "restoran" to ("food_drink" to listOf("restaurant", "fast_food")),
            "market" to ("shopping" to listOf("supermarket", "convenience")),
            "eczane" to ("health" to listOf("pharmacy")),
            "hastane" to ("health" to listOf("hospital")),
            "atm" to ("finance" to listOf("atm")),
            "tarihi" to ("tourism_culture" to emptyList())
        )
        val intent = intents.entries.firstOrNull { (token, _) -> norm.split(' ').contains(token) }
        if (intent != null) {
            val (category, subcategories) = intent.value
            val where = if (subcategories.isEmpty()) "category = ?" else
                "category = ? AND subcategory IN (${subcategories.joinToString(",") { "?" }})"
            val args = arrayOf(category, *subcategories.toTypedArray())
            val sql = "SELECT id, osm_id, name, name_norm, category, subcategory, lat, lon, nearest_node_idx, priority_score, has_narration FROM places WHERE $where ORDER BY priority_score DESC, id ASC LIMIT ?"
            return readPlaces(sql, args + limit.toString())
        }
        for (phrase in listOf("yakınımda", "yakınımdaki", "çevremdeki", "çevremde", "buraya yakın", "en yakın", "nerede", "bul", "göster", "arıyorum", "var mı")) {
            norm = norm.replace(TurkishNormalizer.normalize(phrase), " ").trim()
        }
        if (norm.isEmpty()) return emptyList()

        val sql = """
            SELECT id, osm_id, name, name_norm, category, subcategory,
                   lat, lon, nearest_node_idx, priority_score, has_narration
            FROM places
            WHERE name_norm LIKE ?
            ORDER BY priority_score DESC, id ASC
            LIMIT ?
        """.trimIndent()

        return readPlaces(sql, arrayOf("%$norm%", limit.toString()))
    }

    override fun searchNearby(latitude: Double, longitude: Double, query: String, radiusMeters: Double, limit: Int): List<Place> {
        val candidates = if (query.isBlank()) {
            val sql = "SELECT id, osm_id, name, name_norm, category, subcategory, lat, lon, nearest_node_idx, priority_score, has_narration FROM places WHERE category <> 'street' ORDER BY priority_score DESC"
            readPlaces(sql, emptyArray())
        } else search(query, 500)
        return candidates.map { place ->
            place to distanceMeters(latitude, longitude, place.lat, place.lon)
        }.filter { it.second <= radiusMeters }.sortedBy { it.second }.take(limit).map { it.first }
    }

    private fun readPlaces(sql: String, args: Array<String>): List<Place> {
        val results = mutableListOf<Place>()
        db.rawQuery(sql, args).use { cur ->
            while (cur.moveToNext()) {
                results.add(
                    Place(
                        id = cur.getLong(0),
                        osmId = cur.getLong(1),
                        name = cur.getString(2),
                        nameNorm = cur.getString(3),
                        category = cur.getString(4),
                        subcategory = cur.getString(5),
                        lat = cur.getDouble(6),
                        lon = cur.getDouble(7),
                        nearestNodeIdx = cur.getInt(8),
                        priorityScore = cur.getInt(9),
                        hasNarration = cur.getInt(10) == 1
                    )
                )
            }
        }
        return results
    }

    private fun distanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6_371_000.0
        val p1 = Math.toRadians(lat1)
        val p2 = Math.toRadians(lat2)
        val dp = Math.toRadians(lat2 - lat1)
        val dl = Math.toRadians(lon2 - lon1)
        val a = kotlin.math.sin(dp / 2).let { it * it } +
            kotlin.math.cos(p1) * kotlin.math.cos(p2) * kotlin.math.sin(dl / 2).let { it * it }
        return 2 * r * kotlin.math.atan2(kotlin.math.sqrt(a), kotlin.math.sqrt(1 - a))
    }

    override fun getAllNarratedPois(): List<Pair<Place, PoiNarrationContent>> {
        val sql = """
            SELECT p.id, p.osm_id, p.name, p.name_norm, p.category, p.subcategory,
                   p.lat, p.lon, p.nearest_node_idx, p.priority_score, p.has_narration,
                   n.short_text, n.detailed_text, n.source_title, n.source_url,
                   n.license, n.verified_by_human, n.short_audio, n.detailed_audio
            FROM places p
            INNER JOIN poi_narrations n ON n.place_id = p.id
            ORDER BY p.priority_score DESC, p.id ASC
        """.trimIndent()

        val list = mutableListOf<Pair<Place, PoiNarrationContent>>()
        db.rawQuery(sql, emptyArray()).use { cur ->
            while (cur.moveToNext()) {
                val place = Place(
                    id = cur.getLong(0),
                    osmId = cur.getLong(1),
                    name = cur.getString(2),
                    nameNorm = cur.getString(3),
                    category = cur.getString(4),
                    subcategory = cur.getString(5),
                    lat = cur.getDouble(6),
                    lon = cur.getDouble(7),
                    nearestNodeIdx = cur.getInt(8),
                    priorityScore = cur.getInt(9),
                    hasNarration = cur.getInt(10) == 1
                )
                val narration = PoiNarrationContent(
                    placeId = place.id,
                    shortText = cur.getString(11),
                    detailedText = cur.getString(12),
                    sourceTitle = cur.getString(13),
                    sourceUrl = cur.getString(14),
                    license = cur.getString(15),
                    verifiedByHuman = cur.getInt(16) == 1,
                    shortAudio = cur.getString(17),
                    detailedAudio = cur.getString(18)
                )
                list.add(place to narration)
            }
        }
        return list
    }

    override fun close() {
        db.close()
    }
}
