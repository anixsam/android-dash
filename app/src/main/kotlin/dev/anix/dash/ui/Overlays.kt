package dev.anix.dash.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Headset
import androidx.compose.material.icons.rounded.TurnRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.anix.dash.state.CallInfo
import dev.anix.dash.state.DashRepository
import dev.anix.dash.state.DashState
import dev.anix.dash.state.ToastInfo
import dev.anix.dash.ui.components.Pill
import dev.anix.dash.ui.components.ProgressLine
import dev.anix.dash.ui.components.dashText
import dev.anix.dash.ui.components.numberText
import dev.anix.dash.ui.theme.DashColors
import kotlinx.coroutines.delay

// ---------------------------------------------------------------------------
// Incoming call
// ---------------------------------------------------------------------------

/** Full-screen call layer. The caller provides the frosted backdrop (Haze) through [modifier]. */
@Composable
fun CallOverlay(state: DashState, call: CallInfo, modifier: Modifier = Modifier) {
    val haptic = LocalHapticFeedback.current
    LaunchedEffect(call.uid) { haptic.performHapticFeedback(HapticFeedbackType.LongPress) }

    // One tap only: a bump in the road must not hit both buttons.
    var lastTap by remember { mutableLongStateOf(0L) }
    fun once(action: () -> Unit) {
        val now = System.currentTimeMillis()
        if (now - lastTap < 300) return
        lastTap = now
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        action()
    }
    val accept = { once { DashRepository.actions?.acceptCall(call.uid); DashRepository.hideCall() } }
    val decline = { once { DashRepository.actions?.declineCall(call.uid) } }

    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .background(Brush.radialGradient(listOf(DashColors.AcceptGlow.copy(alpha = 0.22f), Color.Transparent), radius = 700f))
            .pointerInput(Unit) { // swallow taps meant for the dash below
                awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } }
            }
    ) {
        val landscape = maxWidth > maxHeight
        // Keep riding information on top during the call.
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            state.nav?.let { n ->
                Pill(background = DashColors.NavGreen) {
                    Icon(Icons.Rounded.TurnRight, contentDescription = null, tint = Color.White, modifier = Modifier.size(24.dp))
                    Text(listOfNotNull(n.distance, n.instruction.take(22)).joinToString(" · "), style = dashText(18.sp, FontWeight.Bold), maxLines = 1)
                }
            }
            Spacer(Modifier.weight(1f))
            Pill(background = Color.White.copy(alpha = 0.08f)) {
                Text(state.speedKmh?.toString() ?: "–", style = numberText(30.sp, DashColors.Accent))
                Text("km/h", style = dashText(15.sp, color = DashColors.TextQuiet))
            }
        }

        if (landscape) {
            Row(Modifier.fillMaxSize().padding(start = 40.dp, end = 24.dp, top = 64.dp, bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                CallerAvatar(call, 144.dp)
                Spacer(Modifier.width(40.dp))
                CallerText(call, Modifier.weight(1f), center = false)
                CallButtons(call, accept, decline, 120.dp)
            }
        } else {
            Column(Modifier.fillMaxSize().padding(start = 24.dp, end = 24.dp, top = 96.dp, bottom = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                CallerAvatar(call, 160.dp)
                Spacer(Modifier.height(36.dp))
                CallerText(call, Modifier.fillMaxWidth(), center = true)
                Spacer(Modifier.weight(1f))
                CallButtons(call, accept, decline, 140.dp)
                Spacer(Modifier.height(24.dp))
                HideButton()
            }
        }
        if (landscape) HideButton(Modifier.align(Alignment.BottomStart).padding(20.dp))
    }
}

