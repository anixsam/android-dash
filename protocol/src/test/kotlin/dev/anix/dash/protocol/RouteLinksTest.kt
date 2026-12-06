package dev.anix.dash.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteLinksTest {
    @Test fun googleDirectionsWithNamesAndDataCoordinates() {
        val url = "https://www.google.com/maps/dir/Lulu+Mall,+Edappally/Marine+Drive,+Kochi/Fort+Kochi/@9.98,76.27,13z/" +
            "data=!3m1!4b1!4m20!4m19!1m5!1m1!1s0x1:0x2!2m2!1d76.3077!2d10.0271!1m5!1m1!1s0x3:0x4!2m2!1d76.2768!2d9.9772" +
            "!1m5!1m1!1s0x5:0x6!2m2!1d76.2425!2d9.9658!3e0"
        val s = RouteLinks.find("Route: $url")!!
        assertEquals(listOf("Lulu Mall, Edappally", "Marine Drive, Kochi", "Fort Kochi"), s.map { it.name })
        assertEquals(LatLon(10.0271, 76.3077), s[0].location)
        assertEquals(LatLon(9.9658, 76.2425), s[2].location)
    }

    @Test fun googleDirectionsFromCurrentLocationWithCoordinates() {
        val s = RouteLinks.find("https://www.google.com/maps/dir//9.9312,76.2673/10.0271,76.3077/@9.9,76.2,12z")!!
        assertTrue(s[0].isCurrentLocation)
        assertEquals(LatLon(9.9312, 76.2673), s[1].location)
        assertEquals(LatLon(10.0271, 76.3077), s[2].location)
    }

    @Test fun googleApiLinkWithWaypoints() {
        val s = RouteLinks.find("https://www.google.com/maps/dir/?api=1&origin=Aluva&destination=Fort%20Kochi&waypoints=Kaloor%7C9.9772,76.2768")!!
        assertEquals(listOf("Aluva", "Kaloor", null, "Fort Kochi"), s.map { it.name })
        assertEquals(LatLon(9.9772, 76.2768), s[2].location)
    }

    @Test fun appleMapsFromTo() {
        val s = RouteLinks.find("https://maps.apple.com/?saddr=Current%20Location&daddr=9.9658,76.2425&dirflg=d")!!
        assertTrue(s[0].isCurrentLocation)
        assertEquals(LatLon(9.9658, 76.2425), s[1].location)
    }

    @Test fun plainPlaceLinkIsNotARoute() {
        assertNull(RouteLinks.find("https://maps.google.com/maps?q=9.93,76.26"))
        assertNull(RouteLinks.find("hello"))
    }

    @Test fun stopsAreMergedIntoRouteSteps() {
        val pts = (0..10).map { LatLon(9.93, 76.26 + it * 0.001) }
        val steps = listOf(
            RouteStep(Maneuver.DEPART, "Start", pts[0], 0.0, 0.0),
            RouteStep(Maneuver.RIGHT, "Turn right", pts[7], 0.0, 0.0),
            RouteStep(Maneuver.ARRIVE, "Arrive", pts[10], 0.0, 0.0),
        )
        val r = RouteStops.addStops(Route(pts, steps, 1000.0, 100.0), listOf("Cafe" to LatLon(9.9301, 76.264)))
        assertEquals(listOf("Start", "Stop 1 reached: Cafe", "Turn right", "Arrive"), r.steps.map { it.instruction })
        assertEquals(pts[4], r.steps[1].location)
    }
}
