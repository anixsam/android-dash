package dev.anix.dash.service

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.VibratorManager
import android.provider.Settings
import dev.anix.dash.MainActivity
import dev.anix.dash.protocol.RideWatch
import dev.anix.dash.state.DashRepository

/**
 * "Take the dash phone off the holder": fires once per stop at the end of a ride (bike power
 * off, the pocket phone walking away, a long stop, or arrival), never while moving. Sounds, vibrates and shows
 * a big card: on the dash, or floating over Google Maps (ReminderWindow) when another app is in
 * front and "Display over other apps" is allowed, so Maps stays up. Without that permission it
 * brings the dash to the front instead.
 */
object HolderReminder {
    val watch = RideWatch()
    private val main = Handler(Looper.getMainLooper())

    /** Call every couple of seconds: decides if a reminder is due, and takes the card away once riding again. */
    fun tick(context: Context, kmh: Int?) {
        val reason = watch.onSpeed(System.currentTimeMillis(), kmh)
        if (watch.moving && DashRepository.state.value.holderReminder != null) {
            DashRepository.update { it.copy(holderReminder = null) }
        }
        remind(context, reason)
    }

    private fun remind(context: Context, reason: RideWatch.Reason?) {
        reason ?: return
        val s = DashRepository.state.value
        if (!s.holderReminderOn) return
        val text = when (reason) {
            RideWatch.Reason.POWER_OFF -> "Bike switched off. Take the dash phone with you."
            RideWatch.Reason.PHONE_LEFT -> "Your phone is walking away. Don't leave the dash phone on the handlebar!"
            RideWatch.Reason.PARKED -> "Parked? Take the dash phone off the holder."
            RideWatch.Reason.ARRIVED -> "You've arrived. Remember to take the dash phone."
        }
        DashRepository.log("Holder reminder: $reason")
        DashRepository.update { it.copy(holderReminder = text) }
        val urgent = reason == RideWatch.Reason.POWER_OFF || reason == RideWatch.Reason.PHONE_LEFT
        main.post { alert(context.applicationContext, if (urgent) 3 else 1) }
    }

    /** From the setup screen: show the reminder in 5 s, so it can be seen over Google Maps too. */
    fun test(context: Context) {
        val app = context.applicationContext
        main.postDelayed({
            DashRepository.update { it.copy(holderReminder = "Test: this is how the end-of-ride reminder looks.") }
            alert(app, 1)
        }, 5_000L)
    }

    private fun alert(context: Context, times: Int) {
        if (!Settings.canDrawOverlays(context)) runCatching {
            context.startActivity(
                Intent(context, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
            )
        }
        val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        val tone = runCatching { RingtoneManager.getRingtone(context, uri) }.getOrNull()
        tone?.audioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build()
        val vib = context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        repeat(times) { i ->
            main.postDelayed({
                if (DashRepository.state.value.holderReminder == null) return@postDelayed // dismissed
                runCatching { tone?.play() }
                runCatching { vib?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 400, 200, 400), -1)) }
            }, i * 2_500L)
        }
    }
}
