package dev.anix.dash.protocol

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MapsNavParserTest {
    @Test fun distanceTitleWithInstructionText() {
        val n = MapsNavParser.parse("300 m", "Turn right onto Main Road", "18 min · 12 km · 17:42 ETA")!!
        assertEquals("300 m", n.distance)
        assertEquals("Turn right onto Main Road", n.instruction)
        assertEquals("17:42", n.arrival)
        assertEquals("18 min", n.remainingTime)
        assertEquals("12 km", n.remainingDistance)
    }

    @Test fun distanceAndInstructionInOneTitle() {
        val n = MapsNavParser.parse("1.2 km · Keep right", "toward NH 66", "1 hr 5 min · 64 km · 10:03 AM ETA")!!
        assertEquals("1.2 km", n.distance)
        assertEquals("Keep right toward NH 66", n.instruction)
        assertEquals("10:03 AM", n.arrival)
        assertEquals("1 hr 5 min", n.remainingTime)
        assertEquals("64 km", n.remainingDistance)
    }

    @Test fun instructionOnlyWhenNoDistance() {
        val n = MapsNavParser.parse("Head north on MG Road", "toward Church Street", null)!!
        assertNull(n.distance)
        assertEquals("Head north on MG Road toward Church Street", n.instruction)
        assertNull(n.arrival)
    }

    @Test fun minutesAreNotMistakenForMetres() {
        val n = MapsNavParser.parse("Turn left", "", "25 min · 9:15 PM ETA")!!
        assertNull(n.remainingDistance)
        assertEquals("25 min", n.remainingTime)
        assertEquals("9:15 PM", n.arrival)
    }

    @Test fun emptyNotificationIsIgnored() {
        assertNull(MapsNavParser.parse(null, "  ", "18 min"))
    }

    @Test fun exitButton() {
        assertTrue(MapsNavParser.isExitAction("Exit navigation"))
        assertFalse(MapsNavParser.isExitAction("Mute"))
        assertFalse(MapsNavParser.isExitAction("Send ETA"))
        assertFalse(MapsNavParser.isExitAction(null))
    }
}
