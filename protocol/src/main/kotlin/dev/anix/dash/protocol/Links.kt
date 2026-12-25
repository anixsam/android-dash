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

    /** The first web or `geo:` link in [text], trimmed of trailing punctuation, or null. */
    fun firstLink(text: String): String? = url.find(text)?.value?.trimEnd('.', ',')?.let { u ->
        if (u.endsWith(")") && '(' !in u) u.dropLast(1) else u
    }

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

/**
 * A route sent as data in a notification, by the "Send to Ride Dash" iPhone Shortcut:
 *
 *     {"rd":1, "to":[9.9816,76.2999,"Marine Drive"], "via":[[10.0,76.3,"Fuel"]], "go":true}
 *
 * - `to`, `from` and each `via`: `[lat, lon]`, `[lat, lon, "name"]`, `{"lat":…,"lon":…,"name":…}`
 *   or just a name / address to look up.
 * - `url`: a Maps link instead (or as well); used when there's no `to`.
 * - `go`: true starts at once, false opens it on the map, missing shows a bubble with Go and
 *   Google Maps so the rider picks.
 *
 * The `"rd"` key marks the notification as data, so the dash hides it instead of showing a bubble.
 */
object RideData {
    /** Only the iPhone's Shortcuts app may send data; anyone can type it into a chat. */
    fun isTrustedSender(appId: String): Boolean = appId.startsWith("com.apple.shortcuts", ignoreCase = true)

    data class Message(val stops: List<RouteLinks.Stop>?, val url: String?, val go: Boolean?)

    /**
     * A Google Maps directions link for [m] (start, stops, destination), so Google Maps can show
     * the route without the dash starting it; or the message's own url. Null when neither.
     */
    fun mapsUrl(m: Message): String? {
        val stops = m.stops ?: return m.url
        fun spot(s: RouteLinks.Stop) = s.location?.let { "${it.lat},${it.lon}" } ?: s.name
        val dest = stops.lastOrNull()?.let(::spot) ?: return m.url
        val from = stops.first().takeUnless { it.isCurrentLocation }?.let(::spot)
        val via = stops.drop(1).dropLast(1).mapNotNull(::spot)
        fun enc(v: String) = java.net.URLEncoder.encode(v, "UTF-8")
        return buildString {
            append("https://www.google.com/maps/dir/?api=1&destination=").append(enc(dest))
            if (from != null) append("&origin=").append(enc(from))
            if (via.isNotEmpty()) append("&waypoints=").append(enc(via.joinToString("|")))
        }
    }

    /** True if [text] carries a Ride Dash data message (even a broken one, so it's never shown raw). */
    fun isData(text: String): Boolean = Regex(""""rd"\s*:""").containsMatchIn(normalize(text))

    fun find(text: String): Message? {
        val t = normalize(text)
        val start = Regex("""\{\s*"rd"\s*:""").find(t)?.range?.first
            ?: t.indexOf('{').takeIf { it >= 0 && isData(t) } ?: return null
        val end = t.lastIndexOf('}')
        val o = (if (end > start) runCatching { org.json.JSONObject(t.substring(start, end + 1)) }.getOrNull() else null)
            ?: return salvage(t.substring(start))
        val to = stop(o.opt("to"))
        val from = stop(o.opt("from"))
        val via = o.optJSONArray("via")?.let { a -> (0 until a.length()).mapNotNull { stop(a.opt(it)) } }.orEmpty()
        val url = o.optString("url").trim().takeIf { it.startsWith("http") || it.startsWith("geo:") }
        if (to == null && url == null) return null
        val stops = to?.let { listOf(from ?: RouteLinks.Stop(null, null)) + via + it }
        val go = if (o.has("go") && !o.isNull("go")) o.optBoolean("go") else null
        return Message(stops, url, go)
    }

    /**
     * A message iOS cut short (a long Maps link can pass the notification length limit):
     * keep the link as far as it got. The place and route parts of a Google link come
     * before the long data part, so a cut link usually still works.
     */
    private fun salvage(t: String): Message? {
        val url = Regex(""""url"\s*:\s*"((?:https?://|geo:)[^"\s]+)""").find(t)?.groupValues?.get(1) ?: return null
        val go = Regex(""""go"\s*:\s*(true|false)""").find(t)?.groupValues?.get(1)?.toBooleanStrictOrNull()
        return Message(null, url, go)
    }

    private fun stop(v: Any?): RouteLinks.Stop? = when (v) {
        is org.json.JSONArray -> {
            val lat = v.optDouble(0); val lon = v.optDouble(1)
            if (lat.isNaN() || lon.isNaN() || lat !in -90.0..90.0 || lon !in -180.0..180.0) null
            else RouteLinks.Stop(v.optString(2).trim().takeIf { it.isNotEmpty() && it != "null" }, LatLon(lat, lon))
        }
        is org.json.JSONObject -> {
            val name = v.optString("name").trim().takeIf { it.isNotEmpty() }
            val lat = v.optDouble("lat"); val lon = v.optDouble("lon", v.optDouble("lng"))
            when {
                !lat.isNaN() && !lon.isNaN() -> RouteLinks.Stop(name, LatLon(lat, lon))
                name != null -> RouteLinks.Stop(name, null)
                else -> null
            }
        }
        is String -> {
            val s = v.trim()
            val m = Regex("""^(-?\d{1,2}(?:\.\d+)?)\s*,\s*(-?\d{1,3}(?:\.\d+)?)$""").find(s)
            when {
                m != null -> RouteLinks.Stop(null, LatLon(m.groupValues[1].toDouble(), m.groupValues[2].toDouble()))
                s.isNotEmpty() -> RouteLinks.Stop(s, null)
                else -> null
            }
        }
        else -> null
    }

    // iOS keyboards and some Shortcut actions turn " into curly quotes.
    private fun normalize(text: String) = text.replace('\u201C', '"').replace('\u201D', '"').replace('\u2033', '"')
}
