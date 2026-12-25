package dev.anix.dash.service

import android.content.Context
import android.graphics.PixelFormat
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import dev.anix.dash.state.DashRepository
import dev.anix.dash.ui.components.dashText
import dev.anix.dash.ui.theme.DashColors

/**
 * "Don't forget to remove phone" as its own small float over Google Maps for the whole trip
 * (while Holder reminder is on), on the left edge about halfway down, clear of Maps' turn banner. Drag it to
 * move it; it keeps that spot, even after a restart. Needs "Display over other apps".
 */
class StandingReminderWindow(private val context: Context) {
    private val wm = context.getSystemService(WindowManager::class.java)!!
    private var view: ComposeView? = null
    private var owner: OverlayOwner? = null
    /** Where the rider dragged it, kept per orientation across restarts. */
    private val prefs = context.getSharedPreferences("floats", Context.MODE_PRIVATE)
    private fun key() = "remove_phone_" + if (context.resources.displayMetrics.run { widthPixels > heightPixels }) "land" else "port"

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
                Row(
                    Modifier.padding(4.dp).clip(RoundedCornerShape(16.dp)).background(DashColors.PanelDeep)
                        .border(1.dp, DashColors.Accent.copy(alpha = 0.6f), RoundedCornerShape(16.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Rounded.PhoneAndroid, null, tint = DashColors.Accent, modifier = Modifier.size(20.dp))
                    Text("Don't forget to remove phone", style = dashText(16.sp, FontWeight.SemiBold))
                }
            }
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 12
            // Just below Maps' turn banner and its "Then" strip, above its speed circle.
            y = context.resources.displayMetrics.heightPixels * 36 / 100
            val dm = context.resources.displayMetrics
            prefs.getString(key(), null)?.split(',')?.mapNotNull { it.toIntOrNull() }?.takeIf { it.size == 2 }?.let { (sx, sy) ->
                x = sx.coerceIn(0, (dm.widthPixels - 300).coerceAtLeast(0)); y = sy.coerceIn(0, (dm.heightPixels - 200).coerceAtLeast(0))
            }
        }
        var downX = 0f; var downY = 0f; var startX = 0; var startY = 0
        v.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downX = e.rawX; downY = e.rawY; startX = params.x; startY = params.y }
                MotionEvent.ACTION_MOVE -> {
                    params.x = startX + (e.rawX - downX).toInt()
                    params.y = startY + (e.rawY - downY).toInt()
                    runCatching { wm.updateViewLayout(v, params) }
                }
                MotionEvent.ACTION_UP -> {
                    // Keep it fully on screen, so a fling can't lose it.
                    val dm = context.resources.displayMetrics
                    params.x = params.x.coerceIn(0, (dm.widthPixels - v.width).coerceAtLeast(0))
                    params.y = params.y.coerceIn(0, (dm.heightPixels - v.height).coerceAtLeast(0))
                    runCatching { wm.updateViewLayout(v, params) }
                    prefs.edit().putString(key(), "${params.x},${params.y}").apply()
                }
            }
            true
        }
        runCatching { wm.addView(v, params) }.onSuccess { view = v; owner = o }.onFailure {
            DashRepository.log("Remove-phone reminder can't show over other apps ($it)")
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
