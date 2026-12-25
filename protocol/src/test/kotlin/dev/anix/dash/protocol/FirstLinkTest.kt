package dev.anix.dash.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FirstLinkTest {
    @Test fun findsWebLinkAndTrimsPunctuation() {
        assertEquals("https://youtu.be/abc", LocationLinks.firstLink("Watch this https://youtu.be/abc."))
        assertEquals("https://example.com/a", LocationLinks.firstLink("(see https://example.com/a)"))
    }

    @Test fun findsGeoAndMapsLinks() {
        assertEquals("https://maps.app.goo.gl/xyz", LocationLinks.firstLink("Here: https://maps.app.goo.gl/xyz"))
        assertEquals("geo:9.98,76.27", LocationLinks.firstLink("geo:9.98,76.27"))
    }

    @Test fun noLink() = assertNull(LocationLinks.firstLink("See you at 5"))
}

class RideDataMapsUrlTest {
    @Test fun routeWithStopsBecomesDirectionsLink() {
        val m = RideData.find("""{"rd":1,"to":[9.9816,76.2999,"Marine Drive"],"via":[[10.0,76.3,"Fuel"]]}""")!!
        assertEquals(
            "https://www.google.com/maps/dir/?api=1&destination=9.9816%2C76.2999&waypoints=10.0%2C76.3",
            RideData.mapsUrl(m),
        )
    }

    @Test fun urlOnlyKeepsUrl() {
        val m = RideData.find("""{"rd":1,"url":"https://maps.app.goo.gl/xyz"}""")!!
        assertEquals("https://maps.app.goo.gl/xyz", RideData.mapsUrl(m))
    }
}
