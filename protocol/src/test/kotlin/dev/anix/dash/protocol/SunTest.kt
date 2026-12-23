package dev.anix.dash.protocol

import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SunTest {
    private val kochi = LatLon(9.9816, 76.2999)
    private fun at(utc: String) = Sun.elevationDeg(kochi, Instant.parse(utc).toEpochMilli())

    @Test fun kochiInDecember() {
        assertTrue(at("2026-12-23T06:53:00Z") in 55.5..57.5) // solar noon: 90 - 9.98 - 23.43 = 56.6
        assertTrue(at("2026-12-23T12:39:00Z") in -2.0..1.5)  // sunset, about 18:09 IST
        assertTrue(at("2026-12-23T18:30:00Z") < -60)         // midnight IST
    }

    @Test fun equinoxNoonOnTheEquator() {
        assertTrue(Sun.elevationDeg(LatLon(0.0, 0.0), Instant.parse("2026-03-20T12:07:00Z").toEpochMilli()) > 88)
    }

    @Test fun brightness() {
        assertEquals(1f, Sun.brightness(30.0))
        assertEquals(0.35f, Sun.brightness(-20.0))
        assertTrue(Sun.brightness(0.0) in 0.6f..0.75f)
    }
}
