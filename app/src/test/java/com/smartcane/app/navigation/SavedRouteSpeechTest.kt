package com.smartcane.app.navigation

import com.smartcane.app.domain.model.GeoPoint
import com.smartcane.app.domain.model.SavedRoute
import com.smartcane.app.domain.usecase.closestSpokenName
import com.smartcane.app.domain.usecase.describeSavedRoutes
import com.smartcane.app.domain.usecase.matchSavedRoutes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SavedRouteSpeechTest {
    private fun route(name: String, goal: String) = SavedRoute(
        routeName = name, destinationName = goal, origin = GeoPoint(39.9, 41.2), destination = GeoPoint(39.91, 41.27), createdAt = 1,
    )
    private val home = route("Ev", "Lalapaşa Camii")
    private val work = route("İş yeri", "Çifte Minareli Medrese")
    private val museum = route("Yakutiye Medresesi", "Yakutiye Medresesi")
    private val all = listOf(home, work, museum)

    @Test fun readsNumberedRoutesWithoutRepeatingIdenticalNames() {
        val text = describeSavedRoutes(all)
        assertTrue(text.startsWith("3 kayıtlı rotanız var. 1: Ev, hedef Lalapaşa Camii. 2: İş yeri, hedef Çifte Minareli Medrese. 3: Yakutiye Medresesi."))
        assertTrue(text.contains("birinciyi başlat"))
        assertTrue(describeSavedRoutes(emptyList()).startsWith("Henüz kayıtlı rotanız yok."))
    }

    @Test fun misheardPlaceNamesResolveOnlyWhenUnambiguous() {
        val names = listOf("Çifte Minareli Medrese", "Yakutiye Medresesi", "Lalapaşa Camii")
        assertEquals("Çifte Minareli Medrese", closestSpokenName(names, "çifte minaresi medreseye"))
        assertEquals(null, closestSpokenName(names, "havalimanı"))
        assertEquals(null, closestSpokenName(listOf("Kazım Parkı", "Nazım Parkı"), "lazım parkı"))
    }

    @Test fun matchesSpokenNamesWithAndWithoutCaseSuffixes() {
        assertEquals(listOf(home), matchSavedRoutes(all, "ev"))
        assertEquals(listOf(work), matchSavedRoutes(all, "is"))
        assertEquals(listOf(museum), matchSavedRoutes(all, "yakutiye medresesine"))
        assertEquals(listOf(work, museum), matchSavedRoutes(all, "medrese"))
        assertTrue(matchSavedRoutes(all, "havalimanı").isEmpty())
    }
}
