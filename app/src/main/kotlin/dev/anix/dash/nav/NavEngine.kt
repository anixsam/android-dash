package dev.anix.dash.nav

import android.content.Context
import android.net.Uri
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import dev.anix.dash.offline.Http
import dev.anix.dash.offline.OfflineStore
import dev.anix.dash.offline.PlaceIndex
import dev.anix.dash.protocol.Geo
import dev.anix.dash.protocol.Guidance
import dev.anix.dash.protocol.LatLon
import dev.anix.dash.protocol.LocationLinks
import dev.anix.dash.protocol.OsrmParser
import dev.anix.dash.protocol.PhotonParser
import dev.anix.dash.protocol.Place
import dev.anix.dash.protocol.Route
import dev.anix.dash.protocol.RouteLinks
import dev.anix.dash.protocol.RideData
import dev.anix.dash.protocol.RouteStops
import dev.anix.dash.protocol.SearchRank
import dev.anix.dash.protocol.VoicePlanner
import dev.anix.dash.state.DashRepository
import dev.anix.dash.state.NavActions
import dev.anix.dash.state.PendingPlace
import dev.anix.dash.state.RouteState
import dev.anix.dash.state.SearchState
import dev.anix.dash.state.ShareMode
import dev.anix.dash.state.TravelMode
import dev.anix.dash.state.NavApp
import dev.anix.dash.service.HolderReminder
import dev.anix.dash.maps.MapsNotificationListener
import dev.anix.dash.protocol.LineMatch
import dev.anix.dash.state.GoogleTrip
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * In-app navigation: place search, routing and turn-by-turn guidance with rerouting and
 * spoken directions.
 *
 * Offline first: search reads the index built from the downloaded map, and routes come
 * from the BRouter engine on the phone when its road files cover the trip. With data,
 * search also asks Photon and the results are merged; routing falls back to the public
 * OSRM server when the trip leaves the offline area.
 */
class NavEngine(private val context: Context) : NavActions {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val prefs = context.getSharedPreferences("nav", Context.MODE_PRIVATE)
    private val router = OfflineRouter(context)
    private val index = PlaceIndex(context)
    private val offline = OfflineStore(context, router.segmentDir, index)
    private val voice = Voice(context)
    private val planner = VoicePlanner()
    @Volatile private var guidance: Guidance? = null
    private var searchJob: Job? = null
    private var routeJob: Job? = null
    private var pendingJob: Job? = null
    private var offlineJob: Job? = null
    private var offRouteFixes = 0
    private var lastRerouteMs = 0L
    private var arrivedAtMs = 0L

    fun start() {
        DashRepository.nav = this
        DashRepository.update {
            it.copy(home = loadPlace(KEY_HOME), recents = loadRecents(), voiceOn = prefs.getBoolean(KEY_VOICE, true),
                autoRoute = prefs.getBoolean(KEY_AUTO, false),
                navigateWith = runCatching { NavApp.valueOf(prefs.getString(KEY_NAV_APP, null) ?: "GOOGLE") }.getOrDefault(NavApp.GOOGLE),
                travelMode = runCatching { TravelMode.valueOf(prefs.getString(KEY_MODE, null) ?: "BIKE") }.getOrDefault(TravelMode.BIKE))
        }
        offline.load()
        scope.launch {
            DashRepository.state.map { it.position }.distinctUntilChanged().filterNotNull().collect(::onPosition)
        }
    }

    fun stop() {
        DashRepository.nav = null
        voice.shutdown()
        scope.cancel()
    }

    // --- search ------------------------------------------------------------

    override fun search(query: String) {
        searchJob?.cancel()
        val q = query.trim()
        if (q.length < 2) return clearSearch()
        DashRepository.update { it.copy(search = it.search.copy(query = q, loading = true, error = null)) }
        searchJob = scope.launch {
            delay(250) // wait for typing to pause
            val here = DashRepository.state.value.position
            val local = async { runCatching { index.search(q) }.getOrDefault(emptyList()) }
            val online = async {
                if (!online()) null
                else withTimeoutOrNull(6_000) { runCatching { photon(q, here) }.getOrNull() }
            }
            val localRows = local.await()
            // Show offline results straight away, then merge in online ones when they come.
            if (localRows.isNotEmpty()) publish(q, SearchRank.merge(q, here, listOf(localRows)), loading = true)
            val onlineRows = online.await()
            val merged = SearchRank.merge(q, here, listOfNotNull(localRows, onlineRows))
            val error = when {
                merged.isNotEmpty() -> null
                onlineRows == null && !index.exists() -> "No results. Download offline maps or connect to data to search."
                else -> "No places found"
            }
            publish(q, merged, loading = false, error = error)
        }
    }

