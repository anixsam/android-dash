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
 * handlebar. A "ride" is at least [minRideMs] of moving; it then ends when
 * - the bike's power (USB charging) goes off while stopped: [Reason.POWER_OFF], or
 * - the phone in the rider's pocket drops its Bluetooth link while stopped: [Reason.PHONE_LEFT], or
 * - the bike stays stopped for [parkedMs]: [Reason.PARKED].
 * One reminder per stop; riding again re-arms it.
 */
class RideWatch(
    private val minRideMs: Long = 3 * 60_000L,
    private val parkedMs: Long = 5 * 60_000L,
) {
    enum class Reason { POWER_OFF, PHONE_LEFT, PARKED, ARRIVED }

    private var movingMs = 0L
    private var lastSpeedAtMs = 0L
    private var moving = false
    private var stoppedSinceMs = 0L
    private var reminded = false

    private val ridden get() = movingMs >= minRideMs
    val stopped get() = !moving

    /** Feed every GPS speed (km/h, null when unknown). Returns a reason when parked long enough. */
    fun onSpeed(nowMs: Long, kmh: Int?): Reason? {
        val isMoving = (kmh ?: 0) >= MOVING_KMH
        if (moving && lastSpeedAtMs > 0) movingMs += (nowMs - lastSpeedAtMs).coerceIn(0, 5_000)
        lastSpeedAtMs = nowMs
        if (isMoving) {
            moving = true; stoppedSinceMs = 0; reminded = false
            return null
        }
        if (moving || stoppedSinceMs == 0L) stoppedSinceMs = nowMs
        moving = false
        return if (nowMs - stoppedSinceMs >= parkedMs) fire(Reason.PARKED) else null
    }

    fun onPowerLost(): Reason? = if (!moving) fire(Reason.POWER_OFF) else null
    fun onPhoneLost(): Reason? = if (!moving) fire(Reason.PHONE_LEFT) else null
    fun onArrived(): Reason? = fire(Reason.ARRIVED)

    private fun fire(r: Reason): Reason? {
        if (!ridden || reminded) return null
        reminded = true
        movingMs = 0 // a new ride is needed before the next reminder
        return r
    }

    private companion object { const val MOVING_KMH = 8 }
}
