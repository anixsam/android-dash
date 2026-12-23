package dev.anix.dash.protocol

import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** Where the sun is, worked out offline, to dim the screen after dark. */
object Sun {
    /** The sun's height above the horizon in degrees (negative after sunset), good to about a degree. */
    fun elevationDeg(at: LatLon, epochMs: Long): Double {
        val days = epochMs / 86_400_000.0 - 10_957.5 // since noon UTC, 1 January 2000
        val meanAnomaly = rad(357.529 + 0.98560028 * days)
        val meanLongitude = 280.459 + 0.98564736 * days
        val longitude = rad(meanLongitude + 1.915 * sin(meanAnomaly) + 0.020 * sin(2 * meanAnomaly))
        val tilt = rad(23.439)
        val declination = asin(sin(tilt) * sin(longitude))
        val rightAscension = kotlin.math.atan2(cos(tilt) * sin(longitude), cos(longitude))
        val siderealDeg = 280.46062 + 360.98564737 * days + at.lon
        val hourAngle = rad(siderealDeg) - rightAscension
        val lat = rad(at.lat)
        return asin(sin(lat) * sin(declination) + cos(lat) * cos(declination) * cos(hourAngle)) * 180 / PI
    }

    /**
     * Screen brightness, 0..1: full by day, [NIGHT] when dark, easing between them through
     * dusk and dawn in steps of 5 %.
     */
    fun brightness(elevationDeg: Double): Float {
        val t = ((elevationDeg - DARK_DEG) / (DAY_DEG - DARK_DEG)).coerceIn(0.0, 1.0)
        return ((NIGHT + (1 - NIGHT) * t) * 20).roundToInt() / 20f
    }

    private fun rad(deg: Double) = deg * PI / 180
    private const val NIGHT = 0.35
    private const val DAY_DEG = 6.0
    private const val DARK_DEG = -6.0
}
