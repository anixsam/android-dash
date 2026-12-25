package dev.anix.dash.service

import android.content.Context
import android.graphics.PixelFormat
import android.provider.Settings
import android.view.Gravity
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
 * (while Holder reminder is on), on the left edge about halfway down, clear of Maps' turn banner. It ignores touches,
 * so Maps underneath keeps working. Needs "Display over other apps".
 */
class StandingReminderWindow(private val context: Context) {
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
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 12
            // Just below Maps' turn banner and its "Then" strip, above its speed circle.
            y = context.resources.displayMetrics.heightPixels * 46 / 100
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