    private fun publish(q: String, results: List<Place>, loading: Boolean, error: String? = null) =
        DashRepository.update { it.copy(search = SearchState(q, loading, results, error)) }

    /** Photon, biased to where you are and limited to the surrounding ~150 km when the position is known. */
    private fun photon(q: String, here: LatLon?): List<Place> {
        val url = buildString {
            append("$PHOTON?limit=10&q=").append(URLEncoder.encode(q, "UTF-8"))
            if (here != null) {
                append("&lat=${here.lat}&lon=${here.lon}&zoom=12&location_bias_scale=0.5")
                val d = 1.4
                append("&bbox=${here.lon - d},${here.lat - d},${here.lon + d},${here.lat + d}")
            }
        }
        val near = PhotonParser.parse(Http.get(url, 6_000))
        // Nothing close by: try again without the box (e.g. a far-away city).
        if (near.isNotEmpty() || here == null) return near
        return PhotonParser.parse(Http.get("$PHOTON?limit=10&q=${URLEncoder.encode(q, "UTF-8")}&lat=${here.lat}&lon=${here.lon}", 6_000))
    }

    override fun clearSearch() {
        searchJob?.cancel()
        DashRepository.update { it.copy(search = SearchState()) }
    }

    // --- shared places ---------------------------------------------------------

    override fun openShared(text: String, mode: ShareMode) {
        pendingJob?.cancel()
        pendingJob = scope.launch {
            // Data from the Shortcut: a ready-made route, or a link to open like any other.
            val data = RideData.find(text)
            val dataStops = data?.stops
            if (dataStops != null) return@launch openSharedRoute(dataStops, mode)
            val dataUrl = data?.url
            var full = dataUrl ?: text
            if (RouteLinks.find(full) == null && LocationLinks.find(full) == null) {
                val short = LocationLinks.shortLink(full)
                if (short != null) {
                    if (!online()) return@launch fail("That's a short Google link; it needs data to open.")
                    full = runCatching { Http.expand(short) }.getOrNull() ?: return@launch fail("Couldn't open that link.")
                }
            }
            // A whole route (start, stops, destination)?
            RouteLinks.find(full)?.let { stops -> return@launch openSharedRoute(stops, mode) }
            val found = LocationLinks.find(full)
            // Copy into locals: smart casts don't work on properties from the protocol module.
            val loc = found?.location
            val query = found?.query
            when {
                loc != null -> {
                    val label = found?.label ?: full.lineSequence().firstOrNull { it.isNotBlank() && !it.contains("http") }?.take(60)
                    val place = Place(label?.takeIf { it.isNotBlank() } ?: "Shared place",
                        "%.5f, %.5f".format(Locale.US, loc.lat, loc.lon), loc)
                    DashRepository.log("Shared place: ${place.name} ($mode)")
                    if (mode == ShareMode.NOW) {
                        DashRepository.update { it.copy(openMapRequest = System.currentTimeMillis()) }
                        navigateTo(place)
                        return@launch
                    }
                    val at = if (mode == ShareMode.COUNTDOWN) System.currentTimeMillis() + AUTO_START_MS else null
                    DashRepository.update { it.copy(pending = PendingPlace(place, autoStartAtMs = at), openMapRequest = System.currentTimeMillis()) }
                    if (mode == ShareMode.COUNTDOWN) {
                        delay(AUTO_START_MS)
                        if (DashRepository.state.value.pending?.place == place) navigateTo(place)
                    }
                }
                query != null -> {
                    DashRepository.update { it.copy(openMapRequest = System.currentTimeMillis()) }
                    search(query)
                }
                else -> fail("No place found in what was shared.")
            }
        }
    }

