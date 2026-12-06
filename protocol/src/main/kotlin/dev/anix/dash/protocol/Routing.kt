package dev.anix.dash.protocol

import org.json.JSONArray
import org.json.JSONObject

/** What the arrow on the turn banner shows. */
enum class Maneuver {
    DEPART, STRAIGHT, SLIGHT_LEFT, LEFT, SHARP_LEFT, SLIGHT_RIGHT, RIGHT, SHARP_RIGHT, UTURN, ROUNDABOUT, ARRIVE
}

data class RouteStep(
    val maneuver: Maneuver,
    val instruction: String,
    val location: LatLon,
    val distanceM: Double,
    val durationS: Double,
)

data class Route(
    val points: List<LatLon>,
    val steps: List<RouteStep>,
    val distanceM: Double,
    val durationS: Double,
)

/** A search result or saved place. [kind] is a short label such as "cafe" or "town" (may be empty). */
data class Place(val name: String, val detail: String, val location: LatLon, val kind: String = "")

/**
 * Parses an OSRM `/route/v1/driving/...?overview=full&geometries=geojson&steps=true`
 * response into a [Route]. See https://project-osrm.org/docs/v5.24.0/api/#route-service
 */
object OsrmParser {
    fun parse(json: String): Route? {
        val root = JSONObject(json)
        if (root.optString("code") != "Ok") return null
        val r = root.optJSONArray("routes")?.optJSONObject(0) ?: return null
        val coords = r.getJSONObject("geometry").getJSONArray("coordinates")
        val points = (0 until coords.length()).map { coords.getJSONArray(it).toLatLon() }
        val steps = buildList {
            val legs = r.getJSONArray("legs")
            for (l in 0 until legs.length()) {
                val s = legs.getJSONObject(l).getJSONArray("steps")
                for (i in 0 until s.length()) add(step(s.getJSONObject(i)))
            }
        }
        return Route(points, steps, r.getDouble("distance"), r.getDouble("duration"))
    }

    private fun JSONArray.toLatLon() = LatLon(lat = getDouble(1), lon = getDouble(0))

    private fun step(s: JSONObject): RouteStep {
        val m = s.getJSONObject("maneuver")
        val type = m.optString("type")
        val modifier = m.optString("modifier", "")
        val name = listOf(s.optString("name"), s.optString("ref")).firstOrNull { it.isNotBlank() }.orEmpty()
        val exit = m.optInt("exit", 0)
        return RouteStep(
            maneuver = maneuverOf(type, modifier),
            instruction = instruction(type, modifier, name, exit),
            location = m.getJSONArray("location").toLatLon(),
            distanceM = s.optDouble("distance", 0.0),
            durationS = s.optDouble("duration", 0.0),
        )
    }

    private fun maneuverOf(type: String, modifier: String): Maneuver = when {
        type == "depart" -> Maneuver.DEPART
        type == "arrive" -> Maneuver.ARRIVE
        type in setOf("roundabout", "rotary", "roundabout turn", "exit roundabout", "exit rotary") -> Maneuver.ROUNDABOUT
        else -> when (modifier) {
            "uturn" -> Maneuver.UTURN
            "sharp right" -> Maneuver.SHARP_RIGHT
            "right" -> Maneuver.RIGHT
            "slight right" -> Maneuver.SLIGHT_RIGHT
            "slight left" -> Maneuver.SLIGHT_LEFT
            "left" -> Maneuver.LEFT
            "sharp left" -> Maneuver.SHARP_LEFT
            else -> Maneuver.STRAIGHT
        }
    }

    private fun instruction(type: String, modifier: String, name: String, exit: Int): String {
        val onto = if (name.isNotBlank()) " onto $name" else ""
        val side = modifier.replace("slight ", "").replace("sharp ", "")
        return when {
            type == "depart" -> if (name.isNotBlank()) "Start on $name" else "Start riding"
            type == "arrive" -> "Arrive at your destination"
            modifier == "uturn" -> "Make a U-turn$onto"
            type in setOf("roundabout", "rotary") ->
                if (exit > 0) "At the roundabout, take exit $exit$onto" else "Enter the roundabout$onto"
            type == "exit roundabout" || type == "exit rotary" -> "Exit the roundabout$onto"
            type == "fork" -> "Keep $side$onto"
            type == "merge" -> "Merge $side$onto"
            type == "on ramp" -> "Take the ramp$onto"
            type == "off ramp" -> "Take the exit$onto"
            type == "new name" || type == "continue" || modifier == "straight" || modifier.isEmpty() ->
                if (name.isNotBlank()) "Continue on $name" else "Continue straight"
            else -> "Turn ${modifier.replace("sharp", "sharp").trim()}$onto"
        }
    }
}

/** Parses a Photon geocoder response (https://photon.komoot.io). */
object PhotonParser {
    fun parse(json: String): List<Place> {
        val features = JSONObject(json).optJSONArray("features") ?: return emptyList()
        return (0 until features.length()).mapNotNull { i ->
            val f = features.getJSONObject(i)
            val c = f.optJSONObject("geometry")?.optJSONArray("coordinates") ?: return@mapNotNull null
            val p = f.optJSONObject("properties") ?: JSONObject()
            val street = listOf(p.optString("street"), p.optString("housenumber")).filter { it.isNotBlank() }.joinToString(" ")
            val name = p.optString("name").ifBlank { street }.ifBlank { return@mapNotNull null }
            val detail = listOf(street.takeIf { it != name }, p.optString("district"), p.optString("city"), p.optString("state"))
                .filterNot { it.isNullOrBlank() }.distinct().joinToString(", ")
            Place(name, detail, LatLon(lat = c.getDouble(1), lon = c.getDouble(0)))
        }
    }
}
