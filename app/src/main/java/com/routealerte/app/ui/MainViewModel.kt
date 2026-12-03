package com.routealerte.app.ui

import android.app.Application
import android.content.Context
import android.location.Location
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.routealerte.app.BuildConfig
import com.routealerte.app.data.LocalReportRepository
import com.routealerte.app.data.NominatimGeocoder
import com.routealerte.app.data.OsrmClient
import com.routealerte.app.data.Place
import com.routealerte.app.data.Report
import com.routealerte.app.data.ReportRepository
import com.routealerte.app.data.ReportType
import com.routealerte.app.data.SupabaseReportRepository
import com.routealerte.app.geo.Geo
import com.routealerte.app.geo.LatLon
import com.routealerte.app.nav.Format
import com.routealerte.app.nav.Route
import com.routealerte.app.nav.RoutePlanner
import com.routealerte.app.nav.Speaker
import com.routealerte.app.nav.locationUpdates
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.roundToInt

data class ReportAlert(val report: Report, val distanceM: Int)

data class UiState(
    val myPos: LatLon? = null,
    val bearing: Float = 0f,
    val speedKmh: Int = 0,
    val reports: List<Report> = emptyList(),
    val searchQuery: String = "",
    val searchResults: List<Place> = emptyList(),
    val destination: Place? = null,
    val route: Route? = null,
    val navigating: Boolean = false,
    val nextInstruction: String? = null,
    val distanceToNextM: Double? = null,
    val remainingM: Double = 0.0,
    val remainingS: Double = 0.0,
    val speedLimit: Int? = null,
    val alert: ReportAlert? = null,
    val selectedReport: Report? = null,
    val loading: Boolean = false,
    val message: String? = null,
    val sharedMode: Boolean = false,
    val voiceOn: Boolean = true,
)

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    private val repo: ReportRepository =
        if (BuildConfig.SUPABASE_URL.isNotBlank() && BuildConfig.SUPABASE_ANON_KEY.isNotBlank())
            SupabaseReportRepository(http, BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_ANON_KEY, deviceId(app))
        else LocalReportRepository()

    private val routing = OsrmClient(http, BuildConfig.OSRM_URL)
    private val geocoder = NominatimGeocoder(http)
    private val speaker = Speaker(app)

    private val _state = MutableStateFlow(UiState(sharedMode = repo is SupabaseReportRepository))
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var locationJob: Job? = null
    private var offRouteCount = 0
    private var rerouting = false
    private var knownBlocking = setOf<String>()
    private val announcedReports = mutableSetOf<String>()
    private val announcedSteps = mutableSetOf<String>()
    private var lastSpeedWarningMs = 0L
    private var firstFix = true

    init {
        viewModelScope.launch {
            while (isActive) {
                delay(60_000)
                refreshReports()
            }
        }
    }

    // ---------- GPS ----------

    fun startLocation() {
        if (locationJob != null) return
        locationJob = viewModelScope.launch {
            locationUpdates(getApplication<Application>()).collect { onLocation(it) }
        }
    }

    private fun onLocation(loc: Location) {
        val pos = LatLon(loc.latitude, loc.longitude)
        val speedKmh = if (loc.hasSpeed()) (loc.speed * 3.6f).roundToInt() else 0
        _state.update {
            it.copy(
                myPos = pos,
                speedKmh = speedKmh,
                bearing = if (loc.hasBearing() && speedKmh > 5) loc.bearing else it.bearing,
            )
        }
        if (firstFix) {
            firstFix = false
            viewModelScope.launch { refreshReports() }
        }

        val s = _state.value
        val route = s.route
        if (s.navigating && route != null) updateNavigation(pos, speedKmh, route)
        else updateFreeDriveAlert(pos)
    }

    private fun updateNavigation(pos: LatLon, speedKmh: Int, route: Route) {
        val snap = route.polyline.snap(pos)

        // Sortie de l'itinéraire : on recalcule après 3 positions hors du tracé.
        if (snap.distanceToLine > 50) {
            offRouteCount++
            if (offRouteCount >= 3 && !rerouting) {
                offRouteCount = 0
                rerouting = true
                speaker.speak("Recalcul de l'itinéraire")
                computeRoute(pos, announce = false)
            }
        } else offRouteCount = 0

        val along = snap.along
        val remaining = max(0.0, route.polyline.length - along)

        if (remaining < 25) {
            speaker.speak("Vous êtes arrivé")
            stopNavigation()
            _state.update { it.copy(message = "Vous êtes arrivé à destination") }
            return
        }

        // Prochaine manœuvre
        val idx = route.steps.indexOfFirst { it.along > along + 10 }
        val step = route.steps.getOrNull(idx)
        val toNext = step?.let { it.along - along }
        if (step != null && toNext != null) {
            if (toNext in 150.0..600.0 && "$idx-far" !in announcedSteps) {
                announcedSteps += "$idx-far"
                speaker.speak("Dans ${Format.spokenDistance(toNext)}, ${step.instruction.lowercaseFirst()}")
            } else if (toNext <= 60 && "$idx-now" !in announcedSteps) {
                announcedSteps += "$idx-far"
                announcedSteps += "$idx-now"
                speaker.speak(step.instruction)
            }
        }

        // Limitation de vitesse
        val limit = route.maxSpeedKmh.getOrNull(snap.segment)
        val now = System.currentTimeMillis()
        if (limit != null && speedKmh > limit + 5 && now - lastSpeedWarningMs > 30_000) {
            lastSpeedWarningMs = now
            speaker.speak("Attention, vitesse limitée à $limit")
        }

        // Signalements devant soi sur le trajet (affichés et annoncés, sans changer d'itinéraire
        // pour la police ; les obstacles bloquants sont gérés dans checkBlockingOnRoute).
        val ahead = _state.value.reports.mapNotNull { r ->
            val rs = route.polyline.snap(r.position)
            val dist = rs.along - along
            if (rs.distanceToLine < 50 && dist > -30 && dist < 1500) r to dist else null
        }.minByOrNull { it.second }

        val alert = ahead?.let { ReportAlert(it.first, max(0, it.second.roundToInt())) }
        announce(alert)

        _state.update {
            it.copy(
                nextInstruction = step?.instruction,
                distanceToNextM = toNext,
                remainingM = remaining,
                remainingS = if (route.distanceM > 0) route.durationS * remaining / route.distanceM else 0.0,
                speedLimit = limit,
                alert = alert,
            )
        }
    }

    private fun updateFreeDriveAlert(pos: LatLon) {
        val nearest = _state.value.reports
            .map { it to Geo.distance(pos, it.position) }
            .filter { it.second < 800 }
            .minByOrNull { it.second }
        val alert = nearest?.let { ReportAlert(it.first, it.second.roundToInt()) }
        announce(alert)
        _state.update { it.copy(alert = alert) }
    }

    private fun announce(alert: ReportAlert?) {
        if (alert == null || alert.report.id in announcedReports) return
        announcedReports += alert.report.id
        val where = if (alert.distanceM < 80) "maintenant" else "dans ${Format.spokenDistance(alert.distanceM.toDouble())}"
        speaker.speak("${alert.report.type.spoken} $where")
    }

    // ---------- Signalements ----------

    private suspend fun refreshReports() {
        val s = _state.value
        val center = s.myPos ?: return
        var minLat = center.lat - 0.25
        var minLon = center.lon - 0.35
        var maxLat = center.lat + 0.25
        var maxLon = center.lon + 0.35
        s.route?.polyline?.bounds()?.let { b ->
            minLat = minOf(minLat, b[0] - 0.02); minLon = minOf(minLon, b[1] - 0.02)
            maxLat = maxOf(maxLat, b[2] + 0.02); maxLon = maxOf(maxLon, b[3] + 0.02)
        }
        runCatching { repo.fetch(minLat, minLon, maxLat, maxLon) }
            .onSuccess { reports ->
                _state.update { st ->
                    st.copy(
                        reports = reports,
                        selectedReport = st.selectedReport?.let { sel -> reports.find { it.id == sel.id } },
                    )
                }
                checkBlockingOnRoute(reports)
            }
    }

    /** Si un nouvel accident / route fermée / bouchon apparaît devant nous, on cherche un meilleur trajet. */
    private fun checkBlockingOnRoute(reports: List<Report>) {
        val s = _state.value
        val route = s.route ?: return
        val pos = s.myPos ?: return
        if (!s.navigating || rerouting) return
        val along = route.polyline.snap(pos).along
        val fresh = RoutePlanner.blockingOnRoute(route, reports, fromAlong = along)
            .filter { it.id !in knownBlocking }
        if (fresh.isEmpty()) return
        knownBlocking = knownBlocking + fresh.map { it.id }
        rerouting = true
        speaker.speak("${fresh.first().type.spoken} sur votre trajet. Recherche d'un meilleur itinéraire.")
        computeRoute(pos, announce = true)
    }

    fun report(type: ReportType) {
        val pos = _state.value.myPos
        if (pos == null) {
            _state.update { it.copy(message = "Position GPS en attente…") }
            return
        }
        viewModelScope.launch {
            runCatching { repo.create(type, pos) }
                .onSuccess {
                    _state.update { it.copy(message = "Merci ! ${type.label} signalé") }
                    refreshReports()
                }
                .onFailure { e -> _state.update { it.copy(message = "Échec du signalement : ${e.message}") } }
        }
    }

    fun vote(report: Report, stillThere: Boolean) {
        viewModelScope.launch {
            runCatching { repo.vote(report.id, stillThere) }
                .onSuccess {
                    _state.update { it.copy(message = "Merci pour votre retour", selectedReport = null) }
                    refreshReports()
                }
                .onFailure { e -> _state.update { it.copy(message = "Échec : ${e.message}") } }
        }
    }

    fun selectReport(id: String) {
        _state.update { s -> s.copy(selectedReport = s.reports.find { it.id == id }) }
    }

    fun clearSelectedReport() = _state.update { it.copy(selectedReport = null) }

    // ---------- Recherche et itinéraire ----------

    fun onQueryChange(q: String) = _state.update { it.copy(searchQuery = q) }

    fun search() {
        val q = _state.value.searchQuery.trim()
        if (q.length < 3) return
        viewModelScope.launch {
            _state.update { it.copy(loading = true) }
            runCatching { geocoder.search(q, _state.value.myPos) }
                .onSuccess { res ->
                    _state.update {
                        it.copy(
                            searchResults = res,
                            message = if (res.isEmpty()) "Aucun résultat pour « $q »" else null,
                        )
                    }
                }
                .onFailure { _state.update { it.copy(message = "Recherche impossible, vérifiez la connexion") } }
            _state.update { it.copy(loading = false) }
        }
    }

    fun selectPlace(place: Place) {
        _state.update { it.copy(destination = place, searchResults = emptyList(), searchQuery = place.name) }
        computeRoute(_state.value.myPos, announce = false)
    }

    fun setDestinationOnMap(pos: LatLon) {
        if (_state.value.navigating) return
        selectPlace(Place("Point choisi sur la carte", pos))
    }

    private fun computeRoute(from: LatLon?, announce: Boolean) {
        val to = _state.value.destination ?: run { rerouting = false; return }
        if (from == null) {
            rerouting = false
            _state.update { it.copy(message = "Position GPS en attente…") }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(loading = true) }
            runCatching { routing.routes(from, to.position) }
                .onSuccess { routes ->
                    if (routes.isEmpty()) {
                        _state.update { it.copy(message = "Aucun itinéraire trouvé") }
                    } else {
                        val reports = _state.value.reports
                        val best = RoutePlanner.choose(routes, reports)
                        knownBlocking = knownBlocking + RoutePlanner.blockingOnRoute(best, reports).map { it.id }
                        announcedSteps.clear()
                        offRouteCount = 0
                        _state.update {
                            it.copy(route = best, remainingM = best.distanceM, remainingS = best.durationS)
                        }
                        if (announce) speaker.speak("Nouvel itinéraire calculé")
                    }
                }
                .onFailure { _state.update { it.copy(message = "Calcul d'itinéraire impossible, vérifiez la connexion") } }
            rerouting = false
            _state.update { it.copy(loading = false) }
        }
    }

    fun startNavigation() {
        val route = _state.value.route ?: return
        announcedReports.clear()
        announcedSteps.clear()
        _state.update { it.copy(navigating = true) }
        route.steps.firstOrNull()?.let { speaker.speak(it.instruction) }
        viewModelScope.launch { refreshReports() }
    }

    fun stopNavigation() {
        knownBlocking = emptySet()
        _state.update {
            it.copy(
                navigating = false, route = null, destination = null, searchQuery = "",
                nextInstruction = null, distanceToNextM = null, speedLimit = null, alert = null,
            )
        }
    }

    fun toggleVoice() {
        speaker.enabled = !speaker.enabled
        _state.update { it.copy(voiceOn = speaker.enabled) }
    }

    fun messageShown() = _state.update { it.copy(message = null) }

    override fun onCleared() {
        speaker.shutdown()
    }

    private fun String.lowercaseFirst() = replaceFirstChar { it.lowercase() }

    companion object {
        private fun deviceId(ctx: Context): String {
            val prefs = ctx.getSharedPreferences("routealerte", Context.MODE_PRIVATE)
            return prefs.getString("device_id", null) ?: UUID.randomUUID().toString().also {
                prefs.edit().putString("device_id", it).apply()
            }
        }
    }
}
