package dev.anix.dash.protocol

import java.text.Normalizer
import kotlin.math.ln

/** A row of the offline search index. [alt] is the English or Latin name when [name] is in another script. */
data class IndexedPlace(val name: String, val alt: String, val kind: String, val location: LatLon)

/**
 * Pulls searchable places out of OpenMapTiles-schema vector tiles (the schema OpenFreeMap
 * serves): towns and areas, points of interest, named roads, airports, peaks and water.
 */
object PlaceExtractor {
    val LAYERS = setOf("place", "poi", "transportation_name", "aerodrome_label", "mountain_peak", "water_name", "park")

    fun extract(tile: ByteArray, z: Int, x: Int, y: Int): List<IndexedPlace> =
        Mvt.decode(tile, LAYERS).mapNotNull { f ->
            val p = f.props
            val name = (p["name"] as? String)?.trim().orEmpty()
            val en = listOf("name:en", "name_en", "name:latin", "name_int")
                .firstNotNullOfOrNull { (p[it] as? String)?.trim()?.takeIf(String::isNotEmpty) }.orEmpty()
            val main = name.ifEmpty { en }
            if (main.isEmpty()) return@mapNotNull null
            val kind = when (f.layer) {
                "transportation_name" -> "road"
                "aerodrome_label" -> "airport"
                "mountain_peak" -> "peak"
                "water_name" -> "water"
                "park" -> "park"
                else -> ((p["subclass"] ?: p["class"]) as? String).orEmpty()
            }
            IndexedPlace(main, en.takeIf { it != main }.orEmpty(), kind, f.location(z, x, y))
        }

    /** Drops repeats of the same name and kind within roughly 1 km (roads and areas span many tiles). */
    fun dedupe(places: Sequence<IndexedPlace>): List<IndexedPlace> {
        val seen = HashSet<String>()
        return places.filter { p ->
            seen.add("${SearchText.normalize(p.name)}|${p.kind}|${(p.location.lat * 100).toInt()}|${(p.location.lon * 100).toInt()}")
        }.toList()
    }
}

object SearchText {
    /** Lower case, accents removed, punctuation turned into spaces. */
    fun normalize(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .lowercase()
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .trim()

    fun tokens(s: String): List<String> = normalize(s).split(' ').filter { it.isNotEmpty() }
}

/**
 * Orders search results: how well the text matches first, then what kind of place it is,
 * then how far away it is. Every query word must start some word of the name.
 */
object SearchRank {
    fun score(query: String, name: String, alt: String, kind: String, distanceM: Double?): Double? {
        val q = SearchText.tokens(query)
        if (q.isEmpty()) return null
        val best = listOf(name, alt).filter { it.isNotEmpty() }.mapNotNull { text(q, it) }.maxOrNull() ?: return null
        val km = (distanceM ?: 50_000.0) / 1000.0
        return best + kindBonus(kind) - 1.6 * ln(1.0 + km)
    }

    private fun text(q: List<String>, name: String): Double? {
        val words = SearchText.tokens(name)
        if (words.isEmpty()) return null
        if (!q.all { t -> words.any { it.startsWith(t) } }) return null
        val joinedQ = q.joinToString(" ")
        val joinedN = words.joinToString(" ")
        return when {
            joinedN == joinedQ -> 10.0
            joinedN.startsWith(joinedQ) -> 7.0
            q.all { t -> words.any { it == t } } -> 5.0
            else -> 3.0
        } - 0.15 * (words.size - q.size).coerceAtLeast(0)
    }

    fun kindBonus(kind: String): Double = when (kind) {
        "city" -> 4.0
        "town" -> 3.0
        "airport", "railway", "station", "bus_station", "hospital", "fuel" -> 2.0
        "village", "suburb", "neighbourhood", "quarter", "hamlet" -> 1.5
        "road" -> 0.5
        else -> 1.0
    }

    /** Joins offline and online results, best first, dropping near-duplicates (same name within 300 m). */
    fun merge(query: String, here: LatLon?, lists: List<List<Place>>, limit: Int = 12): List<Place> {
        val scored = lists.flatten().mapNotNull { p ->
            val d = here?.let { Geo.distance(it, p.location) }
            // Online results already passed the geocoder's own matching; keep them even when
            // the words differ (e.g. a house number), just ranked lower.
            (score(query, p.name, p.detail, p.kind, d) ?: (kindBonus(p.kind) - 1.6 * ln(1.0 + (d ?: 50_000.0) / 1000.0)))
                .let { p to it }
        }.sortedByDescending { it.second }
        val out = ArrayList<Place>()
        for ((p, _) in scored) {
            val dup = out.any { o -> SearchText.normalize(o.name) == SearchText.normalize(p.name) && Geo.distance(o.location, p.location) < 300 }
            if (!dup) out += p
            if (out.size >= limit) break
        }
        return out
    }
}
