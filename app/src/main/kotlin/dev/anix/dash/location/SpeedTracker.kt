package dev.anix.dash.location

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Handler
import android.os.Looper
import dev.anix.dash.protocol.LatLon
import dev.anix.dash.state.DashRepository
import kotlin.math.roundToInt

/** GPS speed at 1 Hz, smoothed over the last three readings. */
@SuppressLint("MissingPermission") // Started only after location permission is granted.
class SpeedTracker(context: Context, private val looper: Looper) : LocationListener {
    private val lm = context.getSystemService(LocationManager::class.java)
    private val prefs = context.getSharedPreferences("location", Context.MODE_PRIVATE)
    private val handler = Handler(looper)
    private val recent = ArrayDeque<Float>()
    private var savedAtMs = 0L

    fun start() {
        // Indoors GPS may take ages or never fix: start from the last position we know, so
        // the map and the offline download have somewhere to begin.
        if (DashRepository.state.value.position == null) lastKnown()?.let { here ->
            DashRepository.update { it.copy(position = it.position ?: here) }
        }
        if (lm?.isProviderEnabled(LocationManager.GPS_PROVIDER) != true) {
            DashRepository.log("Location is off: speed shows once it's turned on")
        }
        // Subscribing works while location is off too; fixes start when it's turned on.
        runCatching { lm?.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1_000L, 0f, this, looper) }
            .onFailure { DashRepository.log("GPS unavailable: $it") }
    }

    fun stop() {
        handler.removeCallbacks(signalLost)
        lm?.removeUpdates(this)
    }

    /** Android just goes quiet when the signal drops (tunnel, basement): blank the speed rather than freeze it. */
    private val signalLost = Runnable { clearSpeed() }

    private fun clearSpeed() {
        recent.clear()
        DashRepository.update { it.copy(speedKmh = null) }
    }

    private fun lastKnown(): LatLon? {
        val fresh = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
            .mapNotNull { p -> runCatching { lm?.getLastKnownLocation(p) }.getOrNull() }
            .maxByOrNull { it.time }
            ?.let { LatLon(it.latitude, it.longitude) }
        if (fresh != null) return fresh
        val lat = prefs.getFloat("lat", Float.NaN); val lon = prefs.getFloat("lon", Float.NaN)
        return if (lat.isNaN() || lon.isNaN()) null else LatLon(lat.toDouble(), lon.toDouble())
    }

    override fun onLocationChanged(location: Location) {
        handler.removeCallbacks(signalLost)
        handler.postDelayed(signalLost, STALE_MS)
        val here = LatLon(location.latitude, location.longitude)
        DashRepository.update { it.copy(position = here) }
        val now = System.currentTimeMillis()
        if (now - savedAtMs > 60_000) {
            savedAtMs = now
            prefs.edit().putFloat("lat", here.lat.toFloat()).putFloat("lon", here.lon.toFloat()).apply()
        }
        val usable = location.hasSpeed() &&
            (!location.hasSpeedAccuracy() || location.speedAccuracyMetersPerSecond < MAX_SPEED_ERROR_MS)
        if (!usable) {
            clearSpeed()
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
        handler.removeCallbacks(signalLost)
        clearSpeed()
    }

    override fun onProviderEnabled(provider: String) = Unit

    private companion object {
        const val MAX_SPEED_ERROR_MS = 2.5f
        const val STALE_MS = 4_000L
    }
}
