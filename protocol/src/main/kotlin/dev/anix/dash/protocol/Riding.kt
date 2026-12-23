package dev.anix.dash.protocol

/**
 * Decides when the bike is being ridden, so the dash can hide message text and lock typing.
 * On from [ON_KMH] held for a moment (one GPS jump doesn't count), off after [STOP_MS] below
 * [OFF_KMH], so crawling in traffic doesn't flip the screen back and forth.
 */
class RidingWatch {
    var riding = false
        private set
    private var fastSinceMs: Long? = null
    private var slowSinceMs: Long? = null
    private var unknownSinceMs: Long? = null

    /** Feed the speed about once a second (km/h, null when unknown). Returns whether riding. */
    fun onSpeed(nowMs: Long, kmh: Int?): Boolean {
        if (kmh == null) {
            // No GPS: a tunnel, or parked under a roof. Assume nothing changed for a while.
            fastSinceMs = null; slowSinceMs = null
            val since = unknownSinceMs ?: nowMs.also { unknownSinceMs = it }
            if (nowMs - since >= UNKNOWN_MS) riding = false
            return riding
        }
        unknownSinceMs = null
        if (kmh >= ON_KMH) {
            val since = fastSinceMs ?: nowMs.also { fastSinceMs = it }
            if (nowMs - since >= START_MS) riding = true
        } else fastSinceMs = null
        if (kmh < OFF_KMH) {
            val since = slowSinceMs ?: nowMs.also { slowSinceMs = it }
            if (nowMs - since >= STOP_MS) riding = false
        } else slowSinceMs = null
        return riding
    }

    private companion object {
        const val ON_KMH = 10
        const val OFF_KMH = 5
        const val START_MS = 1_000L
        const val STOP_MS = 3_000L
        const val UNKNOWN_MS = 30_000L
    }
}

/**
 * Overspeed alert against the rider's own limit. Over once the speed has been above the limit
 * for [HOLD_MS]; cleared [MARGIN_KMH] below it, so riding right at the limit doesn't keep beeping.
 */
class OverspeedWatch {
    /** [beep] is true on the readings that should sound: at the start, then every [REPEAT_MS]. */
    data class Alert(val over: Boolean, val beep: Boolean)

    private var over = false
    private var aboveSinceMs: Long? = null
    private var beepedAtMs = 0L

    /** Feed the speed about once a second. [limitKmh] null turns the alert off. */
    fun onSpeed(nowMs: Long, kmh: Int?, limitKmh: Int?): Alert {
        if (kmh == null || limitKmh == null || kmh <= limitKmh - MARGIN_KMH) {
            over = false; aboveSinceMs = null
            return Alert(over = false, beep = false)
        }
        if (over) {
            val again = kmh > limitKmh && nowMs - beepedAtMs >= REPEAT_MS
            if (again) beepedAtMs = nowMs
            return Alert(over = true, beep = again)
        }
        if (kmh <= limitKmh) { aboveSinceMs = null; return Alert(over = false, beep = false) }
        val since = aboveSinceMs ?: nowMs.also { aboveSinceMs = it }
        if (nowMs - since < HOLD_MS) return Alert(over = false, beep = false)
        over = true; beepedAtMs = nowMs
        return Alert(over = true, beep = true)
    }

    private companion object {
        const val HOLD_MS = 1_000L
        const val MARGIN_KMH = 3
        const val REPEAT_MS = 15_000L
    }
}
