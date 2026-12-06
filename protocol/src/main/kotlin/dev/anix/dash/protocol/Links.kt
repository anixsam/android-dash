package dev.anix.dash.protocol

import java.net.URLDecoder

/**
 * Finds a destination in shared text: `geo:` URIs, Google Maps and Apple Maps links,
 * WhatsApp/Telegram location messages (which are Google Maps links), and bare
 * "lat, lon" pairs. Short links (maps.app.goo.gl, goo.gl/maps) carry no coordinates;
 * [shortLink] finds them so the caller can expand them online.
 */
object LocationLinks {
    data class Found(val location: LatLon?, val label: String?, val query: String?)

    private val url = Regex("""(geo:[^\s]+|https?://[^\s<>"]+)""", RegexOption.IGNORE_CASE)
    private val pair = Regex("""(-?\d{1,2}\.\d{3,})\s*,\s*(-?\d{1,3}\.\d{3,})""")
    private val short = Regex("""https?://(maps\.app\.goo\.gl|goo\.gl/maps|g\.co/kgs)/[^\s<>"]+""", RegexOption.IGNORE_CASE)

    fun shortLink(text: String): String? = short.find(text)?.value

    /** True when [text] holds anything this parser could use, including a short link. */
    fun hasLocation(text: String): Boolean = find(text) != null || shortLink(text) != null

    fun find(text: String): Found? {
        for (m in url.findAll(text)) {
            var u = m.value.trimEnd('.', ',')
            if (u.endsWith(")") && '(' !in u) u = u.dropLast(1) // "(see https://…)"
            parseUrl(u)?.let { return it }
        }
        return pair.find(text)?.let { m -> coords(m.groupValues[1], m.groupValues[2])?.let { Found(it, null, null) } }
    }

    private fun parseUrl(u: String): Found? {
        val lower = u.lowercase()
        if (lower.startsWith("geo:")) return parseGeo(u)
        val isMaps = "google." in lower && ("/maps" in lower || "maps.google" in lower) || "maps.apple.com" in lower ||
            "openstreetmap.org" in lower || "osm.org" in lower
        if (!isMaps) return null
        val params = query(u)
        // Google: .../@lat,lon,17z  ·  ?q=lat,lon  ·  ?query=lat,lon  ·  ?destination=lat,lon  ·  !3dLAT!4dLON
        Regex("""!3d(-?\d+\.\d+)!4d(-?\d+\.\d+)""").find(u)?.let { m -> coords(m.groupValues[1], m.groupValues[2])?.let { return Found(it, label(u, params), null) } }
        for (key in listOf("destination", "daddr", "q", "query", "ll", "sll", "center", "mlat")) {
            val v = params[key] ?: continue
            if (key == "mlat") return coords(v, params["mlon"] ?: continue)?.let { Found(it, null, null) }
            pair.find(v)?.let { m -> coords(m.groupValues[1], m.groupValues[2])?.let { return Found(it, label(u, params), null) } }
        }
        Regex("""@(-?\d+\.\d+),(-?\d+\.\d+)""").find(u)?.let { m -> coords(m.groupValues[1], m.groupValues[2])?.let { return Found(it, label(u, params), null) } }
        Regex("""#map=\d+/(-?\d+\.\d+)/(-?\d+\.\d+)""").find(u)?.let { m -> coords(m.groupValues[1], m.groupValues[2])?.let { return Found(it, null, null) } }
        // A link with only a place name or address: search for it.
        val text = params["destination"] ?: params["daddr"] ?: params["q"] ?: params["query"]
            ?: Regex("""/maps/(?:place|search)/([^/@?]+)""").find(u)?.groupValues?.get(1)?.let(::decode)
        return text?.takeIf { it.isNotBlank() }?.let { Found(null, null, it.trim()) }
    }

    private fun parseGeo(u: String): Found? {
        // geo:lat,lon  ·  geo:lat,lon?q=lat,lon(Label)  ·  geo:0,0?q=address
        val body = u.substring(4)
        val path = body.substringBefore('?')
        val params = query(u)
        val q = params["q"]
        if (q != null) {
            pair.find(q)?.let { m ->
                val label = Regex("""\((.+)\)""").find(q)?.groupValues?.get(1)
                coords(m.groupValues[1], m.groupValues[2])?.let { return Found(it, label, null) }
            }
        }
        val parts = path.split(',', ';')
        val here = if (parts.size >= 2) coords(parts[0], parts[1]) else null
        if (here != null && !(here.lat == 0.0 && here.lon == 0.0)) return Found(here, null, null)
        return q?.takeIf { it.isNotBlank() }?.let { Found(null, null, it) }
    }

    private fun label(u: String, params: Map<String, String>): String? =
        Regex("""/maps/place/([^/@?]+)""").find(u)?.groupValues?.get(1)?.let(::decode)?.takeIf { pair.find(it) == null }
            ?: params["name"]

    private fun query(u: String): Map<String, String> =
        u.substringAfter('?', "").substringBefore('#').split('&').mapNotNull {
            val k = it.substringBefore('=', "")
            if (k.isEmpty()) null else k.lowercase() to decode(it.substringAfter('='))
        }.toMap()

    private fun decode(s: String) = runCatching { URLDecoder.decode(s, "UTF-8") }.getOrDefault(s.replace('+', ' '))

    private fun coords(a: String, b: String): LatLon? {
        val lat = a.trim().toDoubleOrNull() ?: return null
        val lon = b.trim().toDoubleOrNull() ?: return null
        if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
        return LatLon(lat, lon)
    }
}

