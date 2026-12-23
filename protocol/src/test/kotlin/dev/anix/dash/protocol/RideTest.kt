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

    /** Feeds one speed from [fromMs] to [toMs]; returns the first reminder. */
    private fun ride(w: RideWatch, fromMs: Long, toMs: Long, kmh: Int?): RideWatch.Reason? {
        var first: RideWatch.Reason? = null
        var t = fromMs
        while (t <= toMs) { val r = w.onSpeed(t, kmh); if (first == null) first = r; t += 1_000 }
        return first
    }

    @Test fun noReminderWithoutARide() {
        val w = RideWatch()
        ride(w, 0, 60_000, 30)
        w.onPowerLost(61_000)
        assertNull(ride(w, 61_000, 120_000, 0))
    }

    @Test fun powerOffAfterRideOncePerStop() {
        val w = RideWatch()
        ride(w, 0, 200_000, 40)
        ride(w, 201_000, 210_000, 0)
        w.onPowerLost(210_000)
        assertNull(ride(w, 211_000, 220_000, 0)) // a moment's grace
        assertEquals(RideWatch.Reason.POWER_OFF, ride(w, 221_000, 230_000, 0))
        w.onPhoneLost(231_000)
        assertNull(ride(w, 231_000, 900_000, 0))
    }

    @Test fun engineOffAndOnAgainAtASignal() {
        val w = RideWatch()
        ride(w, 0, 200_000, 40)
        w.onPowerLost(205_000)
        assertNull(ride(w, 201_000, 215_000, 0))
        w.onPowerBack()
        assertNull(ride(w, 216_000, 260_000, 0))
    }

    @Test fun longSignalDoesNotUseUpTheRealStop() {
        val w = RideWatch()
        ride(w, 0, 200_000, 40)
        w.onPowerLost(202_000)
        assertEquals(RideWatch.Reason.POWER_OFF, ride(w, 201_000, 230_000, 0))
        w.onPowerBack()
        ride(w, 231_000, 270_000, 40) // well under a new 3-minute ride
        assertTrue(w.moving)
        w.onPowerLost(272_000)
        assertEquals(RideWatch.Reason.POWER_OFF, ride(w, 271_000, 300_000, 0))
    }

    @Test fun arrivingWaitsForTheStop() {
        val w = RideWatch()
        ride(w, 0, 200_000, 40)
        w.onArrived(200_000)
        assertNull(ride(w, 201_000, 260_000, 25)) // rides past, looks for parking
        assertEquals(RideWatch.Reason.ARRIVED, ride(w, 261_000, 280_000, 0))
    }

    @Test fun neverWhileMoving() {
        val w = RideWatch()
        ride(w, 0, 200_000, 40)
        w.onPhoneLost(200_000); w.onPowerLost(200_000)
        assertNull(ride(w, 201_000, 400_000, 40))
        assertNull(ride(w, 401_000, 430_000, 0)) // lost minutes ago, not at this stop
    }

    @Test fun gpsLostInATunnelIsNotAStop() {
        val w = RideWatch()
        ride(w, 0, 200_000, 40)
        w.onPhoneLost(202_000)
        assertNull(ride(w, 201_000, 225_000, null))
    }

    @Test fun basementParkingWithoutGps() {
        val w = RideWatch()
        ride(w, 0, 200_000, 40)
        w.onPowerLost(215_000)
        assertEquals(RideWatch.Reason.POWER_OFF, ride(w, 201_000, 240_000, null))
    }

    @Test fun parked() {
        val w = RideWatch()
        ride(w, 0, 200_000, 40)
        assertNull(ride(w, 201_000, 201_000 + 4 * 60_000, 0))
        assertEquals(RideWatch.Reason.PARKED, ride(w, 442_000, 201_000 + 6 * 60_000, 0))
    }
}
