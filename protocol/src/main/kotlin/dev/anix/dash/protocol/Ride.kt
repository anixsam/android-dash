package dev.anix.dash.protocol

import kotlin.math.abs

/** Matching the dash's own route line to the trip Google Maps is navigating. */
object LineMatch {
    private val DIST = Regex("""(?i)(\d+(?:[.,]\d+)?)\s?(km|m|mi|ft)\b""")

    /** "12 km", "1,2 km", "850 m", "3.4 mi" → metres; null if there's no distance. */
    fun parseDistance(text: String?): Double? {
        val m = DIST.find(text ?: return null) ?: return null
        val v = m.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
        return when (m.groupValues[2].lowercase()) {
            "km" -> v * 1000
            "mi" -> v * 1609.344
            "ft" -> v * 0.3048
            else -> v
        }
    }

    /** True when the dash's line is about as long as Google's trip: within 10 %, or 1 km on short trips. */
    fun agrees(lineM: Double, googleM: Double): Boolean =
        abs(lineM - googleM) <= maxOf(1_000.0, googleM * 0.10)

    /** Distance from [p] to the nearest point of [line], in metres. */
    fun offLine(p: LatLon, line: List<LatLon>): Double {
        if (line.size < 2) return line.firstOrNull()?.let { Geo.distance(p, it) } ?: Double.MAX_VALUE
        var best = Double.MAX_VALUE
        for (i in 0 until line.size - 1) best = minOf(best, Geo.projectOnSegment(p, line[i], line[i + 1]).first)
        return best
    }
}

/**
 * Notices the end of a ride so the dash can remind the rider to take the phone off the
 * handlebar. A "ride" is at least [minRideMs] of moving. The reminder only ever fires while
 * stopped, when
 * - the bike's power (USB charging) has been off for a moment: [Reason.POWER_OFF], or
 * - the phone in the rider's pocket has dropped its Bluetooth link: [Reason.PHONE_LEFT], or
 * - the rider reached the destination and has come to a stop: [Reason.ARRIVED], or
 * - the bike stays stopped for [parkedMs]: [Reason.PARKED].
 *
 * The events are only noted when they happen; [onSpeed], called every couple of seconds,
 * decides. One reminder per stop; riding on for [REARM_MS] re-arms it, so a reminder at a
 * traffic light doesn't use up the one for the real stop.
 */
class RideWatch(
    private val minRideMs: Long = 3 * 60_000L,
    private val parkedMs: Long = 5 * 60_000L,
) {
    enum class Reason { POWER_OFF, PHONE_LEFT, PARKED, ARRIVED }

    private var movingMs = 0L
    private var lastSpeedAtMs = 0L
    private var stoppedSinceMs = 0L
    private var unknownSinceMs: Long? = null
    private var reminded = false
    private var powerLostAtMs: Long? = null
    private var phoneLostAtMs: Long? = null
    private var arrivedAtMs: Long? = null

    var moving = false
        private set

    /** Feed the GPS speed regularly (km/h, null when unknown). Returns a reason when a reminder is due. */
    @Synchronized
    fun onSpeed(nowMs: Long, kmh: Int?): Reason? {
        if (kmh == null) {
            // No GPS: a tunnel, or parked under a roof. Assume nothing changed for a while.
            val since = unknownSinceMs ?: nowMs.also { unknownSinceMs = it }
            if (moving && nowMs - since < UNKNOWN_MS) { lastSpeedAtMs = nowMs; return null }
        } else unknownSinceMs = null

        val isMoving = (kmh ?: 0) >= MOVING_KMH
        if (moving && lastSpeedAtMs > 0) movingMs += (nowMs - lastSpeedAtMs).coerceIn(0, 5_000)
        lastSpeedAtMs = nowMs
        if (isMoving) {
            moving = true; stoppedSinceMs = 0
            if (movingMs >= minRideMs) reminded = false
            return null
        }
        if (moving || stoppedSinceMs == 0L) stoppedSinceMs = nowMs
        moving = false
        if (movingMs < minRideMs || reminded) return null

        val reason = when {
            due(powerLostAtMs, nowMs, POWER_DELAY_MS, JUST_BEFORE_STOP_MS) -> Reason.POWER_OFF
            due(phoneLostAtMs, nowMs, PHONE_DELAY_MS, JUST_BEFORE_STOP_MS) -> Reason.PHONE_LEFT
            nowMs - stoppedSinceMs >= ARRIVED_STOP_MS && due(arrivedAtMs, nowMs, 0, ARRIVED_BEFORE_STOP_MS) -> Reason.ARRIVED
            nowMs - stoppedSinceMs >= parkedMs -> Reason.PARKED
            else -> return null
        }
        reminded = true
        movingMs = (minRideMs - REARM_MS).coerceAtLeast(0)
        powerLostAtMs = null; phoneLostAtMs = null; arrivedAtMs = null
        return reason
    }

    /** Something at [atMs] counts for this stop if it lasted [delayMs] and came at most [beforeStopMs] before it. */
    private fun due(atMs: Long?, nowMs: Long, delayMs: Long, beforeStopMs: Long) =
        atMs != null && nowMs - atMs >= delayMs && atMs >= stoppedSinceMs - beforeStopMs

    @Synchronized fun onPowerLost(nowMs: Long) { powerLostAtMs = nowMs }
    @Synchronized fun onPowerBack() { powerLostAtMs = null }
    @Synchronized fun onPhoneLost(nowMs: Long) { phoneLostAtMs = nowMs }
    @Synchronized fun onPhoneBack() { phoneLostAtMs = null }
    @Synchronized fun onArrived(nowMs: Long) { arrivedAtMs = nowMs }

    private companion object {
        const val MOVING_KMH = 8
        const val REARM_MS = 20_000L
        const val UNKNOWN_MS = 30_000L
        const val POWER_DELAY_MS = 15_000L
        const val PHONE_DELAY_MS = 5_000L
        /** Power or phone lost while rolling to a stop still counts; a loose cable minutes ago doesn't. */
        const val JUST_BEFORE_STOP_MS = 60_000L
        const val ARRIVED_STOP_MS = 10_000L
        /** Passing the destination and then looking for parking. */
        const val ARRIVED_BEFORE_STOP_MS = 10 * 60_000L
    }
}