    override fun preview(place: Place) {
        pendingJob?.cancel()
        DashRepository.update { it.copy(pending = PendingPlace(place)) }
    }

    /**
     * A shared route: find every stop (offline index first, then online search), drop a
     * start that is where you already are, then preview or start it like a single place.
     */
    private suspend fun openSharedRoute(raw: List<RouteLinks.Stop>, mode: ShareMode) {
        val here = DashRepository.state.value.position
        var near = here
        val places = ArrayList<Place>()
        for ((i, stop) in raw.withIndex()) {
            if (stop.isCurrentLocation) { if (i == 0) continue else return fail("A stop in that route is \"your location\"; I can't use that.") }
            val place = resolveStop(stop, near)
            if (place == null) {
                // Google Maps knows places the dash's search doesn't: hand it the names.
                if (DashRepository.state.value.navigateWith == NavApp.GOOGLE && online() && openGoogleByName(raw, mode)) return
                return fail("Couldn't find \"${stop.name}\"" + if (online()) "." else " offline. Connect to data or download offline maps for that area.")
            }
            places += place
            near = place.location
        }
        // The start only matters if it's somewhere else (ride there first); otherwise start from here.
        if (raw.first().isCurrentLocation.not() && here != null && places.size > 1 &&
            Geo.distance(here, places.first().location) < START_IS_HERE_M) places.removeAt(0)
        if (places.isEmpty()) return fail("That route has no destination.")
        val dest = places.last()
        val stops = places.dropLast(1)
        DashRepository.log("Shared route: ${places.joinToString(" → ") { it.name }} ($mode)")
        when (mode) {
            ShareMode.NOW -> {
                DashRepository.update { it.copy(openMapRequest = System.currentTimeMillis()) }
                navigateTo(dest, stops)
            }
            else -> {
                val at = if (mode == ShareMode.COUNTDOWN) System.currentTimeMillis() + AUTO_START_MS else null
                DashRepository.update { it.copy(pending = PendingPlace(dest, stops, at), openMapRequest = System.currentTimeMillis()) }
                if (mode == ShareMode.COUNTDOWN) {
                    delay(AUTO_START_MS)
                    if (DashRepository.state.value.pending?.place == dest) navigateTo(dest, stops)
                }
            }
        }
    }

    /**
     * A route with a stop the dash couldn't place: open it in Google Maps by name instead
     * (navigating when [mode] is NOW, otherwise just showing it). The dash then has no pins
     * or stop checks for this trip, but Google's turns still show. False if Maps won't open.
     */
    private fun openGoogleByName(raw: List<RouteLinks.Stop>, mode: ShareMode): Boolean {
        fun spot(s: RouteLinks.Stop) = s.location?.let { "%.6f,%.6f".format(Locale.US, it.lat, it.lon) } ?: s.name
        val dest = raw.lastOrNull()?.let(::spot) ?: return false
        val from = raw.first().takeUnless { it.isCurrentLocation || raw.size < 2 }?.let(::spot)
        val via = raw.drop(1).dropLast(1).mapNotNull(::spot)
        val travel = when (DashRepository.state.value.travelMode) {
            TravelMode.CAR -> "driving"
            TravelMode.BIKE -> "two-wheeler"
            TravelMode.WALK -> "walking"
        }
        val url = buildString {
            append("https://www.google.com/maps/dir/?api=1&destination=").append(Uri.encode(dest))
            if (from != null) append("&origin=").append(Uri.encode(from))
            if (via.isNotEmpty()) append("&waypoints=").append(Uri.encode(via.joinToString("|")))
            append("&travelmode=").append(travel)
            if (mode == ShareMode.NOW) append("&dir_action=navigate")
        }
        val ok = runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).setPackage(GOOGLE_MAPS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.isSuccess
        DashRepository.log(if (ok) "Shared route opened in Google Maps by name ($mode)" else "Google Maps wouldn't open the route")
        return ok
    }

