package dev.anix.dash.service

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import dev.anix.dash.MainActivity
import dev.anix.dash.state.DashRepository
import dev.anix.dash.state.LinkStatus
import dev.anix.dash.ui.BackToDashChip
import dev.anix.dash.ui.TurnPopup
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.anix.dash.ui.ExpandedDashChip
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/**
 * Floats the turn card over other apps while a route runs and the dash is in the
 * background. Needs "Display over other apps" (set up on the setup screen). Drag it to
 * move it; tap it to go back to the dash.
 */
class TurnOverlay(private val context: Context) {
    private val wm = context.getSystemService(WindowManager::class.java)!!
    private var view: ComposeView? = null
    private var owner: OverlayOwner? = null
    private val params = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
    ).apply { gravity = Gravity.TOP or Gravity.END; x = 24; y = 24 }

    /** Set once the rider drags the overlay; from then on it stays where they put it, kept per orientation across restarts. */
    private var moved = false
    private val prefs = context.getSharedPreferences("floats", Context.MODE_PRIVATE)
    private fun key() = "dash_chip_" + if (context.resources.displayMetrics.run { widthPixels > heightPixels }) "land" else "port"

    /** The chip over Google Maps opened up to show more (kept while the trip lasts). */
    private val expanded = mutableStateOf(false)

    /** Call on the main thread whenever the state changes. */
    fun update(show: Boolean) {
        val want = show && Settings.canDrawOverlays(context)
        if (want && view == null) add() else if (!want && view != null) remove()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun add() {
        // The back-to-dash chip starts a third of the way down the right edge, below the
        // app bars, so it doesn't cover ⋮ menus (as it did on Android's settings pages).
        // The turn card keeps the top corner. A dragged position wins either way.
        val dm = context.resources.displayMetrics
        prefs.getString(key(), null)?.split(',')?.mapNotNull { it.toIntOrNull() }?.takeIf { it.size == 2 && !moved }?.let { (sx, sy) ->
            params.x = sx.coerceIn(0, (dm.widthPixels - 300).coerceAtLeast(0)); params.y = sy.coerceIn(0, (dm.heightPixels - 200).coerceAtLeast(0)); moved = true
        }
        if (!moved) {
            params.y = if (DashRepository.state.value.onGoogleTrip) context.resources.displayMetrics.heightPixels / 3 else 24
        }
        val o = OverlayOwner().also { owner = it }
        val v = ComposeView(context).apply {
            setViewTreeLifecycleOwner(o)
            setViewTreeSavedStateRegistryOwner(o)
            setContent {
                run {
                    val s by DashRepository.state.collectAsStateWithLifecycle()
                    // Over Google Maps its own guidance is on screen: just a way back to the dash.
                    if (s.onGoogleTrip) {
                        if (expanded.value) {
                            var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
                            LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(1_000) } }
                            val pattern = if (s.clock24) "HH:mm" else "h:mm a"
                            ExpandedDashChip(s, SimpleDateFormat(pattern, Locale.getDefault()).format(Date(now)))
                        } else BackToDashChip(
                            s.speedKmh, s.overspeed,
                            phoneLinked = s.link == LinkStatus.CONNECTED, phoneBattery = s.phoneBattery,
                        )
                    }
                    else s.nav?.let { TurnPopup(it, s.route?.destination?.name, s.speedKmh, s.overspeed) }
                }
            }
        }
        // Drag to move; a touch that barely moves is a tap and opens the dash.
        var downX = 0f; var downY = 0f; var startX = 0; var startY = 0
        v.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downX = e.rawX; downY = e.rawY; startX = params.x; startY = params.y }
                MotionEvent.ACTION_MOVE -> {
                    params.x = startX - (e.rawX - downX).toInt() // gravity END: x grows leftwards
                    params.y = startY + (e.rawY - downY).toInt()
                    wm.updateViewLayout(v, params)
                }
                MotionEvent.ACTION_UP -> if (abs(e.rawX - downX) < 12 && abs(e.rawY - downY) < 12) onTap(v, e) else {
                    moved = true
                    val dm = context.resources.displayMetrics
                    params.x = params.x.coerceIn(0, (dm.widthPixels - v.width).coerceAtLeast(0))
                    params.y = params.y.coerceIn(0, (dm.heightPixels - v.height).coerceAtLeast(0))
                    runCatching { wm.updateViewLayout(v, params) }
                    prefs.edit().putString(key(), "${params.x},${params.y}").apply()
                }
            }
            true
        }
        runCatching { wm.addView(v, params) }.onSuccess { view = v }.onFailure {
            DashRepository.log("Turn popup: can't show over other apps ($it)")
            o.destroy(); owner = null
        }
    }

    private fun remove() {
        expanded.value = false
        view?.let { runCatching { wm.removeView(it) } }
        view = null
        owner?.destroy(); owner = null
    }

    /**
     * Over Google Maps: "Dash ›" (the right side of the top row) opens the dash; anywhere
     * else opens or closes the details. Elsewhere (the dash's own turn card) a tap opens the dash.
     */
    private fun onTap(v: android.view.View, e: MotionEvent) {
        if (!DashRepository.state.value.onGoogleTrip) return openDash()
        val topRow = 64 * context.resources.displayMetrics.density
        if (e.x > v.width * 0.62f && (!expanded.value || e.y < topRow)) openDash()
        else expanded.value = !expanded.value
    }

    private fun openDash() {
        context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
    }

    fun release() = remove()
}
