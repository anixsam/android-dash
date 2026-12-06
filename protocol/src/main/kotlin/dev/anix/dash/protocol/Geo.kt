package dev.anix.dash.protocol

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

data class LatLon(val lat: Double, val lon: Double)

object Geo {
    private const val R = 6_371_000.0

    /** Great-circle distance in metres. */
    fun distance(a: LatLon, b: LatLon): Double {
        val dLat = Math.toRadians(b.lat - a.lat)
        val dLon = Math.toRadians(b.lon - a.lon)
        val h = sin(dLat / 2).let { it * it } +
            cos(Math.toRadians(a.lat)) * cos(Math.toRadians(b.lat)) * sin(dLon / 2).let { it * it }
        return 2 * R * atan2(sqrt(h), sqrt(1 - h))
    }

    /** Initial bearing from [a] to [b], degrees 0..360. */
    fun bearing(a: LatLon, b: LatLon): Double {
        val p1 = Math.toRadians(a.lat); val p2 = Math.toRadians(b.lat)
        val dl = Math.toRadians(b.lon - a.lon)
        val y = sin(dl) * cos(p2)
        val x = cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(dl)
        return (Math.toDegrees(atan2(y, x)) + 360) % 360
    }

    /**
     * Closest point to [p] on segment [a]-[b]: returns (distance in metres from p,
     * fraction 0..1 along the segment). Flat-earth maths is fine at street scale.
     */
    fun projectOnSegment(p: LatLon, a: LatLon, b: LatLon): Pair<Double, Double> {
        val k = cos(Math.toRadians(p.lat))
        val ax = a.lon * k; val ay = a.lat
        val bx = b.lon * k; val by = b.lat
        val px = p.lon * k; val py = p.lat
        val dx = bx - ax; val dy = by - ay
        val len2 = dx * dx + dy * dy
        val t = if (len2 == 0.0) 0.0 else (((px - ax) * dx + (py - ay) * dy) / len2).coerceIn(0.0, 1.0)
        val q = LatLon(a.lat + (b.lat - a.lat) * t, a.lon + (b.lon - a.lon) * t)
        return distance(p, q) to t
    }

    /** "300 m", "1.2 km", "18 km". Rounded the way a rider wants to read it. */
    fun formatDistance(m: Double): String = when {
        m < 100 -> "${(m / 10).roundToInt() * 10} m"
        m < 1_000 -> "${(m / 50).roundToInt() * 50} m"
        m < 10_000 -> "%.1f km".format(m / 1000)
        else -> "${(m / 1000).roundToInt()} km"
    }

    /** "8 min", "1 hr 5 min". */
    fun formatDuration(s: Double): String {
        val min = (s / 60).roundToInt().coerceAtLeast(1)
        return if (min < 60) "$min min" else "${min / 60} hr ${min % 60} min"
    }
}

data class BBox(val south: Double, val west: Double, val north: Double, val east: Double) {
    fun contains(p: LatLon) = p.lat in south..north && p.lon in west..east

    companion object {
        /** A square box reaching [radiusKm] from [c] in each direction. */
        fun around(c: LatLon, radiusKm: Double): BBox {
            val dLat = radiusKm / 111.32
            val dLon = radiusKm / (111.32 * kotlin.math.cos(Math.toRadians(c.lat)).coerceAtLeast(0.05))
            return BBox(c.lat - dLat, c.lon - dLon, c.lat + dLat, c.lon + dLon)
        }
    }
}

/** Web-Mercator ("slippy map") tile maths. */
object Tiles {
    fun x(lon: Double, z: Int): Int = ((lon + 180.0) / 360.0 * (1 shl z)).toInt().coerceIn(0, (1 shl z) - 1)
    fun y(lat: Double, z: Int): Int {
        val r = Math.toRadians(lat.coerceIn(-85.0511, 85.0511))
        return ((1 - kotlin.math.ln(kotlin.math.tan(r) + 1 / kotlin.math.cos(r)) / Math.PI) / 2 * (1 shl z)).toInt().coerceIn(0, (1 shl z) - 1)
    }
    fun lon(x: Double, z: Int): Double = x / (1 shl z) * 360.0 - 180.0
    fun lat(y: Double, z: Int): Double {
        val n = Math.PI - 2.0 * Math.PI * y / (1 shl z)
        return Math.toDegrees(kotlin.math.atan(kotlin.math.sinh(n)))
    }
    /** Number of tiles covering [box] at zoom [z]. */
    fun count(box: BBox, z: Int): Long =
        (x(box.east, z) - x(box.west, z) + 1).toLong() * (y(box.south, z) - y(box.north, z) + 1)
}
