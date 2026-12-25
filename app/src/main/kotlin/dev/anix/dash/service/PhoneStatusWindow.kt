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
import dev.anix.dash.ui.PhoneStatusPill

/**
 * The iPhone's link and battery as its own small float over other apps, on the right edge
 * just above the back-to-dash chip. Shown whenever the dash is in the background. Needs
 * "Display over other apps" (set up on the setup screen).
 */
class PhoneStatusWindow(private val context: Context) {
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
                PhoneStatusPill(s.link, s.phoneBattery, Modifier.padding(4.dp))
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
            y = context.resources.displayMetrics.heightPixels / 3 - (64 * context.resources.displayMetrics.density).toInt()
        }
        runCatching { wm.addView(v, params) }.onSuccess { view = v; owner = o }.onFailure {
            DashRepository.log("Phone status can't show over other apps ($it)")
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
