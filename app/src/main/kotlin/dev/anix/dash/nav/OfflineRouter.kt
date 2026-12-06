package dev.anix.dash.nav

import android.content.Context
import btools.router.FormatJson
import btools.router.OsmNodeNamed
import btools.router.RoutingContext
import btools.router.RoutingEngine
import dev.anix.dash.protocol.BRouterParser
import dev.anix.dash.protocol.LatLon
import dev.anix.dash.protocol.Route
import dev.anix.dash.protocol.Segments
import dev.anix.dash.state.TravelMode
import java.io.File

/**
 * Offline routing with the BRouter engine built into the app. Needs the `.rd5` road
 * files for the area in [segmentDir] (downloaded by the Offline maps panel).
 *
 * - Car: BRouter's kinematic car profile, 90 km/h target speed.
 * - Bike (motorcycle): the same profile at 70 km/h, avoiding expressways (most ban two-wheelers).
 * - Walk: the hiking profile, timed at 4.7 km/h.
 */
class OfflineRouter(private val context: Context) {
    val segmentDir = File(context.filesDir, "brouter/segments4").apply { mkdirs() }
    private val profileDir = File(context.filesDir, "brouter/profiles2").apply { mkdirs() }

    /** True when the road files for both ends are on the phone. */
    /** True when the road files for every point are on the phone. */
    fun covers(points: List<LatLon>): Boolean = points.all { File(segmentDir, Segments.nameFor(it)).isFile }

    fun hasAnyData(): Boolean = segmentDir.listFiles { f -> f.name.endsWith(".rd5") }?.isNotEmpty() == true

    /** Runs BRouter. Slow on long routes (a few seconds); call off the main thread. */
    @Synchronized
    /** A route through [points] in order (start, stops…, destination). */
    fun route(points: List<LatLon>, mode: TravelMode = TravelMode.BIKE): Result<Route> = runCatching {
        installProfile()
        val rc = RoutingContext().apply {
            localFunction = File(profileDir, if (mode == TravelMode.WALK) WALK_PROFILE else PROFILE).absolutePath
            turnInstructionMode = 2 // locus-style hints: includes exits and roundabouts
            keyValues = when (mode) {
                TravelMode.CAR -> hashMapOf("vmax" to "90")
                TravelMode.BIKE -> hashMapOf("vmax" to "70", "avoid_motorways" to "true")
                TravelMode.WALK -> hashMapOf()
            }
        }
        val engine = RoutingEngine(null, null, segmentDir, points.mapIndexed { i, p -> node("p$i", p) }, rc)
        engine.quite = true
        engine.doRun(45_000)
        engine.errorMessage?.let { error(it) }
        val track = engine.foundTrack ?: error("no route found")
        val route = BRouterParser.parse(FormatJson(rc).format(track)) ?: error("empty route")
        if (mode == TravelMode.WALK) route.copy(durationS = route.distanceM / WALK_MS) else route
    }

    private fun node(name: String, p: LatLon) = OsmNodeNamed().apply {
        this.name = name
        ilon = 180_000_000 + (p.lon * 1_000_000 + 0.5).toInt()
        ilat = 90_000_000 + (p.lat * 1_000_000 + 0.5).toInt()
    }

    /** Copies the profile and its lookup table out of the APK once per app version. */
    private fun installProfile() {
        val stamp = File(profileDir, ".version")
        val version = context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode.toString()
        if (stamp.isFile && stamp.readText() == version && File(profileDir, WALK_PROFILE).isFile) return
        for (name in listOf(PROFILE, WALK_PROFILE, "lookups.dat")) {
            context.assets.open("brouter/$name").use { input -> File(profileDir, name).outputStream().use { input.copyTo(it) } }
        }
        stamp.writeText(version)
    }

    private companion object {
        const val PROFILE = "car-vario.brf"
        const val WALK_PROFILE = "hiking-mountain.brf"
        const val WALK_MS = 1.3 // 4.7 km/h
    }
}