@Composable
private fun CallerAvatar(call: CallInfo, size: Dp) {
    val t = rememberInfiniteTransition(label = "ring")
    val ring by t.animateFloat(0f, 1f, infiniteRepeatable(tween(2400, easing = LinearEasing)), label = "ripple")
    Box(Modifier.size(size * 1.45f), contentAlignment = Alignment.Center) {
        for (offset in listOf(0f, 0.5f)) {
            val p = (ring + offset) % 1f
            Box(
                Modifier.size(size * 1.45f).scale(0.85f + 0.5f * p).graphicsLayer { alpha = 0.9f * (1f - p) }
                    .border(2.dp, DashColors.AcceptGlow.copy(alpha = 0.7f), CircleShape)
            )
        }
        Box(
            Modifier.size(size).clip(CircleShape)
                .background(Brush.linearGradient(listOf(DashColors.AcceptGlow, DashColors.Blue, DashColors.ArtB)))
                .padding(4.dp).clip(CircleShape)
                .background(Brush.radialGradient(listOf(Color(0xFF2A3550), Color(0xFF111827)))),
            contentAlignment = Alignment.Center,
        ) {
            Text(initials(call.caller), style = numberText((size.value * 0.4f).sp))
        }
    }
}

private fun initials(name: String): String {
    val words = name.split(' ').filter { it.firstOrNull()?.isLetter() == true }
    return when {
        words.isEmpty() -> "?"
        words.size == 1 -> words[0].take(2).uppercase()
        else -> "${words.first().first()}${words.last().first()}".uppercase()
    }
}

@Composable
private fun CallerText(call: CallInfo, modifier: Modifier, center: Boolean) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(call.uid) { while (true) { now = System.currentTimeMillis(); delay(1_000) } }
    val secs = ((now - call.startedAtMs) / 1000).coerceAtLeast(0)
    val align = if (center) Alignment.CenterHorizontally else Alignment.Start
    Column(modifier, horizontalAlignment = align, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("INCOMING CALL · ${secs / 60}:%02d".format(secs % 60), style = dashText(16.sp, FontWeight.Bold, DashColors.AcceptGlow))
        Text(
            call.caller, style = numberText(54.sp), maxLines = 2, overflow = TextOverflow.Ellipsis,
            textAlign = if (center) TextAlign.Center else TextAlign.Start,
        )
        Text("${call.detail} · from your iPhone", style = dashText(19.sp, FontWeight.Medium, DashColors.TextQuiet))
        Pill(Modifier.padding(top = 6.dp), background = Color.White.copy(alpha = 0.08f)) {
            Icon(Icons.Rounded.Headset, contentDescription = null, tint = Color(0xFF8CC4FF), modifier = Modifier.size(20.dp))
            Text("Answers in your helmet", style = dashText(15.sp, color = Color(0xFFDDE3EC)))
        }
    }
}

@Composable
private fun CallButtons(call: CallInfo, accept: () -> Unit, decline: () -> Unit, size: Dp) {
    val t = rememberInfiniteTransition(label = "glow")
    val glow by t.animateFloat(0.45f, 0.75f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "glow")
    Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
        BigRoundButton(
            "Decline", Icons.Rounded.CallEnd, size, enabled = call.canDecline,
            brush = Brush.radialGradient(listOf(DashColors.DeclineHi, DashColors.Decline)), ink = Color.White,
            shadow = Color(0xFFE5484D).copy(alpha = 0.45f), onClick = decline,
        )
        BigRoundButton(
            "Accept", Icons.Rounded.Call, size, enabled = call.canAccept,
            brush = Brush.radialGradient(listOf(DashColors.AcceptHi, DashColors.Accept)), ink = DashColors.AcceptInk,
            shadow = DashColors.AcceptGlow.copy(alpha = glow), onClick = accept,
        )
    }
}

@Composable
private fun BigRoundButton(
    label: String, icon: ImageVector, size: Dp, enabled: Boolean,
    brush: Brush, ink: Color, shadow: Color, onClick: () -> Unit,
) {
    Column(
        Modifier.clip(RoundedCornerShape(24.dp)).clickable(enabled = enabled, role = Role.Button, onClickLabel = label, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier.size(size).shadow(24.dp, CircleShape, ambientColor = shadow, spotColor = shadow)
                .clip(CircleShape).background(brush).border(1.dp, Color.White.copy(alpha = 0.28f), CircleShape)
                .graphicsLayer { alpha = if (enabled) 1f else 0.4f },
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(size * 0.45f))
        }
        Text(label, style = dashText(21.sp, FontWeight.Bold))
    }
}

