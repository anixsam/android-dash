package dev.anix.dash.protocol

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RideTest {
    @Test fun distances() {
        assertEquals(12_000.0, LineMatch.parseDistance("12 km"))
        assertEquals(1_200.0, LineMatch.parseDistance("1,2 km"))
        assertEquals(850.0, LineMatch.parseDistance("850 m"))
        assertNull(LineMatch.parseDistance("18 min"))
        assertTrue(LineMatch.agrees(12_600.0, 12_000.0))
        assertFalse(LineMatch.agrees(15_000.0, 12_000.0))
        assertTrue(LineMatch.agrees(2_500.0, 1_800.0)) // 1 km slack on short trips
    }

    @Test fun offLine() {
        val line = listOf(LatLon(10.0, 76.0), LatLon(10.0, 76.01))
        assertTrue(LineMatch.offLine(LatLon(10.0, 76.005), line) < 1)
        assertTrue(LineMatch.offLine(LatLon(10.002, 76.005), line) in 200.0..240.0)
    }

    private fun ride(w: RideWatch, fromMs: Long, toMs: Long, kmh: Int) {
        var t = fromMs
        while (t <= toMs) { w.onSpeed(t, kmh); t += 1_000 }
    }

    @Test fun noReminderWithoutARide() {
        val w = RideWatch()
        ride(w, 0, 60_000, 30)
        ride(w, 61_000, 70_000, 0)
        assertNull(w.onPowerLost())
    }

    @Test fun powerOffAfterRide() {
        val w = RideWatch()
        ride(w, 0, 200_000, 40)
        ride(w, 201_000, 210_000, 0)
        assertEquals(RideWatch.Reason.POWER_OFF, w.onPowerLost())
        assertNull(w.onPhoneLost()) // once per stop
    }

    @Test fun notWhileMoving() {
        val w = RideWatch()
        ride(w, 0, 200_000, 40)
        assertNull(w.onPhoneLost())
    }

    @Test fun parked() {
        val w = RideWatch()
        ride(w, 0, 200_000, 40)
        var r: RideWatch.Reason? = null
        var t = 201_000L
        while (t < 201_000L + 6 * 60_000L && r == null) { r = w.onSpeed(t, 0); t += 1_000 }
        assertEquals(RideWatch.Reason.PARKED, r)
    }
}
