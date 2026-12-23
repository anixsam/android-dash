package dev.anix.dash.service

import android.media.AudioManager
import android.media.ToneGenerator
import dev.anix.dash.protocol.OverspeedWatch
import dev.anix.dash.protocol.RidingWatch
import dev.anix.dash.state.DashRepository

/** Turns the GPS speed into riding mode and the overspeed alert. Call [tick] once a second. */
class RideMonitor {
    private val riding = RidingWatch()
    private val overspeed = OverspeedWatch()
    // The music stream, like the spoken turns, so it reaches a helmet headset paired with this phone.
    private var tone: ToneGenerator? = null

    fun tick() {
        val now = System.currentTimeMillis()
        val s = DashRepository.state.value
        val isRiding = riding.onSpeed(now, s.speedKmh)
        val alert = overspeed.onSpeed(now, s.speedKmh, s.speedLimitKmh.takeIf { s.overspeedOn })
        if (isRiding != s.riding || alert.over != s.overspeed) {
            DashRepository.update { it.copy(riding = isRiding, overspeed = alert.over) }
        }
        if (alert.beep && !s.ringing) beep()
    }

    private fun beep() {
        // ToneGenerator throws when the phone has no free audio track; the red speed still shows.
        runCatching {
            val t = tone ?: ToneGenerator(AudioManager.STREAM_MUSIC, ToneGenerator.MAX_VOLUME).also { tone = it }
            t.startTone(ToneGenerator.TONE_PROP_BEEP2, 400)
        }.onFailure { DashRepository.log("Overspeed beep failed: $it") }
    }

    fun release() {
        tone?.release(); tone = null
        DashRepository.update { it.copy(riding = false, overspeed = false) }
    }
}
