package com.smartcane.app.presentation.navigation

import android.net.Uri
import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.akillibaston.domain.nav.CityPackManifest
import com.akillibaston.domain.nav.GeoMath
import com.akillibaston.domain.nav.InstructionGenerator
import com.akillibaston.domain.nav.NavPriority
import com.akillibaston.domain.nav.OfflineRoute
import com.akillibaston.domain.nav.Place
import com.akillibaston.domain.nav.PoiGuideEngine
import com.akillibaston.domain.nav.TurkishNormalizer
import com.akillibaston.feature.navigation.NavigationSessionController
import com.smartcane.app.data.caption.Caption
import com.smartcane.app.data.location.LocationTrackingManager
import com.smartcane.app.data.navigation.CityPackUpdates
import com.smartcane.app.data.navigation.NavigationVoiceManager
import com.smartcane.app.data.navigation.OfflineCity
import com.smartcane.app.data.navigation.OfflineCityRepository
import com.smartcane.app.data.location.Position
import com.smartcane.app.domain.ble.SmartCaneFeedbackCoordinator
import com.smartcane.app.domain.ble.caneOledHint
import com.smartcane.app.domain.model.GeoPoint
import com.smartcane.app.domain.model.RouteWaypoint
import com.smartcane.app.domain.model.SavedRoute
import com.smartcane.app.domain.repository.SavedRouteRepository
import com.smartcane.app.domain.usecase.NavigationVoiceCommand
import com.smartcane.app.domain.usecase.NavigationVoiceCommandParser
import com.smartcane.app.domain.usecase.MAX_SPOKEN_ROUTES
import com.smartcane.app.domain.usecase.VoiceCommand
import com.smartcane.app.domain.usecase.closestSpokenName
import com.smartcane.app.domain.usecase.describeSavedRoutes
import com.smartcane.app.domain.usecase.matchSavedRoutes
import com.smartcane.app.domain.usecase.spokenNameCandidates
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import android.os.SystemClock


data class MapState(
    val city: OfflineCity? = null,
    val loading: Boolean = true,
    val query: String = "",
    val results: List<Place> = emptyList(),
    val position: Position? = null,
    val trackingActive: Boolean = false,
    val target: Place? = null,
    val route: OfflineRoute? = null,
    val status: String = "Erzurum paketi açılıyor…",
    val avoidSteps: Boolean = false,
    val saved: List<SavedRoute> = emptyList(),
    val savedVisible: Boolean = false,
    val naming: Boolean = false,
    val voicesEnabled: Boolean = true,
    val packages: List<CityPackManifest> = emptyList(),
)

