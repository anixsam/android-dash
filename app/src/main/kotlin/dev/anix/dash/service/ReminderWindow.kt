package dev.anix.dash.service

import android.content.Context
import android.graphics.PixelFormat
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import dev.anix.dash.state.DashRepository
import dev.anix.dash.ui.ReminderCard

/**
 * The "take the dash phone" reminder floating in the middle of the screen over Google Maps
 * or any other app, while the dash is in the background. Needs "Display over other apps".
 */
class ReminderWindow(private val context: Context) {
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
                s.holderReminder?.let { ReminderCard(it, floating = true) }
            }
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.CENTER }
        runCatching { wm.addView(v, params) }.onSuccess { view = v; owner = o }.onFailure {
            DashRepository.log("Reminder can't show over other apps ($it)")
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
