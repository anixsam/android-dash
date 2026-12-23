package dev.anix.dash.protocol

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RidingTest {
    /** One reading a second. */
    private class Clock { var ms = 1_000_000L; fun next() = ms.also { ms += 1_000 } }

    @Test fun `riding starts after a held speed, not one GPS jump`() {
        val c = Clock(); val w = RidingWatch()
        assertFalse(w.onSpeed(c.next(), 0))
        assertFalse(w.onSpeed(c.next(), 25))
        assertFalse(w.onSpeed(c.next(), 0))
        assertFalse(w.onSpeed(c.next(), 12))
        assertTrue(w.onSpeed(c.next(), 14))
    }

    @Test fun `crawling keeps riding mode, stopping ends it`() {
        val c = Clock(); val w = RidingWatch()
        repeat(3) { w.onSpeed(c.next(), 30) }
        repeat(20) { assertTrue(w.onSpeed(c.next(), 6)) }
        repeat(3) { assertTrue(w.onSpeed(c.next(), 0)) }
        assertFalse(w.onSpeed(c.next(), 0))
        // Walking the bike to its spot doesn't turn it on again.
        repeat(10) { assertFalse(w.onSpeed(c.next(), 6)) }
    }

    @Test fun `a tunnel keeps riding mode for a while`() {
        val c = Clock(); val w = RidingWatch()
        repeat(3) { w.onSpeed(c.next(), 40) }
        repeat(30) { assertTrue(w.onSpeed(c.next(), null)) }
        assertFalse(w.onSpeed(c.next(), null))
    }

    @Test fun `overspeed beeps once, then every 15 seconds`() {
        val c = Clock(); val w = OverspeedWatch()
        assertEquals(OverspeedWatch.Alert(false, false), w.onSpeed(c.next(), 60, 60))
        assertEquals(OverspeedWatch.Alert(false, false), w.onSpeed(c.next(), 63, 60))
        assertEquals(OverspeedWatch.Alert(true, true), w.onSpeed(c.next(), 63, 60))
        val beeps = (1..30).count { w.onSpeed(c.next(), 65, 60).beep }
        assertEquals(2, beeps)
    }

    @Test fun `hovering at the limit does not keep beeping`() {
        val c = Clock(); val w = OverspeedWatch()
        repeat(2) { w.onSpeed(c.next(), 62, 60) }
        // 58 to 61: still over, nothing new to say.
        for (v in listOf(60, 61, 59, 61, 58, 61)) assertEquals(OverspeedWatch.Alert(true, false), w.onSpeed(c.next(), v, 60))
        assertFalse(w.onSpeed(c.next(), 57, 60).over)
    }

    @Test fun `no limit or no GPS means no alert`() {
        val c = Clock(); val w = OverspeedWatch()
        repeat(5) { assertFalse(w.onSpeed(c.next(), 120, null).over) }
        repeat(2) { w.onSpeed(c.next(), 80, 60) }
        assertFalse(w.onSpeed(c.next(), null, 60).over)
    }
}