    private fun resolveStop(stop: RouteLinks.Stop, near: LatLon?): Place? {
        val name = stop.name
        val loc = stop.location
        if (loc != null) return Place(name ?: "%.5f, %.5f".format(Locale.US, loc.lat, loc.lon), name?.let { "" } ?: "Pinned point", loc)
        if (name == null) return null
        // Names from Google often carry a long address ("Thooval Waterfalls, Thooval, SH40, …,
        // Keralam 685514"), which search engines miss: try the whole name, then the first two
        // parts, then just the first, each offline and online.
        val parts = name.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        val tries = listOf(name, parts.take(2).joinToString(", "), parts.firstOrNull().orEmpty())
            .filter { it.isNotBlank() }.distinct()
        var best: Place? = null
        for (q in tries) {
            val local = runCatching { index.search(q) }.getOrDefault(emptyList())
            val remote = if (online()) runCatching { photon(q, near) }.getOrNull().orEmpty() else emptyList()
            best = SearchRank.merge(q, near, listOf(local, remote), limit = 1).firstOrNull()
            if (best != null) break
        }
        val found = best ?: return null
        return found.copy(name = name.substringBefore(',').trim().ifEmpty { found.name })
    }

    override fun cancelPending() {
        pendingJob?.cancel()
        DashRepository.update { it.copy(pending = null) }
    }

    private fun fail(msg: String) {
        DashRepository.update { it.copy(routeError = msg, openMapRequest = System.currentTimeMillis()) }
    }

    // --- routing -------------------------------------------------------------

    override fun navigateTo(place: Place, stops: List<Place>) {
        pendingJob?.cancel()
        DashRepository.update { it.copy(pending = null) }
        val from = DashRepository.state.value.position
        if (from == null) {
            DashRepository.update { it.copy(routeError = "Waiting for GPS. Try again in a moment.") }
            return
        }
        remember(place)
        if (DashRepository.state.value.navigateWith == NavApp.GOOGLE) {
            startGoogle(place, stops)
            return
        }
        requestRoute(from, place, stops, reroute = false)
    }

    /**
     * Hands the trip to Google Maps and starts its navigation. The dash plans nothing itself:
     * it shows Google's own turns, distances and ETA, read from Maps' navigation notification.
     */
    private fun startGoogle(place: Place, stops: List<Place>) {
        clearNavigation()
        val mode = when (DashRepository.state.value.travelMode) {
            TravelMode.CAR -> "driving"
            TravelMode.BIKE -> "two-wheeler"
            TravelMode.WALK -> "walking"
        }
        fun ll(p: Place) = "%.6f,%.6f".format(Locale.US, p.location.lat, p.location.lon)
        val url = buildString {
            append("https://www.google.com/maps/dir/?api=1&destination=").append(ll(place))
            if (stops.isNotEmpty()) append("&waypoints=").append(Uri.encode(stops.joinToString("|") { ll(it) }))
            append("&travelmode=").append(mode).append("&dir_action=navigate")
        }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            .setPackage(GOOGLE_MAPS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val started = runCatching { context.startActivity(intent) }.isSuccess
        if (!started) {
            DashRepository.update { it.copy(routeError = "Google Maps isn't installed on this phone.") }
            return
        }
        DashRepository.update { it.copy(googleTrip = GoogleTrip(place, stops, System.currentTimeMillis()), googleStopped = false, routeError = null) }
        // Optional (off by default): our own line for the map, shown only if it matches Google's distance (checked when
        // Google's first navigation notification arrives) and only while we stay on it.
        val from = DashRepository.state.value.position
        if (from != null && DashRepository.state.value.showRouteLine) routeJob = scope.launch {
            val (r, _, _) = findRoute(listOf(from) + stops.map { it.location } + place.location, stops)
            if (r != null) DashRepository.update { s ->
                s.copy(googleTrip = s.googleTrip?.takeIf { it.destination == place }?.copy(line = r.points, lineM = r.distanceM))
            }
        }
        DashRepository.log("Google Maps: navigating to ${place.name}" + if (stops.isEmpty()) "" else " via ${stops.size} stop(s)")
    }

    override fun openGoogleNav() {
        val intent = context.packageManager.getLaunchIntentForPackage(GOOGLE_MAPS)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) ?: return
        runCatching { context.startActivity(intent) }
    }