@Composable
private fun HideButton(modifier: Modifier = Modifier) {
    Row(
        modifier.height(56.dp).clip(RoundedCornerShape(28.dp)).background(Color.White.copy(alpha = 0.06f))
            .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(28.dp))
            .clickable(role = Role.Button) { DashRepository.hideCall() }.padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(Icons.Rounded.ExpandMore, contentDescription = null, tint = Color(0xFFDDE3EC))
        Text("Hide, keep ringing", style = dashText(16.sp, color = Color(0xFFDDE3EC)))
    }
}

// ---------------------------------------------------------------------------
// Notification toast
// ---------------------------------------------------------------------------

const val TOAST_MS = 8_000L

/** One toast at a time; the newest shows first. The caller provides the frosted backdrop through [modifier]. */
@Composable
fun NotificationToast(toast: ToastInfo, modifier: Modifier = Modifier) {
    var now by remember(toast.uid) { mutableLongStateOf(System.currentTimeMillis()) }
    val shownAt = remember(toast.uid) { System.currentTimeMillis() }
    LaunchedEffect(toast.uid) {
        while (now - shownAt < TOAST_MS) { delay(100); now = System.currentTimeMillis() }
        DashRepository.dismissToast(toast.uid)
    }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Color(0xC7161C2A))
                .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(22.dp))
                .padding(start = 20.dp, end = 16.dp, top = 16.dp, bottom = 16.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Box(
                Modifier.size(64.dp).clip(RoundedCornerShape(16.dp))
                    .background(Brush.verticalGradient(listOf(DashColors.AcceptGlow, DashColors.Accept))),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.ChatBubble, contentDescription = null, tint = DashColors.AcceptInk, modifier = Modifier.size(32.dp)) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("${toast.appName.uppercase()} · NOW", style = dashText(16.sp, FontWeight.SemiBold, DashColors.AcceptGlow))
                Text(toast.title, style = dashText(28.sp, FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (toast.message.isNotEmpty()) {
                    Text(toast.message, style = dashText(22.sp, FontWeight.Medium, Color(0xFFD5DBE3)), maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            if (toast.hasLocation) {
                Box(
                    Modifier.size(width = 156.dp, height = 80.dp).clip(RoundedCornerShape(18.dp))
                        .background(Brush.verticalGradient(listOf(DashColors.Blue, DashColors.BlueDeep)))
                        .clickable(role = Role.Button) { DashRepository.actions?.navigateFromNotification(toast.uid) },
                    contentAlignment = Alignment.Center,
                ) { Text("Navigate", style = dashText(22.sp, FontWeight.Bold), maxLines = 1) }
            }
            if (toast.canClear && !toast.hasLocation) {
                Box(
                    Modifier.size(width = 128.dp, height = 80.dp).clip(RoundedCornerShape(18.dp)).background(Color.White.copy(alpha = 0.12f))
                        .clickable(role = Role.Button) { DashRepository.actions?.clearNotification(toast.uid) },
                    contentAlignment = Alignment.Center,
                ) { Text(toast.clearLabel, style = dashText(22.sp, FontWeight.Bold), maxLines = 1) }
            }
            Box(
                Modifier.size(80.dp).clip(RoundedCornerShape(18.dp)).background(Color.White.copy(alpha = 0.12f))
                    .clickable(role = Role.Button, onClickLabel = "Close") { DashRepository.dismissToast(toast.uid) },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.Close, contentDescription = "Close", tint = Color.White, modifier = Modifier.size(32.dp)) }
        }
        ProgressLine(1f - (now - shownAt).toFloat() / TOAST_MS, Modifier.fillMaxWidth(), color = DashColors.AcceptGlow)
    }
}
