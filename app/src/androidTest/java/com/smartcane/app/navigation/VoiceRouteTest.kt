package com.smartcane.app.navigation

import android.Manifest
import android.os.ParcelFileDescriptor
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.smartcane.app.CameraPermissionRule
import com.smartcane.app.MainActivity
import com.smartcane.app.domain.model.GeoPoint
import com.smartcane.app.domain.model.SavedRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** `-e geo true` ve Erzurum içindeki emülatör konumuyla çalıştırılırsa rotanın başladığını da doğrular. */
@RunWith(AndroidJUnit4::class)
class VoiceRouteTest {
    @get:Rule(order = 0) val permissions = CameraPermissionRule()
    @get:Rule(order = 1) val ui = createAndroidComposeRule<MainActivity>()
    private val geo = InstrumentationRegistry.getArguments().getString("geo") == "true"
    private val map get() = ui.activity.map
    private fun caption() = ui.activity.audio.captions.state.value.current?.shortText.orEmpty()
    private fun say(text: String) = ui.runOnIdle { ui.activity.hear(listOf("anlamsız", text)) }
    private fun await(what: String, condition: () -> Boolean) = try {
        ui.waitUntil(60_000, condition)
    } catch (e: Throwable) { throw AssertionError("$what; altyazı: ${caption()}; durum: ${map.state.value.status}", e) }

    @Before fun prepare() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        for (permission in listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) {
            val result = instrumentation.uiAutomation.executeShellCommand("pm grant ${instrumentation.targetContext.packageName} $permission")
            ParcelFileDescriptor.AutoCloseInputStream(result).use { it.readBytes() }
        }
        ui.runOnIdle { ui.activity.closeCamera() }
        await("harita açılmadı") { !map.state.value.loading }
    }

    private fun assertStarted(target: String) {
        await("hedef seçilmedi") { map.state.value.target?.name == target }
        if (geo) {
            await("rota başlamadı") { map.state.value.route != null }
            say("Navigasyonu durdur")
            await("rota durmadı") { map.state.value.route == null }
        }
    }

    @Test fun savedRoutesAreReadAndStartedByNumberAndName() {
        val place = map.state.value.city!!.points.first { it.place.name.contains("Çifte Minareli Medrese") }.place
        val route = SavedRoute(routeName = "Deneme ${System.nanoTime()}", destinationName = "Deneme hedefi",
            origin = GeoPoint(39.905, 41.275), destination = GeoPoint(place.lat, place.lon), createdAt = System.currentTimeMillis())
        ui.runOnIdle { map.saveRecord(route) }
        try {
            await("kaydedilmedi") { map.state.value.saved.any { it.id == route.id } }
            say("Kayıtlı rotalarımı oku")
            await("okunmadı") { caption().contains(route.routeName) }
            val number = map.state.value.saved.indexOfFirst { it.id == route.id } + 1
            assertTrue(caption().contains("$number: ${route.routeName}, hedef Deneme hedefi."))
            say("$number numarayı başlat")
            assertStarted("Deneme hedefi")
            assertEquals(false, map.hasChoices())
            ui.runOnIdle { map.select(place) }
            say("${route.routeName} rotasını başlat")
            assertStarted("Deneme hedefi")
        } finally {
            ui.runOnIdle { map.deleteSaved(route.id) }
            await("silinmedi") { map.state.value.saved.none { it.id == route.id } }
        }
    }

    @Test fun placeNameStartsNavigationAndAmbiguousNamesOfferChoices() {
        say("Beni Çifte Minareli Medreseye götür")
        assertStarted("Çifte Minareli Medrese")
        ui.runOnIdle { map.state.value.saved.filter { it.routeName == "Çifte Minareli Medrese" }.forEach { map.deleteSaved(it.id) } }
        say("Çifte minaresi medreseye git")
        assertStarted("Çifte Minareli Medrese")
        say("Rotayı kaydet")
        await("sesle kaydedilmedi") { map.state.value.saved.any { it.routeName == "Çifte Minareli Medrese" } }
        ui.runOnIdle { map.state.value.saved.filter { it.routeName == "Çifte Minareli Medrese" }.forEach { map.deleteSaved(it.id) } }
        say("Camiye git")
        await("seçenek sunulmadı") { caption().startsWith("Birden fazla sonuç var. 1: ") }
        say("ikinciyi seç")
        await("seçilmedi") { map.state.value.target?.name?.contains("Çifte Minareli") == false }
        say("rotamı uçur")
        await("geri bildirim yok") { caption().contains("anlayamadım") }
    }
}
