package dev.anix.dash.ui

import androidx.compose.ui.platform.LocalContext
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.anix.dash.state.DashRepository
import dev.anix.dash.state.DashState
import dev.anix.dash.state.InboxItem
import dev.anix.dash.ui.theme.DashColors
import dev.anix.dash.ui.components.dashText
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * The notification section: everything the iPhone sent since the dash started (up to 50),
 * newest first. Swipe a card sideways to remove it; Go starts a route to a shared
 * location; Clear also clears it on the iPhone.
 */
@Composable
fun NotificationsScreen(state: DashState, onBack: () -> Unit) {
    LaunchedEffect(state.inbox.size) { DashRepository.markInboxRead() }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(30_000); now = System.currentTimeMillis() } }

    Column(Modifier.fillMaxSize().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                Modifier.size(56.dp).clip(RoundedCornerShape(16.dp)).background(DashColors.Ink.copy(alpha = 0.10f))
                    .clickable(role = Role.Button, onClickLabel = "Back to dash", onClick = onBack),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back to dash", tint = DashColors.Text) }
            Text("Notifications", style = dashText(30.sp, FontWeight.Bold), modifier = Modifier.weight(1f))
            if (state.inbox.isNotEmpty()) Chip("Clear all", onClick = DashRepository::clearInbox)
        }
        if (state.inbox.isEmpty()) {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Rounded.NotificationsNone, contentDescription = null, tint = DashColors.TextFaint, modifier = Modifier.size(64.dp))
                Text("No notifications", style = dashText(22.sp, FontWeight.Bold, DashColors.TextQuiet))
                Text("Messages from your phone show up here.", style = dashText(16.sp, FontWeight.Medium, DashColors.TextFaint))
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(state.inbox, key = { it.id }) { item -> Card(item, now, state.rideLock) }
            }
        }
    }
}

@Composable
private fun Card(item: InboxItem, now: Long, rideLock: Boolean) {
    val t = item.toast
    val message = shownMessage(t, rideLock)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val dx = remember { Animatable(0f) }
    Row(
        Modifier.fillMaxWidth()
            .graphicsLayer { translationX = dx.value; alpha = (1f - abs(dx.value) / 600f).coerceIn(0f, 1f) }
            .pointerInput(item.id) {
                detectHorizontalDragGestures(
                    onDragEnd = {
                        scope.launch {
                            if (abs(dx.value) > 160f) {
                                dx.animateTo(if (dx.value > 0) 1200f else -1200f, tween(160))
                                DashRepository.removeFromInbox(item.id)
                            } else dx.animateTo(0f)
                        }
                    },
                    onDragCancel = { scope.launch { dx.animateTo(0f) } },
                ) { change, amount -> change.consume(); scope.launch { dx.snapTo(dx.value + amount) } }
            }
            .clip(RoundedCornerShape(22.dp))
            .background(Brush.linearGradient(listOf(DashColors.PanelHi, DashColors.PanelLo)))
            .border(1.dp, DashColors.Ink.copy(alpha = 0.14f), RoundedCornerShape(22.dp))
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            Modifier.size(48.dp).clip(CircleShape).background(Brush.verticalGradient(listOf(DashColors.AcceptGlow, DashColors.Accept))),
            contentAlignment = Alignment.Center,
        ) { Text((t.appName.firstOrNull { it.isLetterOrDigit() } ?: t.appName.firstOrNull { !it.isWhitespace() } ?: ' ').uppercase(), style = dashText(22.sp, FontWeight.Bold, DashColors.AcceptInk)) }
        Column(Modifier.weight(1f)) {
            Text("${t.appName.uppercase()} · ${ago(now - item.atMs)}", style = dashText(14.sp, FontWeight.SemiBold, DashColors.AcceptGlow))
            Text(t.title, style = dashText(20.sp, FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (message.isNotEmpty()) Text(message, style = dashText(17.sp, FontWeight.Medium, DashColors.TextQuiet), maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        if (t.hasLocation) Chip("Go", accent = true) { goTo(t) }
        // Look at a place, or open any other link, on the dash phone; not while riding.
        if (!rideLock) {
            if (t.hasLocation) Chip("Maps") { openLink(context, t, inMaps = true) }
            else if (t.link != null) Chip("Open") { openLink(context, t, inMaps = false) }
        }
        if (t.canClear && !item.stale) Chip(t.clearLabel) { DashRepository.actions?.clearNotification(t.uid) }
    }
}

@Composable
private fun Chip(label: String, accent: Boolean = false, onClick: () -> Unit) {
    Row(
        Modifier.height(52.dp).clip(RoundedCornerShape(26.dp))
            .background(if (accent) Brush.verticalGradient(listOf(DashColors.Blue, DashColors.BlueDeep)) else Brush.linearGradient(listOf(DashColors.Ink.copy(alpha = 0.12f), DashColors.Ink.copy(alpha = 0.12f))))
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (accent) Icon(Icons.Rounded.Navigation, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
        Text(label, style = dashText(17.sp, FontWeight.Bold), maxLines = 1)
    }
}

private fun ago(ms: Long): String = when {
    ms < 60_000 -> "now"
    ms < 3_600_000 -> "${ms / 60_000} min ago"
    else -> "${ms / 3_600_000} hr ago"
}