    override fun setNavApp(app: NavApp) {
        prefs.edit().putString(KEY_NAV_APP, app.name).apply()
        DashRepository.update { it.copy(navigateWith = app) }
        DashRepository.log("Navigate with: ${app.label}")
    }

    /** Arrival and stop alerts for a Google Maps trip, from the dash's own GPS. */
    private fun watchGoogleTrip(p: LatLon) {
        val trip = DashRepository.state.value.googleTrip ?: return
        val line = trip.shownLine
        if (line != null && LineMatch.offLine(p, line) > OFF_LINE_M) {
            DashRepository.update { it.copy(googleTrip = it.googleTrip?.copy(lineOk = false)) }
            DashRepository.log("Left the dash's line; Google's guidance only")
        }
        val next = trip.stops.firstOrNull()
        if (next != null && Geo.distance(p, next.location) < STOP_REACHED_M) {
            DashRepository.update { it.copy(googleTrip = trip.copy(stops = trip.stops.drop(1))) }
            reached(next.name, stop = true)
        } else if (next == null && Geo.distance(p, trip.destination.location) < ARRIVED_M) {
            DashRepository.update { it.copy(googleTrip = null) }
            reached(trip.destination.name, stop = false)
        }
    }

    /** A bubble for a reached stop or the destination. Google Maps speaks its own, and the
     * voice planner already says "You have arrived", so only the dash's stops are spoken here. */
    private fun reached(name: String, stop: Boolean, speak: Boolean = false) {
        DashRepository.log(if (stop) "Reached stop $name" else "Arrived at $name")
        DashRepository.notifyLocal(if (stop) "Stop reached" else "You have arrived", name)
        if (speak) voice.say("Stop reached: $name")
        if (!stop) HolderReminder.watch.onArrived(System.currentTimeMillis())
    }

    override fun stopNavigation() {
        val google = DashRepository.state.value.googleTrip != null
        clearNavigation()
        if (google) scope.launch { stopGoogle() }
    }

    /** Ends Google Maps' own navigation too, or says so when that didn't work. */
    private suspend fun stopGoogle() {
        val problem = when (MapsNotificationListener.isNavigating()) {
            false -> null
            null -> "Stop Google Maps too: open it and tap ✕. With notification access the dash can do that for you."
            true -> {
                // Until Google's notification goes away, keep its turns off the dash.
                DashRepository.update { it.copy(googleStopped = true, nav = null, navIcon = null) }
                val pressed = MapsNotificationListener.exitNavigation()
                DashRepository.log(if (pressed) "Asked Google Maps to exit navigation" else "No exit button on Google Maps' notification")
                if (pressed) delay(GOOGLE_EXIT_MS)
                if (MapsNotificationListener.isNavigating() == true) "Google Maps is still navigating. Open it and tap ✕ to stop it." else null
            }
        }
        // A new trip may have started meanwhile.
        if (problem != null) DashRepository.update { if (it.googleTrip != null || it.route != null) it else it.copy(routeError = problem) }
    }

    private fun clearNavigation() {
        DashRepository.update { it.copy(googleTrip = null) }
        routeJob?.cancel()
        guidance = null
        planner.reset()
        DashRepository.update {
            it.copy(route = null, nav = null, navIcon = null, routing = false, routeError = null, routeSource = null)
        }
    }

    override fun setHome(place: Place) {
        prefs.edit().putString(KEY_HOME, placeJson(place).toString()).apply()
        DashRepository.update { it.copy(home = place) }
        DashRepository.log("Home set to ${place.name}")
    }

    override fun goHome() {
        val home = DashRepository.state.value.home
        if (home == null) DashRepository.update { it.copy(routeError = "No Home yet: search a place and tap Set Home.") }
        else navigateTo(home)
    }

