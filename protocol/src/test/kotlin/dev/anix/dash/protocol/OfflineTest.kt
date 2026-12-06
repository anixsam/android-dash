package dev.anix.dash.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class OfflineTest {
    // --- BRouter ---------------------------------------------------------------

    private val brouterJson = """
    {"type":"FeatureCollection","features":[{"type":"Feature","properties":{
      "creator":"BRouter-1.7","name":"x","track-length":"1200","total-time":"120",
      "voicehints":[[2,5,0,400.0,90],[4,13,2,300.0,45]],
      "times":[0,20,40,60,80,100,120]},
     "geometry":{"type":"LineString","coordinates":[
      [76.2600,9.9300,5],[76.2620,9.9300,5],[76.2640,9.9300,5],[76.2640,9.9320,5],
      [76.2640,9.9340,5],[76.2660,9.9340,5],[76.2680,9.9340,5]]}}]}
    """.trimIndent()

    @Test fun brouterTrackBecomesRoute() {
        val r = BRouterParser.parse(brouterJson)!!
        assertEquals(7, r.points.size)
        assertEquals(1200.0, r.distanceM, 0.1)
        assertEquals(120.0, r.durationS, 0.1)
        assertEquals(listOf(Maneuver.DEPART, Maneuver.RIGHT, Maneuver.ROUNDABOUT, Maneuver.ARRIVE), r.steps.map { it.maneuver })
        assertEquals("At the roundabout, take exit 2", r.steps[2].instruction)
        assertEquals(LatLon(9.93, 76.264), r.steps[1].location)
        assertEquals(40.0, r.steps[1].durationS, 0.01) // points 2 → 4
    }

    @Test fun brouterRouteDrivesGuidance() {
        val g = Guidance(BRouterParser.parse(brouterJson)!!)
        val s = g.update(LatLon(9.93, 76.2610))!!
        assertEquals(Maneuver.RIGHT, s.nextStep.maneuver)
        assertTrue(s.distanceToStepM in 300.0..350.0)
    }

    @Test fun segmentNames() {
        assertEquals("E75_N5.rd5", Segments.nameFor(LatLon(9.93, 76.26)))
        assertEquals("E75_N10.rd5", Segments.nameFor(LatLon(12.97, 77.59)))
        assertEquals("W5_S10.rd5", Segments.nameFor(LatLon(-7.0, -1.0)))
        val box = BBox.around(LatLon(9.93, 76.26), 100.0)
        assertEquals(setOf("E75_N5.rd5", "E75_N10.rd5"), Segments.namesFor(box).toSet())
    }

    @Test fun tileMathRoundTrips() {
        val x = Tiles.x(76.26, 14); val y = Tiles.y(9.93, 14)
        assertTrue(Tiles.lon(x.toDouble(), 14) <= 76.26 && Tiles.lon(x + 1.0, 14) > 76.26)
        assertTrue(Tiles.lat(y.toDouble(), 14) >= 9.93 && Tiles.lat(y + 1.0, 14) < 9.93)
    }

    // --- MVT --------------------------------------------------------------------

    /** Hand-encodes a one-layer tile with a named point and a named line. */
    private fun tile(): ByteArray {
        fun varint(o: ByteArrayOutputStream, v: Long) { var x = v; while (x and 0x7fL.inv() != 0L) { o.write(((x and 0x7f) or 0x80).toInt()); x = x ushr 7 }; o.write(x.toInt()) }
        fun field(o: ByteArrayOutputStream, n: Int, bytes: ByteArray) { varint(o, (n shl 3 or 2).toLong()); varint(o, bytes.size.toLong()); o.write(bytes) }
        fun msg(b: ByteArrayOutputStream.() -> Unit) = ByteArrayOutputStream().apply(b).toByteArray()
        fun packed(vararg v: Int) = msg { v.forEach { varint(this, it.toLong()) } }
        fun zz(n: Int) = (n shl 1) xor (n shr 31)
        fun str(s: String) = msg { field(this, 1, s.toByteArray()) }
        val point = msg {
            field(this, 2, packed(0, 0, 1, 1)) // name=Lulu Mall, class=mall
            varint(this, (3 shl 3).toLong()); varint(this, 1)
            field(this, 4, packed(9, zz(2048), zz(1024)))
        }
        val line = msg {
            field(this, 2, packed(0, 2))
            varint(this, (3 shl 3).toLong()); varint(this, 2)
            field(this, 4, packed(9, zz(0), zz(0), (2 shl 3) or 2, zz(100), zz(0), zz(100), zz(0)))
        }
        val layer = msg {
            varint(this, (15 shl 3).toLong()); varint(this, 2)
            field(this, 1, "poi".toByteArray())
            field(this, 2, point); field(this, 2, line)
            field(this, 3, "name".toByteArray()); field(this, 3, "class".toByteArray())
            field(this, 4, str("Lulu Mall")); field(this, 4, str("mall")); field(this, 4, str("NH 66"))
            varint(this, (5 shl 3).toLong()); varint(this, 4096)
        }
        return msg { field(this, 3, layer) }
    }

    @Test fun mvtDecodesNamesAndPoints() {
        val f = Mvt.decode(tile())
        assertEquals(2, f.size)
        assertEquals("Lulu Mall", f[0].props["name"])
        assertEquals("mall", f[0].props["class"])
        assertEquals(2048.0, f[0].x, 0.0); assertEquals(1024.0, f[0].y, 0.0)
        assertEquals(100.0, f[1].x, 0.0) // line → middle vertex
        assertTrue(Mvt.decode(tile(), setOf("place")).isEmpty())
    }

    @Test fun extractorMakesPlaces() {
        val p = PlaceExtractor.extract(tile(), 14, 11662, 7738)
        assertEquals(listOf("Lulu Mall", "NH 66"), p.map { it.name })
        assertEquals("mall", p[0].kind)
        val loc = p[0].location
        assertEquals(Tiles.lon(11662.5, 14), loc.lon, 1e-9)
        assertEquals(Tiles.lat(7738.25, 14), loc.lat, 1e-9)
    }

    // --- search -----------------------------------------------------------------

    @Test fun rankingPrefersCloseAndBetterMatches() {
        val here = LatLon(9.93, 76.26)
        val far = Place("Lulu Mall", "", LatLon(12.97, 77.59), "mall")
        val near = Place("Lulu Mall", "", LatLon(10.02, 76.31), "mall")
        val weak = Place("Lulu Hypermarket Mall Road", "", LatLon(9.94, 76.26), "shop")
        val r = SearchRank.merge("lulu mall", here, listOf(listOf(far, weak), listOf(near)))
        assertEquals(near, r.first())
        assertNull(SearchRank.score("xyz", "Lulu Mall", "", "mall", 10.0))
        assertNotNull(SearchRank.score("lul", "Lulu Mall", "", "mall", 10.0))
        assertNotNull(SearchRank.score("kochi", "കൊച്ചി", "Kochi", "city", 10.0))
    }

    @Test fun mergeDropsDuplicates() {
        val a = Place("Fort Kochi", "", LatLon(9.965, 76.242), "suburb")
        val b = Place("Fort Kochi", "Kerala", LatLon(9.966, 76.243))
        assertEquals(1, SearchRank.merge("fort kochi", null, listOf(listOf(a), listOf(b))).size)
    }

    @Test fun normalizeStripsAccentsAndPunctuation() {
        assertEquals("cafe de l ile", SearchText.normalize("Café de l'Île"))
    }

    // --- links ------------------------------------------------------------------

    @Test fun parsesCommonLocationLinks() {
        fun at(t: String) = LocationLinks.find(t)?.location
        assertEquals(LatLon(9.9312, 76.2673), at("geo:9.9312,76.2673"))
        assertEquals(LatLon(9.9312, 76.2673), at("geo:0,0?q=9.9312,76.2673(Office)"))
        assertEquals("Office", LocationLinks.find("geo:0,0?q=9.9312,76.2673(Office)")?.label)
        assertEquals(LatLon(9.9312, 76.2673), at("My location: https://maps.google.com/maps?q=9.9312%2C76.2673&z=17&hl=en"))
        assertEquals(LatLon(9.9312, 76.2673), at("https://www.google.com/maps/place/Marine+Drive/@9.98,76.27,15z/data=!3d9.9312!4d76.2673"))
        assertEquals("Marine Drive", LocationLinks.find("https://www.google.com/maps/place/Marine+Drive/@9.98,76.27,15z/data=!3d9.9312!4d76.2673")?.label)
        assertEquals(LatLon(9.9312, 76.2673), at("https://www.google.com/maps/dir/?api=1&destination=9.9312,76.2673"))
        assertEquals(LatLon(9.9312, 76.2673), at("https://maps.apple.com/?ll=9.9312,76.2673&q=Dropped%20Pin"))
        assertEquals(LatLon(9.9312, 76.2673), at("meet at 9.9312, 76.2673 ok"))
        assertEquals("Lulu Mall Kochi", LocationLinks.find("https://www.google.com/maps/search/?api=1&query=Lulu+Mall+Kochi")?.query)
        assertNull(LocationLinks.find("see you at 5, bring 2.5 litres"))
        assertEquals("https://maps.app.goo.gl/AbC123", LocationLinks.shortLink("Check https://maps.app.goo.gl/AbC123 now"))
        assertTrue(LocationLinks.hasLocation("https://maps.app.goo.gl/AbC123"))
    }

    // --- voice ------------------------------------------------------------------

    @Test fun voiceSpeaksEachStageOnce() {
        val step = RouteStep(Maneuver.RIGHT, "Turn right", LatLon(1.0, 1.0), 0.0, 0.0)
        fun st(d: Double) = GuidanceState(step, d, 2000.0, 200.0, 0.0, false)
        val v = VoicePlanner()
        assertEquals("In 600 metres, turn right", v.next(st(620.0), 30f))
        assertNull(v.next(st(600.0), 30f))
        assertNull(v.next(st(300.0), 30f))
        assertEquals("In 150 metres, turn right", v.next(st(150.0), 30f))
        assertEquals("Turn right", v.next(st(30.0), 30f))
        assertNull(v.next(st(10.0), 30f))
        assertEquals("You have arrived", v.next(GuidanceState(step, 0.0, 10.0, 1.0, 0.0, true), 10f))
    }
}
