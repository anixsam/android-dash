package dev.anix.dash.location

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import dev.anix.dash.protocol.LatLon
import dev.anix.dash.state.DashRepository
import kotlin.math.roundToInt

/** GPS speed at 1 Hz, smoothed over the last three readings. */
@SuppressLint("MissingPermission") // Started only after location permission is granted.
class SpeedTracker(context: Context, private val looper: Looper) : LocationListener {
    private val lm = context.getSystemService(LocationManager::class.java)
    private val recent = ArrayDeque<Float>()

    fun start() {
        if (lm?.isProviderEnabled(LocationManager.GPS_PROVIDER) != true) {
            DashRepository.log("GPS is off: speed unavailable")
            return
        }
        lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1_000L, 0f, this, looper)
    }

    fun stop() = lm?.removeUpdates(this)

    override fun onLocationChanged(location: Location) {
        val here = LatLon(location.latitude, location.longitude)
        DashRepository.update { it.copy(position = here) }
        val usable = location.hasSpeed() &&
            (!location.hasSpeedAccuracy() || location.speedAccuracyMetersPerSecond < MAX_SPEED_ERROR_MS)
        if (!usable) {
            recent.clear()
            DashRepository.update { it.copy(speedKmh = null) }
            return
        }
        recent.addLast(location.speed * 3.6f)
        while (recent.size > 3) recent.removeFirst()
        val kmh = recent.average().toFloat().let { if (it < 2f) 0f else it } // hide GPS jitter at a standstill
        DashRepository.update {
            it.copy(
                speedKmh = kmh.roundToInt(),
                headingDeg = if (location.hasBearing() && kmh > 5f) location.bearing else it.headingDeg,
            )
        }
    }

    override fun onProviderDisabled(provider: String) {
        DashRepository.update { it.copy(speedKmh = null) }
    }

    override fun onProviderEnabled(provider: String) = Unit

    private companion object { const val MAX_SPEED_ERROR_MS = 2.5f }
}