/**
 * Decides when to speak a turn: once far out (if the step is long enough), once about
 * 150–200 m before it, and once right at it. Each (step, stage) is spoken once.
 */
class VoicePlanner {
    private val spoken = HashSet<String>()

    fun reset() = spoken.clear()

    /** Text to speak now, or null. [speedKmh] stretches the "soon" distance at higher speed. */
    fun next(s: GuidanceState, speedKmh: Float?): String? {
        val step = s.nextStep
        val key = "${step.location.lat},${step.location.lon},${step.maneuver}"
        val d = s.distanceToStepM
        val soon = if ((speedKmh ?: 0f) > 60f) 300.0 else 160.0
        val stage = when {
            s.arrived -> "arrived"
            d <= 35 -> "now"
            d <= soon -> "soon"
            d in 450.0..900.0 && step.maneuver != Maneuver.ARRIVE -> "far"
            else -> return null
        }
        // Don't say "in 500 m" after already saying "soon"/"now" for this step.
        if (stage == "far" && ("$key|soon" in spoken || "$key|now" in spoken)) return null
        if (stage == "soon" && "$key|now" in spoken) return null
        if (!spoken.add("$key|$stage")) return null
        val what = step.instruction.replaceFirstChar { it.lowercase() }
        return when (stage) {
            "arrived" -> "You have arrived"
            "now" -> step.instruction
            else -> "In ${spokenDistance(d)}, $what"
        }
    }

    private fun spokenDistance(m: Double): String = when {
        m >= 950 -> "${"%.1f".format(m / 1000).removeSuffix(".0")} kilometres"
        m >= 100 -> "${((m / 50).toInt() * 50)} metres"
        else -> "${((m / 10).toInt() * 10).coerceAtLeast(10)} metres"
    }
}

/**
 * A shared route: start, stops and destination, as found in Google Maps directions links
 * (`/maps/dir/A/B/C`, `?api=1&origin=&waypoints=&destination=`, legacy `saddr`/`daddr`)
 * and Apple Maps links (`saddr`, `daddr`). A stop with neither name nor location means
 * "current location"; a stop with only a name needs a search to find it.
 */
object RouteLinks {
    data class Stop(val name: String?, val location: LatLon?) {
        val isCurrentLocation get() = name == null && location == null
    }

    /** The stops from start to destination (at least two), or null if [text] has no route link. */
    fun find(text: String): List<Stop>? {
        val url = Regex("""https?://[^\s<>"]+""").findAll(text).map { it.value.trimEnd('.', ',') }
            .firstOrNull { "/maps/dir" in it || "saddr=" in it || "daddr=" in it || ("api=1" in it && "destination=" in it) }
            ?: return null
        val stops = googleDir(url) ?: params(url)
        return stops?.takeIf { it.size >= 2 }
    }

    private fun googleDir(url: String): List<Stop>? {
        val path = Regex("""/maps/dir/([^?#]*)""").find(url)?.groupValues?.get(1)?.takeIf { it.isNotBlank() } ?: return null
        val segments = path.split('/').takeWhile { !it.startsWith("@") && !it.startsWith("data=") && !it.startsWith("am=") }
        if (segments.isEmpty()) return null
        val stops = segments.map(::stopOf).toMutableList()
        // Named stops' coordinates sit in the data blob as !1d<lon>!2d<lat>, in order.
        val coords = Regex("""!1d(-?\d+\.\d+)!2d(-?\d+\.\d+)""").findAll(url)
            .map { LatLon(it.groupValues[2].toDouble(), it.groupValues[1].toDouble()) }.toList()
        val named = stops.indices.filter { stops[it].location == null && stops[it].name != null }
        if (coords.isNotEmpty()) named.zip(coords).forEach { (i, c) -> stops[i] = stops[i].copy(location = c) }
        return stops
    }

    private fun params(url: String): List<Stop>? {
        val q = url.substringAfter('?', "").substringBefore('#').split('&').mapNotNull {
            val k = it.substringBefore('=', "")
            if (k.isEmpty()) null else k.lowercase() to decode(it.substringAfter('='))
        }.toMap()
        val origin = q["origin"] ?: q["saddr"]
        val dest = q["destination"] ?: q["daddr"] ?: return null
        val via = q["waypoints"]?.split('|').orEmpty()
        // Old-style daddr can chain stops: "A to:B to:C".
        val chain = dest.split(Regex("""\s+to:""")).map { it.trim() }
        return (listOf(origin.orEmpty()) + via + chain).map(::stopOf)
    }

    private fun stopOf(raw: String): Stop {
        val s = decode(raw).trim()
        if (s.isEmpty() || s.equals("My Location", true) || s.equals("Your location", true) || s.equals("Current Location", true)) {
            return Stop(null, null)
        }
        val pair = Regex("""^(-?\d{1,2}\.\d+)\s*,\s*(-?\d{1,3}\.\d+)$""").find(s)
        if (pair != null) {
            val lat = pair.groupValues[1].toDouble(); val lon = pair.groupValues[2].toDouble()
            if (lat in -90.0..90.0 && lon in -180.0..180.0) return Stop(null, LatLon(lat, lon))
        }
        return Stop(s, null)
    }

    private fun decode(s: String) = runCatching { URLDecoder.decode(s, "UTF-8") }.getOrDefault(s.replace('+', ' '))
}
