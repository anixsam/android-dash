package dev.anix.dash.service

import android.content.Context
import android.graphics.PixelFormat
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import dev.anix.dash.state.DashRepository
import dev.anix.dash.ui.NotificationBubbles

/**
 * Floats the iPhone's notification bubbles over other apps (Google Maps and so on), on the
 * right edge below the back-to-dash chip, so Maps' turn banner at the top stays readable.
 * While riding they show only who a message is from, as on the dash. Needs "Display over
 * other apps" (set up on the setup screen).
 */
class MessageWindow(private val context: Context) {
    private val wm = context.getSystemService(WindowManager::class.java)!!
    private var view: ComposeView? = null
    private var owner: OverlayOwner? = null

    /** Call on the main thread whenever the state changes. */
    fun update(show: Boolean) {
        if (show && view == null && Settings.canDrawOverlays(context)) add()
        else if (!show) remove()
    }

    private fun add() {
        val o = OverlayOwner()
        val v = ComposeView(context).apply {
            setViewTreeLifecycleOwner(o)
            setViewTreeSavedStateRegistryOwner(o)
            setContent {
                val s by DashRepository.state.collectAsStateWithLifecycle()
                NotificationBubbles(s.toasts, s.rideLock, Modifier.padding(12.dp)) // room for the shadow
            }
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = 12
            y = context.resources.displayMetrics.heightPixels * 45 / 100
        }
        runCatching { wm.addView(v, params) }.onSuccess { view = v; owner = o }.onFailure {
            DashRepository.log("Messages can't show over other apps ($it)")
            o.destroy()
        }
    }

    private fun remove() {
        view?.let { runCatching { wm.removeView(it) } }
        view = null
        owner?.destroy(); owner = null
    }

    fun release() = remove()
}
