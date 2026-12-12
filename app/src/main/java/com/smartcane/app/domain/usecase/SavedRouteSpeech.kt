package com.smartcane.app.domain.usecase

import com.akillibaston.domain.nav.TurkishNormalizer
import com.smartcane.app.domain.model.SavedRoute

/** Sesle okunabilecek ve numarayla seçilebilecek en fazla seçenek. */
const val MAX_SPOKEN_ROUTES = 10

fun describeSavedRoutes(routes: List<SavedRoute>): String {
    if (routes.isEmpty()) {
        return "Henüz kayıtlı rotanız yok. Bir yere git dedikten sonra rotayı kaydet diyebilirsiniz."
    }
    val items = routes.take(MAX_SPOKEN_ROUTES).mapIndexed { index, route ->
        val goal = if (route.routeName.equals(route.destinationName, ignoreCase = true)) "" else ", hedef ${route.destinationName}"
        "${index + 1}: ${route.routeName}$goal."
    }
    val rest = if (routes.size > MAX_SPOKEN_ROUTES) " İlk $MAX_SPOKEN_ROUTES rota okundu." else ""
    return "${routes.size} kayıtlı rotanız var. ${items.joinToString(" ")}$rest Başlatmak için numarasını söyleyin, örneğin birinciyi başlat."
}

/** Önce tam ad, sonra içinde geçen ad; hem rota adına hem hedef adına bakar. */
fun matchSavedRoutes(routes: List<SavedRoute>, query: String): List<SavedRoute> {
    val wanted = spokenNameCandidates(query)
    fun names(route: SavedRoute) = listOf(route.routeName, route.destinationName)
        .map { TurkishNormalizer.normalize(it).removeSuffix(" rotasi") }
    for (name in wanted) {
        val aliases = if (name == "is") setOf("is", "is yeri") else setOf(name)
        routes.filter { route -> names(route).any { it in aliases } }.takeIf { it.isNotEmpty() }?.let { return it }
    }
    for (name in wanted.filter { it.length >= 3 }) {
        routes.filter { route -> names(route).any { name in it } }.takeIf { it.isNotEmpty() }?.let { return it }
    }
    return emptyList()
}

/** Konuşma tanıma kesme işaretini düşürebildiği için yönelme ve belirtme ekleri ayrıca soyulur. */
fun spokenNameCandidates(query: String): List<String> {
    val name = TurkishNormalizer.normalize(query)
    return (listOf(name) + SUFFIXES.filter(name::endsWith).map { name.removeSuffix(it).trim() })
        .filter { it.length >= 2 }.distinct()
}

/** Konuşma tanımanın bir iki harf yanlış duyduğu adı en yakın gerçek ada eşler; belirsizse boş döner. */
fun closestSpokenName(names: Collection<String>, query: String): String? {
    val wanted = spokenNameCandidates(query).filter { it.length >= 6 }
    val scored = names.distinct().mapNotNull { name ->
        val normalized = TurkishNormalizer.normalize(name)
        val distance = wanted.filter { kotlin.math.abs(it.length - normalized.length) <= 3 }
            .minOfOrNull { editDistance(it, normalized) } ?: return@mapNotNull null
        if (distance <= normalized.length / 6) name to distance else null
    }
    val best = scored.minByOrNull { it.second } ?: return null
    return best.first.takeIf { scored.count { it.second == best.second } == 1 }
}

private fun editDistance(a: String, b: String): Int {
    var previous = IntArray(b.length + 1) { it }
    for (i in a.indices) {
        val current = IntArray(b.length + 1)
        current[0] = i + 1
        for (j in b.indices) {
            current[j + 1] = minOf(current[j] + 1, previous[j + 1] + 1, previous[j] + if (a[i] == b[j]) 0 else 1)
        }
        previous = current
    }
    return previous[b.length]
}

private val SUFFIXES = listOf("sine", "sina", "ye", "ya", "ne", "na", "yi", "yu", "ni", "nu", "e", "a", "i", "u")
