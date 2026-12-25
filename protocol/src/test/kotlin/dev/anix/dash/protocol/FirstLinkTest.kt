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
