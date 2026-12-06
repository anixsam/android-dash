package dev.anix.dash.nav

import android.content.Context
import dev.anix.dash.protocol.Guidance
import dev.anix.dash.protocol.LatLon
import dev.anix.dash.protocol.OsrmParser
import dev.anix.dash.protocol.PhotonParser
import dev.anix.dash.protocol.Place
import dev.anix.dash.state.DashRepository
import dev.anix.dash.state.NavActions
import dev.anix.dash.state.RouteState
import dev.anix.dash.state.SearchState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * In-app navigation: place search (Photon), routing (OSRM) and turn-by-turn
 * guidance with rerouting. Both services are free public servers run on
 * OpenStreetMap data; they need internet on the phone and are meant for light,
 * personal use.
 */
class NavEngine(context: Context) : NavActions {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val prefs = context.getSharedPreferences("nav", Context.MODE_PRIVATE)
    @Volatile private var guidance: Guidance? = null
    private var searchJob: Job? = null
    private var routeJob: Job? = null
    private var offRouteFixes = 0
    private var lastRerouteMs = 0L
    private var arrivedAtMs = 0L

    fun start() {
        DashRepository.nav = this
        DashRepository.update { it.copy(home = loadHome()) }
        scope.launch {
            DashRepository.state.map { it.position }.distinctUntilChanged().filterNotNull().collect(::onPosition)
        }
    }

    fun stop() {
        DashRepository.nav = null
        scope.cancel()
    }

    // --- search ------------------------------------------------------------

    override fun search(query: String) {
        searchJob?.cancel()
        val q = query.trim()
        if (q.length < 2) return clearSearch()
        DashRepository.update { it.copy(search = SearchState(q, loading = true)) }
        searchJob = scope.launch {
            delay(350) // wait for typing to pause
            val near = DashRepository.state.value.position
            val url = buildString {
                append("$PHOTON?limit=8&q=").append(URLEncoder.encode(q, "UTF-8"))
                if (near != null) append("&lat=${near.lat}&lon=${near.lon}")
            }
            val result = runCatching { PhotonParser.parse(get(url)) }
            DashRepository.update {
                it.copy(search = SearchState(q, loading = false,
                    results = result.getOrDefault(emptyList()),
                    error = result.exceptionOrNull()?.let { "Search failed. Is the phone online?" }
                        ?: if (result.getOrNull().isNullOrEmpty()) "No places found" else null))
            }
        }
    }

    override fun clearSearch() {
        searchJob?.cancel()
        DashRepository.update { it.copy(search = SearchState()) }
    }

    // --- routing -------------------------------------------------------------

    override fun navigateTo(place: Place) {
        val from = DashRepository.state.value.position
        if (from == null) {
            DashRepository.update { it.copy(routeError = "Waiting for GPS. Try again in a moment.") }
            return
        }
        requestRoute(from, place, reroute = false)
    }

    override fun stopNavigation() {
        routeJob?.cancel()
        guidance = null
        DashRepository.update { it.copy(route = null, nav = null, navIcon = null, routing = false, routeError = null) }
    }

    override fun setHome(place: Place) {
        prefs.edit().putString(KEY_HOME, JSONObject()
            .put("name", place.name).put("detail", place.detail)
            .put("lat", place.location.lat).put("lon", place.location.lon).toString()).apply()
        DashRepository.update { it.copy(home = place) }
        DashRepository.log("Home set to ${place.name}")
    }

    override fun goHome() {
        val home = DashRepository.state.value.home
        if (home == null) DashRepository.update { it.copy(routeError = "No Home yet: search a place and tap Set as Home.") }
        else navigateTo(home)
    }

    private fun requestRoute(from: LatLon, to: Place, reroute: Boolean) {
        routeJob?.cancel()
        DashRepository.update {
            it.copy(routing = true, routeError = null, route = it.route?.copy(rerouting = reroute))
        }
        routeJob = scope.launch {
            val url = "$OSRM/${from.lon},${from.lat};${to.location.lon},${to.location.lat}" +
                "?overview=full&geometries=geojson&steps=true"
            val route = runCatching { OsrmParser.parse(get(url)) }.getOrNull()
            if (route == null) {
                DashRepository.update {
                    it.copy(routing = false, routeError = "Couldn't get a route. Is the phone online?",
                        route = it.route?.copy(rerouting = false))
                }
                return@launch
            }
            guidance = Guidance(route)
            offRouteFixes = 0; arrivedAtMs = 0
            lastRerouteMs = System.currentTimeMillis()
            DashRepository.update {
                it.copy(routing = false, route = RouteState(to, route.points), navIcon = null)
            }
            DashRepository.log("${if (reroute) "Rerouted" else "Route"} to ${to.name}: ${route.steps.size} steps")
            DashRepository.state.value.position?.let { onPosition(it) }
        }
    }

    private fun onPosition(p: LatLon) {
        val g = guidance ?: return
        val s = g.update(p) ?: return
        val arrival = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(System.currentTimeMillis() + (s.remainingS * 1000).toLong()))
        DashRepository.update { it.copy(nav = s.toNavInfo(arrival)) }

        if (s.arrived) {
            if (arrivedAtMs == 0L) arrivedAtMs = System.currentTimeMillis()
            else if (System.currentTimeMillis() - arrivedAtMs > 30_000) stopNavigation()
            return
        }
        // Reroute after 3 fixes (~3 s) more than 60 m off the line, at most every 15 s.
        offRouteFixes = if (s.offRouteM > OFF_ROUTE_M) offRouteFixes + 1 else 0
        val dest = DashRepository.state.value.route?.destination ?: return
        if (offRouteFixes >= 3 && System.currentTimeMillis() - lastRerouteMs > 15_000 && routeJob?.isActive != true) {
            offRouteFixes = 0
            requestRoute(p, dest, reroute = true)
        }
    }

    private fun loadHome(): Place? = prefs.getString(KEY_HOME, null)?.let {
        runCatching {
            val o = JSONObject(it)
            Place(o.getString("name"), o.optString("detail"), LatLon(o.getDouble("lat"), o.getDouble("lon")))
        }.getOrNull()
    }

    private fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8_000; c.readTimeout = 12_000
        c.setRequestProperty("User-Agent", "RedmiDash/0.1 (personal motorcycle dashboard)")
        try {
            if (c.responseCode !in 200..299 && c.responseCode != 400) error("HTTP ${c.responseCode}")
            val stream = if (c.responseCode == 400) c.errorStream else c.inputStream
            return stream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    private companion object {
        const val PHOTON = "https://photon.komoot.io/api/"
        const val OSRM = "https://router.project-osrm.org/route/v1/driving"
        const val OFF_ROUTE_M = 60.0
        const val KEY_HOME = "home"
    }
}
