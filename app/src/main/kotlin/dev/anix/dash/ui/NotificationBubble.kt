package dev.anix.dash.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.platform.LocalContext
import dev.anix.dash.protocol.LocationLinks
import dev.anix.dash.protocol.RideData
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.anix.dash.state.DashRepository
import dev.anix.dash.state.ShareMode
import dev.anix.dash.state.ToastInfo
import dev.anix.dash.ui.components.dashText
import dev.anix.dash.ui.theme.DashColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

const val BUBBLE_MS = 8_000L

/** The message text, or a stand-in while riding. The dash's own notes always show. */
fun shownMessage(t: ToastInfo, rideLock: Boolean) = when {
    !rideLock || t.fromDash || t.message.isEmpty() -> t.message
    else -> "Stop to read"
}

/**
 * Opens a notification's place in Google Maps on the dash phone (without starting a route),
 * or with [inMaps] false its link in whatever app handles it (browser, YouTube…).
 * Returns false when nothing could open it.
 */
fun openLink(context: Context, t: ToastInfo, inMaps: Boolean): Boolean {
    val target = if (inMaps) {
        // The place itself, not just the first link: a message can carry another link first.
        val text = t.shareText ?: return false
        val loc = LocationLinks.find(text)?.location
        val short = LocationLinks.shortLink(text)
        when {
            RideData.isData(text) && t.link != null -> Uri.parse(t.link) // the Shortcut's route
            loc != null -> Uri.parse("geo:${loc.lat},${loc.lon}?q=${loc.lat},${loc.lon}")
            short != null -> Uri.parse(short)
            t.link != null -> Uri.parse(t.link)
            else -> return false
        }
    } else Uri.parse(t.link ?: return false)
    val view = Intent(Intent.ACTION_VIEW, target).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    val ok = (inMaps && runCatching { context.startActivity(Intent(view).setPackage(GOOGLE_MAPS)) }.isSuccess) ||
        runCatching { context.startActivity(view) }.isSuccess
    if (ok) DashRepository.dismissToast(t.uid) else DashRepository.log("Couldn't open ${t.link ?: "place"}")
    return ok
}

private const val GOOGLE_MAPS = "com.google.android.apps.maps"

/** Start the route to the location in a notification. */
fun goTo(t: ToastInfo) {
    val text = t.shareText ?: return
    DashRepository.dismissToast(t.uid)
    DashRepository.nav?.openShared(text, ShareMode.NOW)
}

/**
 * iPhone notifications as floating bubbles in the top-right corner, newest on top, at
 * most three. Swipe one sideways or up to dismiss it; tap to expand it (the timer then
 * stops). A message with a location gets a Navigate button that starts the route.
 * With [rideLock] on, a message shows only who it's from and can't be expanded.
 */
@Composable
fun NotificationBubbles(toasts: List<ToastInfo>, rideLock: Boolean, modifier: Modifier = Modifier) {
    Column(modifier.widthIn(max = 460.dp), verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.End) {
        for (t in toasts.takeLast(3).reversed()) key(t.uid) { Bubble(t, rideLock) }
    }
}