@HiltViewModel
class MapViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val cities: OfflineCityRepository,
    private val locations: LocationTrackingManager,
    private val savedRoutes: SavedRouteRepository,
    private val audio: NavigationVoiceManager,
    private val updates: CityPackUpdates,
    private val cane: SmartCaneFeedbackCoordinator,
) : ViewModel() {
    private val mutable = MutableStateFlow(MapState())
    val state = mutable.asStateFlow()
    val audioStatus = audio.status
    val captions = audio.captions.state
    private var controller: NavigationSessionController? = null
    private val navigation = Mutex()
    private var guidanceReliable = false
    private var tracking: Job? = null
    private var update: Job? = null
    private var search: Job? = null
    private var startOnSelection = false
    private var pendingStart: Job? = null

    private class VoiceOption(val label: String, val start: suspend ((String) -> Unit) -> Unit)
    private var options = emptyList<VoiceOption>()
    private var optionsUntil = 0L
    private var gpsLostSaidAt = -GPS_REMINDER_MILLIS

    init {
        viewModelScope.launch {
            perform("Şehir paketi açılamadı.") {
                useCity(cities.openActive())
                refreshPackages()
                refreshSaved()
            }
            mutable.update { it.copy(loading = false) }
        }
    }

    private fun useCity(city: OfflineCity) {
        val poi = PoiGuideEngine(city.matcher, audio.clock)
        val historic = city.points.filter { it.historical }.map { it.place.id }.toSet()
        controller = NavigationSessionController(city.graph, city.matcher, city.router, poi, audio.arbiter,
            audio.clock, city.narrations.filter { it.first.id in historic })
        mutable.update { it.copy(city = city, results = emptyList(), query = "", target = null,
            route = null, status = "Çevrimdışı harita hazır.") }
    }

    fun setTracking(active: Boolean) {
        if (active && tracking?.isActive == true) return
        mutable.update { it.copy(trackingActive = active) }
        tracking?.cancel()
        tracking = null
        if (!active) {
            pendingStart?.cancel()
            mutable.update { it.copy(position = null) }
            cane.setNavigationHint("")
            audio.cancel(NavPriority.P3_NAVIGATION, NavPriority.P4_ASSISTANT_POI)
            return
        }
        tracking = viewModelScope.launch {
            launch {
                locations.positions().collect { fix ->
                    val old = state.value.position
                    if (fix != null && old != null && old.isFresh() &&
                        (fix.measuredAtMillis < old.measuredAtMillis || fix.accuracy > old.accuracy + 25)
                    ) return@collect
                    if (fix == null && old != null) return@collect
                    mutable.update { it.copy(position = fix?.takeIf { position -> position.isFresh() }) }
                    if (fix != null && fix.isFresh()) updateNavigation(fix)
                }
            }
            launch {
                while (true) {
                    delay(1_000)
                    val fix = state.value.position
                    if (fix != null && !fix.isFresh()) {
                        mutable.update { it.copy(position = null, status = "GPS sinyali kayboldu. Yönlendirme beklemede.") }
                        audio.cancel(NavPriority.P3_NAVIGATION, NavPriority.P4_ASSISTANT_POI)
                        cane.setNavigationHint("")
                        // Zayıf sinyalde her kesintiyi okumak mikrofona sıra bırakmaz.
                        val now = SystemClock.elapsedRealtime()
                        if (state.value.route != null && now - gpsLostSaidAt >= GPS_REMINDER_MILLIS) {
                            gpsLostSaidAt = now
                            audio.say("GPS sinyali kayboldu. Yönlendirme beklemede.")
                        }
                    }
                }
            }
        }
    }

    private suspend fun updateNavigation(fix: Position) = navigation.withLock {
        val session = controller ?: return@withLock
        val previous = session.route
        val reliable = fix.accuracy <= 20
        if (!reliable && guidanceReliable) audio.cancel(NavPriority.P3_NAVIGATION, NavPriority.P4_ASSISTANT_POI)
        guidanceReliable = reliable
        val actions = withContext(Dispatchers.Default) {
            session.onLocationUpdate(fix.latitude, fix.longitude, fix.heading, fix.accuracy)
        }
        val route = session.route
        audio.deliver(actions)
        showTurnOnCane(session, fix)
        if (route !== previous) {
            val message = if (route == null) "Hedefe ulaşıldı." else "Rota yeniden hesaplandı."
            mutable.update { it.copy(route = route, status = message) }
        }
    }

    /** Baston OLED'i yalnızca güvenilir konum ve yön varken dönüş bilgisi gösterir. */
    private fun showTurnOnCane(session: NavigationSessionController, fix: Position) {
        val step = session.route?.let { session.nextStep }
        val heading = fix.heading
        cane.setNavigationHint(
            if (step == null || heading == null || fix.accuracy > 20) ""
            else caneOledHint(
                GeoMath.relativeSideTr(heading, step.bearingDeg.toDouble()),
                GeoMath.haversineM(fix.latitude, fix.longitude, step.lat, step.lon),
            )
        )
    }

    fun query(value: String) {
        startOnSelection = false
        search?.cancel()
        mutable.update { it.copy(query = value, results = emptyList()) }
        search = viewModelScope.launch {
            delay(180)
            perform("Yer araması yapılamadı.") {
                val city = state.value.city ?: return@perform
                val results = withContext(Dispatchers.IO) { city.search(value) }
                if (state.value.city === city) mutable.update { it.copy(results = results) }
            }
        }
    }

    fun select(place: Place) {
        pendingStart?.cancel()
        val start = startOnSelection
        startOnSelection = false
        mutable.update { it.copy(target = place, results = emptyList(), query = place.name, status = "Hedef seçildi: ${place.name}") }
        if (start) start()
        else audio.submit(Caption("Hedef seçildi: ${place.name}", automatic = false))
    }

    fun avoidSteps(value: Boolean) = mutable.update { it.copy(avoidSteps = value) }

    fun start(report: ((String) -> Unit)? = null) {
        fun describe(text: String) {
            status(text)
            report?.invoke(text)
        }
        val snapshot = state.value
        val target = snapshot.target ?: return describe("Önce bir hedef seçin.")
        val fix = snapshot.position?.takeIf { it.isFresh() && it.accuracy <= 20 }
            ?: return describe("Rota için güncel ve yeterince doğru GPS konumu bekleniyor.")
        val city = snapshot.city ?: return describe("Şehir paketi hazırlanıyor.")
        val (south, west, north, east) = city.coverageBounds
        if (fix.latitude !in south..north || fix.longitude !in west..east) {
            return describe("Konumunuz ${city.manifest.cityName} haritasının dışında. Rota yalnızca harita kapsamında başlatılabilir.")
        }
        if (target.lat !in south..north || target.lon !in west..east) {
            return describe("${target.name}, ${city.manifest.cityName} haritasının dışında.")
        }
        viewModelScope.launch {
            navigation.withLock {
                if (state.value.city !== city) return@withLock
                val session = controller ?: return@withLock
                audio.cancel(NavPriority.P3_NAVIGATION, NavPriority.P4_ASSISTANT_POI)
                val action = withContext(Dispatchers.Default) {
                    session.stop()
                    session.startNavigation(fix.latitude, fix.longitude, fix.heading, target, snapshot.avoidSteps)
                }
                val route = session.route
                mutable.update { it.copy(route = route) }
                showTurnOnCane(session, fix)
                val message = when {
                    route == null -> "Bu konumdan hedefe bağlı bir yaya rotası bulunamadı."
                    route.steps.isEmpty() -> "Hedefe yakınsınız."
                    else -> "Rota oluşturuldu."
                }
                status(message)
                if (action != null) audio.deliver(listOf(action))
                else report?.invoke(message)
            }
        }
    }

    fun stop(report: ((String) -> Unit)? = null) {
        pendingStart?.cancel()
        viewModelScope.launch {
            navigation.withLock {
                controller?.stop()
                cane.setNavigationHint("")
                audio.cancel(NavPriority.P3_NAVIGATION, NavPriority.P4_ASSISTANT_POI)
                mutable.update { it.copy(route = null, status = "Navigasyon durduruldu.") }
                report?.invoke("Navigasyon durduruldu.")
            }
        }
    }

    fun hasChoices() = options.isNotEmpty() && SystemClock.elapsedRealtime() < optionsUntil

    /** Harita düğmesi ve sesli komut aynı metni okur, ardından numarayla seçim beklenir. */
    fun readSavedRoutes() {
        val saved = state.value.saved
        val text = describeSavedRoutes(saved)
        offer(saved.take(MAX_SPOKEN_ROUTES).map { VoiceOption(it.routeName) { report -> beginSaved(it, report) } }, text)
        audio.submit(Caption(text))
    }

    suspend fun routeCommand(command: VoiceCommand, report: (String) -> Unit) {
        when (command) {
            VoiceCommand.ReadSavedRoutes -> {
                mutable.update { it.copy(savedVisible = true) }
                readSavedRoutes()
            }
            VoiceCommand.Start -> {
                val target = state.value.target
                if (target == null) report("Önce bir hedef söyleyin. Yer adından sonra git deyin veya kayıtlı rotalarımı oku deyin.")
                else begin(target, state.value.avoidSteps, report)
            }
            is VoiceCommand.Choice -> {
                if (!hasChoices()) return
                val option = options.getOrNull(command.number - 1)
                if (option == null) return report("${options.size} seçenek var. Bir ile ${options.size} arasında bir numara söyleyin.")
                options = emptyList()
                option.start(report)
            }
            is VoiceCommand.StartSavedRoute -> {
                val saved = matchSavedRoutes(state.value.saved, command.name)
                when {
                    saved.size == 1 -> beginSaved(saved.single(), report)
                    saved.size > 1 -> ask(saved.take(MAX_SPOKEN_ROUTES).map { VoiceOption(it.routeName) { done -> beginSaved(it, done) } }, report)
                    command.name.length < 3 || command.name == "universite" ->
                        report("Bu adla kayıtlı rota yok. Kayıtlı rotalarımı oku diyebilirsiniz.")
                    else -> goTo(command.name, start = true, report)
                }
            }
            is VoiceCommand.Destination -> goTo(command.query, command.start, report)
            VoiceCommand.SaveRoute -> {
                val target = state.value.target
                when {
                    target == null -> report("Önce bir hedef söyleyin, sonra rotayı kaydet deyin.")
                    state.value.saved.any { it.routeName == target.name } -> report("${target.name} zaten kayıtlı.")
                    else -> {
                        save(target.name)
                        report("${target.name} kaydedildi. ${target.name} rotasını başlat diyebilirsiniz.")
                    }
                }
            }
            else -> Unit
        }
    }

    private suspend fun goTo(query: String, start: Boolean, report: (String) -> Unit) {
        val city = state.value.city ?: return report("Şehir paketi hazırlanıyor.")
        val names = spokenNameCandidates(query).filter { it.length >= 3 }
        val found = withContext(Dispatchers.IO) {
            names.asSequence().map(city::search).firstOrNull { it.isNotEmpty() }
                ?: closestSpokenName(city.points.map { it.place.name }, query)?.let { name ->
                    city.points.map { it.place }.filter { it.name == name }
                }.orEmpty()
        }
        suspend fun choose(place: Place, done: (String) -> Unit) {
            if (start) begin(place, state.value.avoidSteps, done)
            else {
                setTarget(place)
                done("${place.name} hedef olarak seçildi. Başlatmak için navigasyonu başlat deyin.")
            }
        }
        val exact = found.filter { TurkishNormalizer.normalize(it.name) in names }
            .ifEmpty { found.takeIf { places -> places.distinctBy { it.name }.size == 1 }.orEmpty() }
        val fix = state.value.position?.takeIf { it.isFresh() }
        fun meters(place: Place) = fix?.let { GeoMath.haversineM(it.latitude, it.longitude, place.lat, place.lon) }
        // Aynı adlı uzak yerler (ör. "Cami") kullanıcıya sorulur; sokak parçaları tek yer sayılır.
        val certain = exact.isNotEmpty() && exact.all {
            it.category == "street" || GeoMath.haversineM(it.lat, it.lon, exact[0].lat, exact[0].lon) <= SAME_PLACE_METERS
        }
        val ordered = (if (certain) exact else found).let { if (fix == null) it else it.sortedBy(::meters) }
        when {
            ordered.isEmpty() -> {
                val saved = matchSavedRoutes(state.value.saved, query)
                if (saved.size == 1) beginSaved(saved.single(), report)
                else report("Bu adla bir yer bulamadım. Yer adını yeniden söyleyin.")
            }
            certain || ordered.size == 1 -> choose(ordered.first(), report)
            else -> ask(ordered.map { place ->
                val distance = meters(place)?.let { ", ${it.roundToInt()} metre" }.orEmpty()
                VoiceOption(place.name + distance) { done -> choose(place, done) }
            }.distinctBy { it.label }.take(MAX_PLACE_OPTIONS), report)
        }
    }

    private suspend fun ask(choices: List<VoiceOption>, report: (String) -> Unit) {
        if (choices.size == 1) return choices.single().start(report)
        val text = "Birden fazla sonuç var. " + choices.withIndex().joinToString(" ") { (i, option) -> "${i + 1}: ${option.label}." } +
            " Hangisi? Numarasını söyleyin."
        offer(choices, text)
        report(text)
    }

    private fun offer(choices: List<VoiceOption>, text: String) {
        options = choices
        optionsUntil = SystemClock.elapsedRealtime() + text.length * 80L + 45_000L
        if (choices.isNotEmpty()) audio.awaitAnswer(text)
    }

    private fun setTarget(place: Place) {
        pendingStart?.cancel()
        search?.cancel()
        startOnSelection = false
        mutable.update { it.copy(target = place, query = place.name, results = emptyList(), status = "Hedef seçildi: ${place.name}") }
    }

    /** GPS yeterince doğru değilse beklediğini söyler, konum gelince rotayı kendiliğinden başlatır. */
    private fun begin(place: Place, avoidSteps: Boolean, report: (String) -> Unit) {
        setTarget(place)
        avoidSteps(avoidSteps)
        fun ready(value: MapState) = value.position?.let { it.isFresh() && it.accuracy <= 20 } == true
        if (ready(state.value)) return start(report)
        report("${place.name} seçildi. GPS konumu bekleniyor, konum bulununca rota başlayacak.")
        pendingStart = viewModelScope.launch {
            val found = withTimeoutOrNull(GPS_WAIT_MILLIS) { state.first(::ready) }
            if (found != null) start(report)
            else report("Yeterince doğru GPS konumu alınamadı. Açık alana çıkıp navigasyonu başlat deyin.")
        }
    }

    private suspend fun beginSaved(saved: SavedRoute, report: (String) -> Unit) {
        val place = savedPlace(saved) ?: return report("${saved.routeName} rotasının hedefi bu haritanın yaya ağına bağlı değil.")
        begin(place, saved.avoidSteps, report)
    }

    private suspend fun savedPlace(saved: SavedRoute): Place? {
        val city = state.value.city ?: return null
        val match = withContext(Dispatchers.Default) { city.matcher.matchNearestNode(saved.destination.latitude, saved.destination.longitude) }
        if (state.value.city !== city || match.distanceM > 75) return null
        return Place(-1, 0, saved.destinationName, TurkishNormalizer.normalize(saved.destinationName), "saved", "",
            saved.destination.latitude, saved.destination.longitude, match.nodeIdx, 0, false)
    }

    suspend fun assistantAnswer(command: VoiceCommand): String {
        val snapshot = state.value
        val city = snapshot.city
        val fix = snapshot.position?.takeIf { it.isFresh() }
            ?: return "Güncel GPS konumu bekleniyor. Komutu biraz sonra yeniden söyleyin."
        if (command == VoiceCommand.Locate) {
            val accuracy = fix.accuracy.takeIf(Float::isFinite)?.let { " Yaklaşık doğruluk ${it.roundToInt()} metre." }.orEmpty()
            return "GPS konumunuz: ${fix.latitude}, ${fix.longitude}.$accuracy"
        }
        if (fix.accuracy > 20f) return "Konum doğruluğu bu yanıt için yeterli değil."
        return when (command) {
            VoiceCommand.Distance -> navigation.withLock {
                controller?.remainingMeters(fix.latitude, fix.longitude)?.let { "Hedefe yaklaşık ${it.roundToInt()} metre kaldı." }
                    ?: "Etkin rota bulunmuyor."
            }
            VoiceCommand.NextTurn -> navigation.withLock {
                val step = controller?.nextStep ?: return@withLock "Etkin bir sonraki rota adımı bulunmuyor."
                val heading = fix.heading ?: return@withLock "Dönüşü bildirmek için güncel hareket yönü bekleniyor."
                InstructionGenerator.formatDirectionalInstruction(
                    GeoMath.relativeSideTr(heading, step.bearingDeg.toDouble()),
                    GeoMath.haversineM(fix.latitude, fix.longitude, step.lat, step.lon),
                    step.streetName,
                    step.attrMask,
                )
            }
            VoiceCommand.Historic -> {
                val place = withContext(Dispatchers.Default) {
                    val historical = city?.points.orEmpty().filter { it.historical }.map { it.place.id }.toSet()
                    city?.narrations.orEmpty().asSequence().filter { it.first.id in historical }.minByOrNull { (place, _) ->
                        GeoMath.haversineM(fix.latitude, fix.longitude, place.lat, place.lon)
                    }?.takeIf { (place, _) ->
                        GeoMath.haversineM(fix.latitude, fix.longitude, place.lat, place.lon) <= 55
                    }
                }
                place?.let { (site, content) -> "${site.name}. ${content.shortText}" }
                    ?: "Yakınınızda şehir paketinde anlatımı bulunan bir tarihî eser bulunamadı."
            }
            VoiceCommand.Surroundings -> {
                val closest = withContext(Dispatchers.Default) {
                    city?.points.orEmpty().asSequence().map {
                        it.place to GeoMath.haversineM(fix.latitude, fix.longitude, it.place.lat, it.place.lon)
                    }.filter { it.second <= 150 }.sortedBy { it.second }.take(3).map { it.first.name }.toList()
                }
                if (closest.isEmpty()) "Yakınınızda şehir paketine kayıtlı bir yer bulunamadı."
                else "Şehir paketinde yakınınızda kayıtlı yerler: ${closest.joinToString(", ")}."
            }
            else -> "Komut kullanılamıyor."
        }
    }

    fun toggleVoice() {
        mutable.update { it.copy(voicesEnabled = !it.voicesEnabled) }
        audio.setMapVoice(state.value.voicesEnabled)
    }

    fun showSaved() = mutable.update { it.copy(savedVisible = !it.savedVisible) }
    fun nameRoute() {
        if (state.value.target == null) return status("Kaydetmeden önce hedef seçin.")
        mutable.update { it.copy(naming = true) }
    }
    fun cancelNaming() = mutable.update { it.copy(naming = false) }

    fun save(name: String) {
        val current = state.value
        val destination = current.target ?: return
        // Başlatırken yalnızca hedef kullanılır; kapalı mekânda GPS olmadan da kayıt yapılabilsin.
        val origin = current.position?.takeIf { it.isFresh() }?.let { GeoPoint(it.latitude, it.longitude) }
            ?: GeoPoint(destination.lat, destination.lon)
        val graph = current.city?.graph ?: return
        val waypoints = current.route?.takeIf { it.endNode == destination.nearestNodeIdx }?.nodeIndices.orEmpty().map { index ->
            val node = graph.nodes[index]
            RouteWaypoint(GeoPoint(node.lat, node.lon))
        }
        saveRecord(SavedRoute(routeName = name, destinationName = destination.name, destination = GeoPoint(destination.lat, destination.lon),
            origin = origin, waypoints = waypoints,
            avoidSteps = current.avoidSteps, createdAt = System.currentTimeMillis()))
        cancelNaming()
    }

    fun saveRecord(route: SavedRoute) {
        viewModelScope.launch { perform("Rota kaydedilemedi.") { savedRoutes.save(route); refreshSaved(); status("Rota kaydedildi.") } }
    }

    fun deleteSaved(id: String) {
        viewModelScope.launch { perform("Rota silinemedi.") { savedRoutes.delete(id); refreshSaved() } }
    }

    fun startSaved(saved: SavedRoute) {
        viewModelScope.launch {
            val place = savedPlace(saved) ?: return@launch status("Kayıtlı hedef bu paketin yaya ağına bağlı değil.")
            select(place)
            avoidSteps(saved.avoidSteps)
            start()
        }
    }

    fun command(text: String) {
        when (val command = NavigationVoiceCommandParser.parse(text)) {
            is NavigationVoiceCommand.SetDestination -> viewModelScope.launch {
                search?.cancel()
                val city = state.value.city ?: return@launch
                perform("Hedef aranamadı.") {
                    val results = withContext(Dispatchers.IO) {
                        val normalized = TurkishNormalizer.normalize(command.query)
                        val candidates = listOf(command.query) + listOf("ye", "ne", "ya", "na", "e", "a")
                            .filter { normalized.endsWith(it) }.map { normalized.removeSuffix(it) }
                        candidates.asSequence().filter { it.length >= 3 }.map(city::search)
                            .firstOrNull { it.isNotEmpty() }.orEmpty()
                    }
                    if (state.value.city !== city) return@perform
                    if (results.size == 1) {
                        select(results.first())
                        start()
                    } else {
                        startOnSelection = results.isNotEmpty()
                        mutable.update { it.copy(query = command.query, results = results) }
                        status(if (results.isEmpty()) "Hedef bulunamadı. Yer adını tekrar söyleyin." else "Hangi hedefi istiyorsunuz? Listeden seçin.")
                    }
                }
            }
            is NavigationVoiceCommand.StartSavedRoute -> {
                val names = if (command.name == "is") setOf("is", "is yeri") else setOf(command.name)
                val matches = state.value.saved.filter { TurkishNormalizer.normalize(it.routeName).removeSuffix(" rotasi") in names }
                if (matches.size == 1) startSaved(matches.first()) else {
                    mutable.update { it.copy(savedVisible = true) }
                    status("Hangi kayıtlı rotayı istiyorsunuz? Listeden seçin.")
                }
            }
            NavigationVoiceCommand.NearbyHistorical -> nearbyHistorical()
            NavigationVoiceCommand.ListSavedRoutes -> mutable.update { it.copy(savedVisible = true) }
            NavigationVoiceCommand.SaveCurrentRoute -> nameRoute()
            NavigationVoiceCommand.StartNavigation, NavigationVoiceCommand.RecalculateRoute -> start()
            NavigationVoiceCommand.StopNavigation -> stop()
            NavigationVoiceCommand.RepeatGuidance, NavigationVoiceCommand.RemainingDistance, NavigationVoiceCommand.NarrationDetail -> speakRequested(command)
            NavigationVoiceCommand.ShowLocation -> {
                val fix = state.value.position?.takeIf { it.isFresh() }
                status(if (fix == null) "Henüz güncel GPS konumu yok." else "Konum: ${fix.latitude}, ${fix.longitude}.")
            }
            is NavigationVoiceCommand.SetVoiceGuidance -> {
                if (state.value.voicesEnabled != command.enabled) toggleVoice()
                status(if (command.enabled) "Sesli yönlendirme açıldı." else "Sesli yönlendirme kapatıldı.")
            }
            is NavigationVoiceCommand.DeleteSavedRoute -> {
                mutable.update { it.copy(savedVisible = true) }
                status("Silinecek rotayı listeden seçip onaylayın.")
            }
            NavigationVoiceCommand.Unknown -> status("Komut anlaşılmadı. Hedef adı veya komutu tekrar söyleyin.")
        }
    }

    private fun nearbyHistorical() {
        val snapshot = state.value
        val fix = snapshot.position?.takeIf { it.isFresh() } ?: return status("Yakındaki tarihî yerler için GPS konumu bekleniyor.")
        val relevant = snapshot.city?.points.orEmpty().filter { it.historical }.map {
            it.place to GeoMath.haversineM(fix.latitude, fix.longitude, it.place.lat, it.place.lon)
        }.filter { it.second <= 2_000 }.sortedBy { it.second }.take(30).map { it.first }
        mutable.update { it.copy(results = relevant, status = if (relevant.isEmpty()) "Yakında tarihî yer bulunamadı." else "Yakındaki tarihî yerler.") }
    }

    private fun speakRequested(command: NavigationVoiceCommand) {
        viewModelScope.launch {
            navigation.withLock {
                val session = controller ?: return@withLock
                val fix = state.value.position?.takeIf { it.isFresh() && it.accuracy <= 20 }
                val message = when (command) {
                    NavigationVoiceCommand.RepeatGuidance -> if (fix?.heading != null) session.nextStep?.let { step ->
                        InstructionGenerator.formatDirectionalInstruction(GeoMath.relativeSideTr(fix.heading, step.bearingDeg.toDouble()),
                            GeoMath.haversineM(fix.latitude, fix.longitude, step.lat, step.lon), step.streetName, step.attrMask)
                    } else "Konum veya yön henüz belirsiz."
                    NavigationVoiceCommand.RemainingDistance -> fix?.let { session.remainingMeters(it.latitude, it.longitude) }
                        ?.let { "Hedefe yaklaşık ${it.roundToInt()} metre kaldı." }
                    else -> {
                        val action = session.onDetailRequested()
                        if (action != null) { audio.deliver(listOf(action)); return@withLock }
                        "Henüz anlatılmış bir tarihî yer yok."
                    }
                } ?: "Etkin rota bilgisi yok."
                status(message)
                audio.say(message)
            }
        }
    }

    fun import(uri: Uri) {
        viewModelScope.launch {
            perform("Şehir paketi eklenemedi.") {
                cities.import { checkNotNull(context.contentResolver.openInputStream(uri)) }
                refreshPackages()
                status("Şehir paketi eklendi.")
            }
        }
    }

    fun activate(id: String) {
        viewModelScope.launch {
            navigation.withLock {
                if (state.value.route != null) return@withLock status("Paket değiştirmeden önce navigasyonu durdurun.")
                perform("Şehir paketi etkinleştirilemedi.") { useCity(cities.activate(id)) }
            }
        }
    }

    fun updateSource(): String = updates.source()

    fun checkUpdates(source: String = updates.source(), quiet: Boolean = false) {
        if (source.isBlank() || update?.isActive == true) return
        val installed = state.value.city?.manifest ?: return
        update = viewModelScope.launch {
            try {
                updates.setSource(source)
                val newest = updates.download(source, installed, cities::installUpdate)
                refreshPackages()
                if (newest != null) {
                    navigation.withLock {
                        if (state.value.route == null && state.value.city?.manifest?.packId == installed.packId) {
                            useCity(cities.activate(newest.packId))
                        }
                    }
                    status("Yeni paket yüklendi: v${newest.packVersion}. Önceki sürüm paket listesinde.")
                } else if (!quiet) status("Etkin paket güncel.")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (!quiet) status("Güncelleme doğrulanamadı. Etkin paket kullanılabilir.")
            }
        }
    }

    fun deletePack(id: String) {
        viewModelScope.launch {
            perform("Şehir paketi silinemedi.") { cities.delete(id); refreshPackages() }
        }
    }

    private suspend fun refreshPackages() {
        val packages = cities.installed()
        mutable.update { it.copy(packages = packages) }
    }

    private suspend fun refreshSaved() {
        val saved = savedRoutes.getAll().sortedWith(compareBy({ !it.isFavorite }, { it.routeName }))
        mutable.update { it.copy(saved = saved) }
    }

    private suspend fun perform(message: String, block: suspend () -> Unit) {
        try { block() } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { status(message) }
    }

    fun status(text: String) = mutable.update { it.copy(status = text) }

    override fun onCleared() {
        cane.setNavigationHint("")
        audio.cancel(NavPriority.P3_NAVIGATION, NavPriority.P4_ASSISTANT_POI)
    }

    companion object {
        private const val GPS_REMINDER_MILLIS = 60_000L
        private const val GPS_WAIT_MILLIS = 90_000L
        private const val MAX_PLACE_OPTIONS = 3
        private const val SAME_PLACE_METERS = 150.0

        fun isRouteCommand(command: VoiceCommand) = command == VoiceCommand.Start || command == VoiceCommand.ReadSavedRoutes ||
            command is VoiceCommand.Destination || command is VoiceCommand.StartSavedRoute || command == VoiceCommand.SaveRoute || command is VoiceCommand.Choice
    }
}





