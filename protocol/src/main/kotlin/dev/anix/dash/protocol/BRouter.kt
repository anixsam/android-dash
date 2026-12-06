package dev.anix.dash.protocol

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.floor

/**
 * Parses BRouter's GeoJSON track (trackFormat json, turnInstructionMode 2) into a [Route].
 *
 * `properties.voicehints` rows are `[pointIndex, command, roundaboutExit, distanceToNext, angle]`;
 * commands follow BRouter's VoiceHint numbering (1 straight, 2 left, 3 slight left, 4 sharp
 * left, 5 right, 6 slight right, 7 sharp right, 8 keep left, 9 keep right, 10/11/15 U-turn,
 * 13/14 roundabout, 16 beeline, 17 exit left, 18 exit right). BRouter has no street names in
 * its hints, so instructions are plain ("Turn right").
 */
object BRouterParser {
    fun parse(json: String): Route? {
        val f = JSONObject(json).optJSONArray("features")?.optJSONObject(0) ?: return null
        val coords = f.getJSONObject("geometry").getJSONArray("coordinates")
        val points = (0 until coords.length()).map { coords.getJSONArray(it).let { c -> LatLon(c.getDouble(1), c.getDouble(0)) } }
        if (points.size < 2) return null
        val props = f.getJSONObject("properties")
        val length = props.optString("track-length").toDoubleOrNull() ?: pathLength(points)
        val times = props.optJSONArray("times")
        val totalS = props.optString("total-time").toDoubleOrNull()?.takeIf { it > 0 } ?: (length / 11.0) // ~40 km/h if BRouter gave no time
        fun timeAt(i: Int): Double = times?.takeIf { it.length() > i }?.optDouble(i) ?: (totalS * i / points.lastIndex)

        val hints = props.optJSONArray("voicehints") ?: JSONArray()
        // Each step runs from its own point to the next step's point.
        val raw = buildList {
            add(Triple(0, Maneuver.DEPART, "Start riding"))
            for (i in 0 until hints.length()) {
                val h = hints.getJSONArray(i)
                val idx = h.getInt(0).coerceIn(0, points.lastIndex)
                val (m, text) = describe(h.getInt(1), h.optInt(2))
                add(Triple(idx, m, text))
            }
            add(Triple(points.lastIndex, Maneuver.ARRIVE, "Arrive at your destination"))
        }
        val along = DoubleArray(points.size).also { a -> for (i in 1 until points.size) a[i] = a[i - 1] + Geo.distance(points[i - 1], points[i]) }
        val steps = raw.mapIndexed { n, (idx, m, text) ->
            val next = raw.getOrNull(n + 1)?.first ?: idx
            RouteStep(m, text, points[idx], along[next] - along[idx], (timeAt(next) - timeAt(idx)).coerceAtLeast(0.0))
        }
        return Route(points, steps, length, totalS)
    }

    private fun describe(cmd: Int, exit: Int): Pair<Maneuver, String> = when (cmd) {
        1 -> Maneuver.STRAIGHT to "Continue straight"
        2 -> Maneuver.LEFT to "Turn left"
        3 -> Maneuver.SLIGHT_LEFT to "Bear left"
        4 -> Maneuver.SHARP_LEFT to "Turn sharp left"
        5 -> Maneuver.RIGHT to "Turn right"
        6 -> Maneuver.SLIGHT_RIGHT to "Bear right"
        7 -> Maneuver.SHARP_RIGHT to "Turn sharp right"
        8, 17 -> Maneuver.SLIGHT_LEFT to if (cmd == 17) "Take the exit on the left" else "Keep left"
        9, 18 -> Maneuver.SLIGHT_RIGHT to if (cmd == 18) "Take the exit on the right" else "Keep right"
        10, 11, 15 -> Maneuver.UTURN to "Make a U-turn"
        13, 14 -> Maneuver.ROUNDABOUT to if (exit > 0) "At the roundabout, take exit $exit" else "Enter the roundabout"
        else -> Maneuver.STRAIGHT to "Continue"
    }

    private fun pathLength(p: List<LatLon>) = p.zipWithNext { a, b -> Geo.distance(a, b) }.sum()
}

/** BRouter's road data comes in 5°×5° files named after their south-west corner. */
object Segments {
    /** File name such as `E75_N10.rd5` for a point inside that 5° square. */
    fun nameFor(p: LatLon): String {
        val lon = (floor(p.lon / 5.0) * 5).toInt()
        val lat = (floor(p.lat / 5.0) * 5).toInt()
        val ew = if (lon < 0) "W${-lon}" else "E$lon"
        val ns = if (lat < 0) "S${-lat}" else "N$lat"
        return "${ew}_$ns.rd5"
    }

    /** All segment files touching the box. */
    fun namesFor(box: BBox): List<String> {
        val out = linkedSetOf<String>()
        var lat = floor(box.south / 5.0) * 5
        while (lat <= box.north) {
            var lon = floor(box.west / 5.0) * 5
            while (lon <= box.east) {
                out += nameFor(LatLon(lat + 2.5, lon + 2.5))
                lon += 5
            }
            lat += 5
        }
        return out.toList()
    }
}