@Composable
private fun Bubble(t: ToastInfo, rideLock: Boolean) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val dx = remember { Animatable(0f) }
    val dy = remember { Animatable(0f) }
    var opened by remember { mutableStateOf(false) }
    val expanded = opened && !rideLock
    val message = shownMessage(t, rideLock)
    var dragging by remember { mutableStateOf(false) }
    var left by remember { mutableFloatStateOf(1f) } // share of the timer still to run

    // The timer runs only while the bubble is left alone.
    LaunchedEffect(expanded, dragging) {
        if (expanded || dragging) return@LaunchedEffect
        while (left > 0f) { delay(100); left -= 100f / BUBBLE_MS }
        DashRepository.dismissToast(t.uid)
    }

    fun fling(toX: Float, toY: Float) = scope.launch {
        launch { dx.animateTo(toX, tween(180)) }
        dy.animateTo(toY, tween(180))
        DashRepository.dismissToast(t.uid)
    }

    Row(
        Modifier
            .graphicsLayer {
                translationX = dx.value; translationY = dy.value
                alpha = (1f - maxOf(abs(dx.value) / 500f, abs(dy.value) / 200f)).coerceIn(0f, 1f)
            }
            .pointerInput(t.uid) {
                detectDragGestures(
                    onDragStart = { dragging = true },
                    onDragEnd = {
                        dragging = false
                        when {
                            abs(dx.value) > 140f -> fling(if (dx.value > 0) 900f else -900f, dy.value)
                            dy.value < -70f -> fling(dx.value, -400f)
                            else -> scope.launch { launch { dx.animateTo(0f) }; dy.animateTo(0f) }
                        }
                    },
                    onDragCancel = { dragging = false; scope.launch { dx.animateTo(0f); dy.animateTo(0f) } },
                ) { change, drag ->
                    change.consume()
                    scope.launch { dx.snapTo(dx.value + drag.x); dy.snapTo((dy.value + drag.y).coerceAtMost(0f)) }
                }
            }
            .shadow(18.dp, RoundedCornerShape(30.dp))
            .clip(RoundedCornerShape(30.dp))
            .background(Brush.linearGradient(listOf(DashColors.PanelHi, DashColors.PanelLo)))
            .border(1.dp, DashColors.Ink.copy(alpha = 0.16f), RoundedCornerShape(30.dp))
            .clickable(enabled = !rideLock, role = Role.Button, onClickLabel = if (expanded) "Collapse" else "Expand") { opened = !opened }
            .padding(start = 8.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AppBadge(t.appName, if (expanded) 1f else left)
        Column(Modifier.weight(1f, fill = false).widthIn(max = if (t.hasLocation) 220.dp else 310.dp)) {
            Text("${t.appName} · ${t.title}", style = dashText(19.sp, FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (message.isNotEmpty()) {
                Text(
                    message, style = dashText(17.sp, FontWeight.Medium, DashColors.TextQuiet),
                    maxLines = if (expanded) 6 else 1, overflow = TextOverflow.Ellipsis,
                )
            }
            if (expanded) {
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (t.hasLocation) BubbleButton("Google Maps") { openLink(context, t, inMaps = true) }
                    else if (t.link != null) BubbleButton("Open") { openLink(context, t, inMaps = false) }
                    if (t.canClear) BubbleButton(t.clearLabel) { DashRepository.actions?.clearNotification(t.uid) }
                    BubbleButton("Dismiss") { DashRepository.dismissToast(t.uid) }
                }
            }
        }
        if (t.hasLocation) {
            Row(
                Modifier.height(if (rideLock) 72.dp else 56.dp).clip(RoundedCornerShape(36.dp))
                    .background(Brush.verticalGradient(listOf(DashColors.Blue, DashColors.BlueDeep)))
                    .clickable(role = Role.Button) { goTo(t) }
                    .padding(horizontal = if (rideLock) 24.dp else 16.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(Icons.Rounded.Navigation, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
                Text("Go", style = dashText(19.sp, FontWeight.Bold))
            }
        }
    }
}

/** A round badge with the app's initial, ringed by the time left before the bubble hides. */
@Composable
private fun AppBadge(app: String, left: Float) {
    Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(46.dp).clip(CircleShape)
                .background(Brush.verticalGradient(listOf(DashColors.AcceptGlow, DashColors.Accept))),
            contentAlignment = Alignment.Center,
        ) { Text((app.firstOrNull { it.isLetterOrDigit() } ?: app.firstOrNull { !it.isWhitespace() } ?: ' ').uppercase(), style = dashText(22.sp, FontWeight.Bold, DashColors.AcceptInk)) }
        Canvas(Modifier.fillMaxSize()) {
            val w = 3.dp.toPx()
            drawArc(DashColors.Ink.copy(alpha = 0.15f), 0f, 360f, false, topLeft = Offset(w / 2, w / 2),
                size = androidx.compose.ui.geometry.Size(size.width - w, size.height - w), style = Stroke(w))
            drawArc(DashColors.AcceptGlow, -90f, 360f * left.coerceIn(0f, 1f), false, topLeft = Offset(w / 2, w / 2),
                size = androidx.compose.ui.geometry.Size(size.width - w, size.height - w), style = Stroke(w, cap = StrokeCap.Round))
        }
    }
}

@Composable
private fun BubbleButton(label: String, onClick: () -> Unit) {
    Box(
        Modifier.height(48.dp).clip(RoundedCornerShape(24.dp)).background(DashColors.Ink.copy(alpha = 0.12f))
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, style = dashText(17.sp, FontWeight.Bold), maxLines = 1) }
}
