package dev.anix.dash.protocol

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RideDataTest {
    @Test fun routeWithStops() {
        val m = RideData.find("""{"rd":1,"to":[9.9816,76.2999,"Marine Drive"],"via":[[10.0,76.3,"Fuel"],"Lulu Mall"],"go":true}""")!!
        val s = m.stops!!
        assertEquals(4, s.size)
        assertTrue(s[0].isCurrentLocation)
        assertEquals("Fuel", s[1].name)
        assertEquals(LatLon(10.0, 76.3), s[1].location)
        assertEquals("Lulu Mall", s[2].name)
        assertNull(s[2].location)
        assertEquals("Marine Drive", s[3].name)
        assertEquals(true, m.go)
    }

    @Test fun objectsCurlyQuotesAndTitleAround() {
        val text = "Ride Dash\n\n{\u201Crd\u201D:1,\u201Cfrom\u201D:{\u201Clat\u201D:10.1,\u201Clon\u201D:76.2},\u201Cto\u201D:\u201C9.98, 76.29\u201D}"
        val m = RideData.find(text)!!
        assertEquals(LatLon(10.1, 76.2), m.stops!![0].location)
        assertEquals(LatLon(9.98, 76.29), m.stops!![1].location)
        assertNull(m.go)
    }

    @Test fun urlOnly() {
        val m = RideData.find("""{"rd":1,"url":"https://www.google.com/maps/dir/A/B","go":false}""")!!
        assertNull(m.stops)
        assertEquals("https://www.google.com/maps/dir/A/B", m.url)
        assertEquals(false, m.go)
    }

    @Test fun notData() {
        assertFalse(RideData.isData("Meet at {the usual} place"))
        assertNull(RideData.find("""{"to":[1,2]}"""))
        assertTrue(RideData.isData("""{"rd":1,"to":"""))
        assertNull(RideData.find("""{"rd":1,"to":"""))
        // Cut off by the notification length limit: keep the link.
        val cut = RideData.find("""{"rd":1,"go":true,"url":"https://www.google.com/maps/dir/A/B/data=!4m2!4m1!3""")!!
        assertEquals("https://www.google.com/maps/dir/A/B/data=!4m2!4m1!3", cut.url)
        assertEquals(true, cut.go)
        assertNull(RideData.find("""{"rd":1,"to":[200,5]}"""))
    }

    @Test fun onlyShortcutsMaySendData() {
        assertTrue(RideData.isTrustedSender("com.apple.shortcuts"))
        assertFalse(RideData.isTrustedSender("net.whatsapp.WhatsApp"))
        assertFalse(RideData.isTrustedSender("com.apple.MobileSMS"))
        assertFalse(RideData.isTrustedSender(""))
    }
}