    override fun setAutoRoute(on: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO, on).apply()
        DashRepository.update { it.copy(autoRoute = on) }
    }

    override fun setVoice(on: Boolean) {
        prefs.edit().putBoolean(KEY_VOICE, on).apply()
        DashRepository.update { it.copy(voiceOn = on) }
        if (on) voice.say("Voice on")
    }

    override fun setTravelMode(mode: TravelMode) {
        prefs.edit().putString(KEY_MODE, mode.name).apply()
        DashRepository.update { it.copy(travelMode = mode) }
        DashRepository.log("Travel mode: ${mode.label}")
        // Re-plan a running route for the new mode.
        val s = DashRepository.state.value
        val r = s.route ?: return
        val here = s.position ?: return
        requestRoute(here, r.destination, r.stops, reroute = false)
    }

    private fun requestRoute(from: LatLon, to: Place, stops: List<Place>, reroute: Boolean) {
        routeJob?.cancel()
        DashRepository.update {
            it.copy(routing = true, routeError = null, route = it.route?.copy(rerouting = reroute))
        }
        routeJob = scope.launch {
            val (route, source, problem) = findRoute(listOf(from) + stops.map { it.location } + to.location, stops)
            if (route == null) {
                DashRepository.update {
                    it.copy(routing = false, routeError = problem, route = it.route?.copy(rerouting = false))
                }
                return@launch
            }
            guidance = Guidance(route)
            if (!reroute) planner.reset()
            offRouteFixes = 0; arrivedAtMs = 0
            lastRerouteMs = System.currentTimeMillis()
            DashRepository.update {
                it.copy(routing = false, route = RouteState(to, route.points, stops = stops), navIcon = null, routeSource = source)
            }
            DashRepository.log("${if (reroute) "Rerouted" else "Route"} to ${to.name} ($source): ${route.steps.size} steps, ${Geo.formatDistance(route.distanceM)}")
            if (reroute) voice.say("Rerouting")
            DashRepository.state.value.position?.let { onPosition(it) }
        }
    }

    /** Offline when the road files cover every point, otherwise online; returns (route, source, error text). */
    private fun findRoute(points: List<LatLon>, stops: List<Place>): Triple<Route?, String, String> {
        var offlineError: String? = null
        val mode = DashRepository.state.value.travelMode
        if (router.covers(points)) {
            router.route(points, mode).onSuccess { return Triple(RouteStops.addStops(it, stops.map { s -> s.name to s.location }), "offline", "") }
                .onFailure { offlineError = it.message; DashRepository.log("Offline routing failed: ${it.message}") }
        }
        if (online()) {
            val base = if (mode == TravelMode.WALK) OSRM_FOOT else OSRM
            val url = "$base/" + points.joinToString(";") { "${it.lon},${it.lat}" } + "?overview=full&geometries=geojson&steps=true"
            runCatching { OsrmParser.parse(Http.get(url)) }.getOrNull()?.let {
                // The public server only knows cars; a motorcycle in traffic is a little slower.
                val timed = if (mode == TravelMode.BIKE) it.copy(durationS = it.durationS * BIKE_TIME_FACTOR) else it
                return Triple(timed, "online", "")
            }
        }
        val msg = when {
            offlineError != null -> "No route found offline ($offlineError)."
            router.hasAnyData() -> "That place is outside your offline area, and there's no data connection."
            else -> "No data connection. Download offline maps to route without data."
        }
        return Triple(null, "", msg)
    }

    private fun onPosition(p: LatLon) {
        watchGoogleTrip(p)
        val g = guidance ?: return
        val s = g.update(p) ?: return
        val arrival = SimpleDateFormat(dev.anix.dash.state.clockPattern(DashRepository.state.value.clock24), Locale.getDefault()).format(Date(System.currentTimeMillis() + (s.remainingS * 1000).toLong()))
        DashRepository.update { it.copy(nav = s.toNavInfo(arrival)) }

        if (s.offRouteM < OFF_ROUTE_M) planner.next(s, DashRepository.state.value.speedKmh?.toFloat())?.let(voice::say)

        // A stop counts as reached within 60 m; reroutes then skip it.
        val next = DashRepository.state.value.route?.stops?.firstOrNull()
        if (next != null && Geo.distance(p, next.location) < STOP_REACHED_M) {
            DashRepository.update { st -> st.copy(route = st.route?.let { r -> r.copy(stops = r.stops.drop(1)) }) }
            reached(next.name, stop = true, speak = true)
        }

        if (s.arrived) {
            if (arrivedAtMs == 0L) {
                arrivedAtMs = System.currentTimeMillis()
                DashRepository.state.value.route?.destination?.name?.let { reached(it, stop = false) }
            }
            else if (System.currentTimeMillis() - arrivedAtMs > 30_000) stopNavigation()
            return
        }
        // Reroute after 3 fixes (~3 s) more than 60 m off the line, at most every 15 s.
        offRouteFixes = if (s.offRouteM > OFF_ROUTE_M) offRouteFixes + 1 else 0
        val current = DashRepository.state.value.route ?: return
        val dest = current.destination
        if (offRouteFixes >= 3 && System.currentTimeMillis() - lastRerouteMs > 15_000 && routeJob?.isActive != true) {
            offRouteFixes = 0
            requestRoute(p, dest, current.stops, reroute = true)
        }
    }

    // --- offline maps ----------------------------------------------------------

    override fun downloadOffline(radiusKm: Int, center: LatLon?) {
        val here = center ?: DashRepository.state.value.position
        if (here == null) {
            DashRepository.update { it.copy(offline = it.offline.copy(message = "No GPS fix yet. Pick \"Map view\" and move the map to the area you want.")) }
            return
        }
        if (!online()) {
            DashRepository.update { it.copy(offline = it.offline.copy(message = "Connect to Wi-Fi or data to download.")) }
            return
        }
        if (offlineJob?.isActive == true) return
        offlineJob = scope.launch { offline.download(here, radiusKm) }
    }

    override fun cancelOfflineDownload() {
        offlineJob?.cancel()
    }

    override fun deleteOffline() {
        offlineJob?.cancel()
        scope.launch { offline.delete() }
    }

    // --- storage ---------------------------------------------------------------

    private fun remember(place: Place) {
        val list = (listOf(place) + DashRepository.state.value.recents.filterNot {
            it.name == place.name && Geo.distance(it.location, place.location) < 100
        }).take(MAX_RECENTS)
        prefs.edit().putString(KEY_RECENTS, JSONArray(list.map(::placeJson)).toString()).apply()
        DashRepository.update { it.copy(recents = list) }
    }

    private fun loadRecents(): List<Place> = runCatching {
        val a = JSONArray(prefs.getString(KEY_RECENTS, "[]"))
        (0 until a.length()).mapNotNull { placeOf(a.getJSONObject(it)) }
    }.getOrDefault(emptyList())

    private fun loadPlace(key: String): Place? = prefs.getString(key, null)?.let { runCatching { placeOf(JSONObject(it)) }.getOrNull() }

    private fun placeJson(p: Place) = JSONObject()
        .put("name", p.name).put("detail", p.detail).put("kind", p.kind)
        .put("lat", p.location.lat).put("lon", p.location.lon)

    private fun placeOf(o: JSONObject): Place? = runCatching {
        Place(o.getString("name"), o.optString("detail"), LatLon(o.getDouble("lat"), o.getDouble("lon")), o.optString("kind"))
    }.getOrNull()

    private fun online(): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    private companion object {
        const val PHOTON = "https://photon.komoot.io/api/"
        const val OSRM = "https://router.project-osrm.org/route/v1/driving"
        const val OSRM_FOOT = "https://routing.openstreetmap.de/routed-foot/route/v1/foot"
        const val BIKE_TIME_FACTOR = 1.15
        const val KEY_MODE = "travel_mode"
        const val KEY_NAV_APP = "nav_app"
        const val GOOGLE_MAPS = "com.google.android.apps.maps"
        const val GOOGLE_EXIT_MS = 3_000L
        const val ARRIVED_M = 50.0
        const val OFF_LINE_M = 150.0
        const val OFF_ROUTE_M = 60.0
        const val STOP_REACHED_M = 60.0
        const val START_IS_HERE_M = 1_000.0
        const val KEY_HOME = "home"
        const val KEY_RECENTS = "recents"
        const val KEY_VOICE = "voice"
        const val KEY_AUTO = "auto_route"
        const val MAX_RECENTS = 8
        const val AUTO_START_MS = 6_000L
    }
}
