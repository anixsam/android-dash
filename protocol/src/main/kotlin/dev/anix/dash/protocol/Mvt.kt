package dev.anix.dash.protocol

/**
 * Minimal Mapbox Vector Tile (MVT 2.1) reader: enough to pull named features and one
 * representative point each out of a tile, for the offline search index.
 * Spec: https://github.com/mapbox/vector-tile-spec/tree/master/2.1
 */
object Mvt {
    class Feature(val layer: String, val props: Map<String, Any>, val type: Int, val x: Double, val y: Double, val extent: Int) {
        /** The feature's point on the map, for the tile at [z]/[tx]/[ty]. */
        fun location(z: Int, tx: Int, ty: Int) =
            LatLon(lat = Tiles.lat(ty + y / extent, z), lon = Tiles.lon(tx + x / extent, z))
    }

    /** Features in [layers] (all layers if empty) that have at least one property. */
    fun decode(tile: ByteArray, layers: Set<String> = emptySet()): List<Feature> {
        val out = ArrayList<Feature>()
        val r = Pb(tile, 0, tile.size)
        while (r.more()) {
            val (field, wire) = r.tag()
            if (field == 3 && wire == 2) {
                val (s, e) = r.lenRange()
                readLayer(Pb(tile, s, e), layers, out)
            } else r.skip(wire)
        }
        return out
    }

    private fun readLayer(r: Pb, wanted: Set<String>, out: MutableList<Feature>) {
        var name = ""
        var extent = 4096
        val keys = ArrayList<String>()
        val values = ArrayList<Any>()
        val features = ArrayList<IntArray>() // start, end of each feature message
        while (r.more()) {
            val (field, wire) = r.tag()
            when {
                field == 1 && wire == 2 -> name = r.string()
                field == 2 && wire == 2 -> r.lenRange().let { features += intArrayOf(it.first, it.second) }
                field == 3 && wire == 2 -> keys += r.string()
                field == 4 && wire == 2 -> r.lenRange().let { values += readValue(Pb(r.buf, it.first, it.second)) }
                field == 5 && wire == 0 -> extent = r.varint().toInt()
                else -> r.skip(wire)
            }
        }
        if (wanted.isNotEmpty() && name !in wanted) return
        for (f in features) readFeature(Pb(r.buf, f[0], f[1]), name, extent, keys, values)?.let(out::add)
    }

    private fun readFeature(r: Pb, layer: String, extent: Int, keys: List<String>, values: List<Any>): Feature? {
        var type = 0
        var tags: IntArray? = null
        var geom: IntArray? = null
        while (r.more()) {
            val (field, wire) = r.tag()
            when {
                field == 2 && wire == 2 -> tags = r.packed()
                field == 3 && wire == 0 -> type = r.varint().toInt()
                field == 4 && wire == 2 -> geom = r.packed()
                else -> r.skip(wire)
            }
        }
        val t = tags ?: return null
        if (t.isEmpty()) return null
        val props = HashMap<String, Any>(t.size / 2)
        for (i in 0 until t.size - 1 step 2) {
            val k = keys.getOrNull(t[i]) ?: continue
            val v = values.getOrNull(t[i + 1]) ?: continue
            props[k] = v
        }
        val (x, y) = point(geom ?: return null, type) ?: return null
        return Feature(layer, props, type, x, y, extent)
    }

    /** Point → itself; line → its middle vertex; polygon → mean of its first ring. */
    private fun point(g: IntArray, type: Int): Pair<Double, Double>? {
        val xs = ArrayList<Int>(); val ys = ArrayList<Int>()
        var x = 0; var y = 0; var i = 0; var rings = 0
        while (i < g.size) {
            val cmd = g[i] and 7; val count = g[i] ushr 3; i++
            when (cmd) {
                1, 2 -> {
                    if (cmd == 1) rings++
                    repeat(count) {
                        if (i + 1 >= g.size) return@repeat
                        x += zigzag(g[i]); y += zigzag(g[i + 1]); i += 2
                        if (type != 3 || rings == 1) { xs += x; ys += y }
                    }
                }
                7 -> Unit
                else -> return null
            }
            if (type == 3 && rings > 1) break
        }
        if (xs.isEmpty()) return null
        return when (type) {
            2 -> xs[xs.size / 2].toDouble() to ys[ys.size / 2].toDouble()
            3 -> xs.average() to ys.average()
            else -> xs[0].toDouble() to ys[0].toDouble()
        }
    }

    private fun zigzag(n: Int) = (n ushr 1) xor -(n and 1)

    private fun readValue(r: Pb): Any {
        var v: Any = ""
        while (r.more()) {
            val (field, wire) = r.tag()
            v = when (field) {
                1 -> r.string()
                2 -> Float.fromBits(r.fixed32())
                3 -> Double.fromBits(r.fixed64())
                4, 5 -> r.varint()
                6 -> r.varint().let { (it ushr 1) xor -(it and 1) }
                7 -> r.varint() != 0L
                else -> { r.skip(wire); v }
            }
        }
        return v
    }

    /** A tiny protobuf reader over buf[pos, end). */
    private class Pb(val buf: ByteArray, var pos: Int, val end: Int) {
        fun more() = pos < end
        fun varint(): Long {
            var shift = 0; var result = 0L
            while (pos < end) {
                val b = buf[pos++].toInt()
                result = result or ((b and 0x7f).toLong() shl shift)
                if (b and 0x80 == 0) return result
                shift += 7
            }
            return result
        }
        fun tag(): Pair<Int, Int> = varint().toInt().let { (it ushr 3) to (it and 7) }
        fun lenRange(): Pair<Int, Int> { val n = varint().toInt(); val s = pos; pos += n; return s to minOf(pos, end) }
        fun string(): String { val (s, e) = lenRange(); return String(buf, s, e - s, Charsets.UTF_8) }
        fun fixed32(): Int { var v = 0; for (i in 0 until 4) v = v or ((buf[pos + i].toInt() and 0xff) shl (8 * i)); pos += 4; return v }
        fun fixed64(): Long { var v = 0L; for (i in 0 until 8) v = v or ((buf[pos + i].toLong() and 0xff) shl (8 * i)); pos += 8; return v }
        fun packed(): IntArray {
            val (s, e) = lenRange()
            val sub = Pb(buf, s, e)
            val out = ArrayList<Int>()
            while (sub.more()) out += sub.varint().toInt()
            return out.toIntArray()
        }
        fun skip(wire: Int) {
            when (wire) {
                0 -> varint()
                1 -> pos += 8
                2 -> lenRange()
                5 -> pos += 4
                else -> pos = end
            }
        }
    }
}
