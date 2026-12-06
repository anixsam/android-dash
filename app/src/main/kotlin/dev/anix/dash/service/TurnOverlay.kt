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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import dev.anix.dash.MainActivity
import dev.anix.dash.state.DashRepository
import dev.anix.dash.ui.BackToDashChip
import dev.anix.dash.ui.TurnPopup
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

    /** Call on the main thread whenever the state changes. */
    fun update(show: Boolean) {
        val want = show && Settings.canDrawOverlays(context)
        if (want && view == null) add() else if (!want && view != null) remove()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun add() {
        val o = OverlayOwner().also { owner = it }
        val v = ComposeView(context).apply {
            setViewTreeLifecycleOwner(o)
            setViewTreeSavedStateRegistryOwner(o)
            setContent {
                run {
                    val s by DashRepository.state.collectAsStateWithLifecycle()
                    // Over Google Maps its own guidance is on screen: just a way back to the dash.
                    if (s.googleTrip != null) BackToDashChip(s.speedKmh)
                    else s.nav?.let { TurnPopup(it, s.route?.destination?.name, s.speedKmh) }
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
                MotionEvent.ACTION_UP -> if (abs(e.rawX - downX) < 12 && abs(e.rawY - downY) < 12) openDash()
            }
            true
        }
        runCatching { wm.addView(v, params) }.onSuccess { view = v }.onFailure {
            DashRepository.log("Turn popup: can't show over other apps ($it)")
            o.destroy(); owner = null
        }
    }

    private fun remove() {
        view?.let { runCatching { wm.removeView(it) } }
        view = null
        owner?.destroy(); owner = null
    }

    private fun openDash() {
        context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
    }

    fun release() = remove()

    /** Lifecycle and saved state for a Compose view that lives in a window, not an activity. */
    private class OverlayOwner : SavedStateRegistryOwner {
        private val registry = LifecycleRegistry(this)
        private val saved = SavedStateRegistryController.create(this)
        override val lifecycle: Lifecycle get() = registry
        override val savedStateRegistry: SavedStateRegistry get() = saved.savedStateRegistry

        init {
            saved.performAttach()
            saved.performRestore(null)
            registry.currentState = Lifecycle.State.RESUMED
        }

        fun destroy() { registry.currentState = Lifecycle.State.DESTROYED }
    }
}
