package dev.anix.dash.protocol

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RoutingTest {
    // About 1 km north, then about 1 km east.
    private val osrm = """
    {"code":"Ok","routes":[{"distance":2000.0,"duration":240.0,
      "geometry":{"type":"LineString","coordinates":[[77.5900,12.9700],[77.5900,12.9790],[77.5992,12.9790]]},
      "legs":[{"steps":[
        {"distance":1000.0,"duration":120.0,"name":"Church Street","maneuver":{"type":"depart","modifier":"straight","location":[77.5900,12.9700]}},
        {"distance":1000.0,"duration":120.0,"name":"MG Road","maneuver":{"type":"turn","modifier":"right","location":[77.5900,12.9790]}},
        {"distance":0.0,"duration":0.0,"name":"MG Road","maneuver":{"type":"arrive","location":[77.5992,12.9790]}}
      ]}]}]}
    """.trimIndent()

    @Test fun parsesOsrmRoute() {
        val r = assertNotNull(OsrmParser.parse(osrm))
        assertEquals(3, r.points.size)
        assertEquals(LatLon(12.9790, 77.5900), r.points[1])
        assertEquals(listOf(Maneuver.DEPART, Maneuver.RIGHT, Maneuver.ARRIVE), r.steps.map { it.maneuver })
        assertEquals("Turn right onto MG Road", r.steps[1].instruction)
        assertEquals("Arrive at your destination", r.steps[2].instruction)
    }

    @Test fun rejectsErrorResponses() {
        assertNull(OsrmParser.parse("""{"code":"NoRoute","message":"Impossible route"}"""))
    }

    @Test fun roundaboutAndForkWording() {
        val json = osrm
            .replace(""""type":"turn","modifier":"right"""", """"type":"roundabout","modifier":"right","exit":2""")
        val r = OsrmParser.parse(json)!!
        assertEquals(Maneuver.ROUNDABOUT, r.steps[1].maneuver)
        assertEquals("At the roundabout, take exit 2 onto MG Road", r.steps[1].instruction)
        val fork = OsrmParser.parse(osrm.replace(""""type":"turn","modifier":"right"""", """"type":"fork","modifier":"slight left""""))!!
        assertEquals("Keep left onto MG Road", fork.steps[1].instruction)
        assertEquals(Maneuver.SLIGHT_LEFT, fork.steps[1].maneuver)
    }

    @Test fun guidanceCountsDownToTheTurn() {
        val g = Guidance(OsrmParser.parse(osrm)!!)
        // 300 m before the corner, 3 m off the road.
        val s = assertNotNull(g.update(LatLon(12.9763, 77.59003)))
        assertEquals(Maneuver.RIGHT, s.nextStep.maneuver)
        assertTrue(s.distanceToStepM in 290.0..310.0, "distance ${s.distanceToStepM}")
        assertTrue(s.offRouteM < 10, "off ${s.offRouteM}")
        assertTrue(s.remainingM in 1250.0..1350.0, "remaining ${s.remainingM}")
        assertEquals("300 m", s.toNavInfo(null).distance)
    }

    @Test fun afterTheTurnTheNextStepIsArrival() {
        val g = Guidance(OsrmParser.parse(osrm)!!)
        g.update(LatLon(12.9785, 77.5900))
        val s = g.update(LatLon(12.9790, 77.5950))!!
        assertEquals(Maneuver.ARRIVE, s.nextStep.maneuver)
        assertTrue(!s.arrived)
        val end = g.update(LatLon(12.9790, 77.5991))!!
        assertTrue(end.arrived)
        assertEquals("You have arrived", end.toNavInfo(null).instruction)
    }

    @Test fun detectsLeavingTheRoute() {
        val g = Guidance(OsrmParser.parse(osrm)!!)
        val s = g.update(LatLon(12.9750, 77.5950))!! // ~550 m east of the first road
        assertTrue(s.offRouteM > 400, "off ${s.offRouteM}")
    }

    @Test fun formatsDistancesAndTimes() {
        assertEquals("80 m", Geo.formatDistance(78.0))
        assertEquals("300 m", Geo.formatDistance(312.0))
        assertEquals("1.2 km", Geo.formatDistance(1234.0))
        assertEquals("18 km", Geo.formatDistance(18_400.0))
        assertEquals("8 min", Geo.formatDuration(480.0))
        assertEquals("1 hr 5 min", Geo.formatDuration(3900.0))
    }

    @Test fun parsesPhotonResults() {
        val json = """
        {"features":[
          {"geometry":{"type":"Point","coordinates":[77.6101,12.9756]},
           "properties":{"name":"Cubbon Park","city":"Bengaluru","state":"Karnataka","country":"India"}},
          {"geometry":{"type":"Point","coordinates":[77.6,12.9]},
           "properties":{"street":"MG Road","housenumber":"12","city":"Bengaluru"}},
          {"geometry":{"type":"Point","coordinates":[1,2]},"properties":{}}
        ]}""".trimIndent()
        val places = PhotonParser.parse(json)
        assertEquals(2, places.size)
        assertEquals(Place("Cubbon Park", "Bengaluru, Karnataka", LatLon(12.9756, 77.6101)), places[0])
        assertEquals("MG Road 12", places[1].name)
        assertEquals("Bengaluru", places[1].detail)
    }
}
