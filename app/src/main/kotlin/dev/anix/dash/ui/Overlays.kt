package dev.anix.dash.ui

import android.content.res.Configuration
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
import androidx.compose.ui.platform.LocalConfiguration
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

/**
 * Full-screen incoming call, laid out like a phone's own: caller at the top, ringing time,
 * red Decline and green Accept at the bottom (big enough for gloves). Riding info stays in
 * a thin strip on top. The caller provides the frosted backdrop (Haze) through [modifier].
 */
@Composable
fun CallOverlay(state: DashState, call: CallInfo, modifier: Modifier = Modifier) {
    val (accept, decline) = rememberCallActions(call)

    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xF01B2433), Color(0xF20B0F17), Color(0xFA05070B))))
            .pointerInput(Unit) { // swallow taps meant for the dash below
                awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } }
            }
    ) {
        val landscape = maxWidth > maxHeight
        RideStrip(state, Modifier.align(Alignment.TopCenter))

        if (landscape) {
            Row(
                Modifier.fillMaxSize().padding(start = 48.dp, end = 40.dp, top = 56.dp, bottom = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CallerAvatar(call, 120.dp)
                Spacer(Modifier.width(32.dp))
                CallerText(call, Modifier.weight(1f), center = false)
                CallButtons(call, accept, decline, 104.dp, gap = 40.dp)
            }
            HideButton(Modifier.align(Alignment.BottomStart).padding(16.dp))
        } else {
            Column(
                Modifier.fillMaxSize().padding(start = 24.dp, end = 24.dp, top = 88.dp, bottom = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                CallerText(call, Modifier.fillMaxWidth(), center = true)
                Spacer(Modifier.height(28.dp))
                CallerAvatar(call, 150.dp)
                Spacer(Modifier.weight(1f))
                CallButtons(call, accept, decline, 112.dp, gap = 96.dp)
                Spacer(Modifier.height(20.dp))
                HideButton()
            }
        }
    }
}

/** Buzzes while [call] rings and returns what Accept and Decline do. */
@Composable
private fun rememberCallActions(call: CallInfo): Pair<() -> Unit, () -> Unit> {
    val haptic = LocalHapticFeedback.current
    // Buzz like a ringing phone: twice every 2 s while the call is on screen.
    LaunchedEffect(call.uid) {
        while (true) {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress); delay(250)
            haptic.performHapticFeedback(HapticFeedbackType.LongPress); delay(1_750)
        }
    }

    // One tap only: a bump in the road must not hit both buttons.
    var lastTap by remember { mutableLongStateOf(0L) }
    fun once(action: () -> Unit) {
        val now = System.currentTimeMillis()
        if (now - lastTap < 300) return
        lastTap = now
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        action()
    }
    val accept = { once { DashRepository.actions?.acceptCall(call.uid); DashRepository.answered(call); DashRepository.hideCall() } }
    val decline = { once { DashRepository.actions?.declineCall(call.uid) } }
    return accept to decline
}

/** The ringing call as a card over Google Maps or another app: caller, Decline, Accept and a small hide button. */
@Composable
fun CallCard(call: CallInfo) {
    val (accept, decline) = rememberCallActions(call)
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    // Full width, so the name and both buttons are big enough to hit with gloves.
    Box(Modifier.padding(10.dp).fillMaxWidth()) {
        val card = Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Color(0xF7101622))
            .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(28.dp)).padding(12.dp)
        if (landscape) {
            Row(card, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CardHide()
                CardCaller(call, Modifier.weight(1f))
                CardButton("Decline", Icons.Rounded.CallEnd, Color(0xFFEB4D3D), call.canDecline, Modifier.width(220.dp), decline)
                CardButton("Accept", Icons.Rounded.Call, Color(0xFF248A3D), call.canAccept, Modifier.width(220.dp), accept)
            }
        } else {
            Column(card, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CardCaller(call, Modifier.weight(1f))
                    CardHide()
                }
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    CardButton("Decline", Icons.Rounded.CallEnd, Color(0xFFEB4D3D), call.canDecline, Modifier.weight(1f), decline)
                    CardButton("Accept", Icons.Rounded.Call, Color(0xFF248A3D), call.canAccept, Modifier.weight(1f), accept)
                }
            }
        }
    }
}

@Composable
private fun CardCaller(call: CallInfo, modifier: Modifier) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(call.uid) { while (true) { now = System.currentTimeMillis(); delay(1_000) } }
    val secs = ((now - call.startedAtMs) / 1000).coerceAtLeast(0)
    Column(modifier) {
        Text(call.caller, style = dashText(26.sp, FontWeight.Bold, Color.White), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            "${call.detail} · ringing ${secs / 60}:%02d".format(secs % 60),
            style = dashText(16.sp, FontWeight.Medium, Color.White.copy(alpha = 0.7f)), maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun CardButton(label: String, icon: ImageVector, color: Color, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier.height(84.dp).graphicsLayer { alpha = if (enabled) 1f else 0.4f }.clip(RoundedCornerShape(24.dp)).background(color)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = label, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) {
        Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(32.dp))
        Text(label, style = dashText(20.sp, FontWeight.Bold, Color.White), maxLines = 1)
    }
}

/** Hides the card; the phone keeps ringing. */
@Composable
private fun CardHide() {
    Box(
        Modifier.size(56.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.10f))
            .clickable(role = Role.Button, onClickLabel = "Hide, keep ringing") { DashRepository.hideCall() },
        contentAlignment = Alignment.Center,
    ) { Icon(Icons.Rounded.ExpandMore, contentDescription = "Hide, keep ringing", tint = Color.White.copy(alpha = 0.8f)) }
}

/** Speed and the next turn, small, so the road info is never lost during a call. */
@Composable
private fun RideStrip(state: DashState, modifier: Modifier) {
    Row(
        modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        state.nav?.let { n ->
            Pill(background = DashColors.NavGreen) {
                Icon(Icons.Rounded.TurnRight, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                Text(listOfNotNull(n.distance, n.instruction.take(26)).joinToString(" · "), style = dashText(16.sp, FontWeight.Bold), maxLines = 1)
            }
        }
        Spacer(Modifier.weight(1f))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(state.speedKmh?.toString() ?: "–", style = numberText(28.sp, if (state.overspeed) Color(0xFFFF6B5A) else DashColors.Accent))
            Text(" km/h", style = dashText(14.sp, color = Color.White.copy(alpha = 0.6f)), modifier = Modifier.padding(bottom = 4.dp))
        }
    }
}

@Composable
private fun CallerAvatar(call: CallInfo, size: Dp) {
    val t = rememberInfiniteTransition(label = "ring")
    val ring by t.animateFloat(0f, 1f, infiniteRepeatable(tween(2000, easing = LinearEasing)), label = "ripple")
    Box(Modifier.size(size * 1.4f), contentAlignment = Alignment.Center) {
        // Soft rings spreading out, like a ringing contact photo.
        for (offset in listOf(0f, 0.5f)) {
            val p = (ring + offset) % 1f
            Box(
                Modifier.size(size).scale(1f + 0.4f * p).graphicsLayer { alpha = 0.35f * (1f - p) }
                    .clip(CircleShape).background(Color.White)
            )
        }
        Box(
            Modifier.size(size).clip(CircleShape)
                .background(Brush.linearGradient(listOf(Color(0xFF8E9AAF), Color(0xFF5D6B82)))),
            contentAlignment = Alignment.Center,
        ) {
            Text(initials(call.caller), style = dashText((size.value * 0.38f).sp, FontWeight.Medium, Color.White))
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
    val textAlign = if (center) TextAlign.Center else TextAlign.Start
    Column(modifier, horizontalAlignment = align, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            "Incoming call",
            style = dashText(17.sp, FontWeight.Medium, Color.White.copy(alpha = 0.7f)),
        )
        Text(
            call.caller, style = dashText(44.sp, FontWeight.Normal, Color.White), maxLines = 2,
            overflow = TextOverflow.Ellipsis, textAlign = textAlign,
        )
        Text(
            "${call.detail}  ·  ringing ${secs / 60}:%02d".format(secs % 60),
            style = dashText(17.sp, FontWeight.Medium, Color.White.copy(alpha = 0.6f)),
        )
        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Rounded.Headset, contentDescription = null, tint = Color.White.copy(alpha = 0.55f), modifier = Modifier.size(18.dp))
            Text("Answers in your helmet", style = dashText(14.sp, FontWeight.Medium, Color.White.copy(alpha = 0.55f)))
        }
    }
}

@Composable
private fun CallButtons(call: CallInfo, accept: () -> Unit, decline: () -> Unit, size: Dp, gap: Dp) {
    // The green button nudges its handset, as phones do, to draw the eye.
    val t = rememberInfiniteTransition(label = "nudge")
    val tilt by t.animateFloat(-12f, 12f, infiniteRepeatable(tween(140), RepeatMode.Reverse), label = "tilt")
    val beat by t.animateFloat(0f, 1f, infiniteRepeatable(tween(1600, easing = LinearEasing)), label = "beat")
    val shaking = beat < 0.35f
    Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
        RoundCallButton(
            "Decline", Icons.Rounded.CallEnd, size, enabled = call.canDecline,
            color = Color(0xFFEB4D3D), iconRotation = 0f, onClick = decline,
        )
        RoundCallButton(
            "Accept", Icons.Rounded.Call, size, enabled = call.canAccept,
            color = Color(0xFF34C759), iconRotation = if (shaking) tilt else 0f, onClick = accept,
        )
    }
}

@Composable
private fun RoundCallButton(
    label: String, icon: ImageVector, size: Dp, enabled: Boolean,
    color: Color, iconRotation: Float, onClick: () -> Unit,
) {
    Column(
        Modifier.clip(RoundedCornerShape(24.dp)).clickable(enabled = enabled, role = Role.Button, onClickLabel = label, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            Modifier.size(size).shadow(18.dp, CircleShape, ambientColor = color.copy(alpha = 0.5f), spotColor = color.copy(alpha = 0.5f))
                .clip(CircleShape).background(color)
                .graphicsLayer { alpha = if (enabled) 1f else 0.4f },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                icon, contentDescription = null, tint = Color.White,
                modifier = Modifier.size(size * 0.42f).graphicsLayer { rotationZ = iconRotation },
            )
        }
        Text(label, style = dashText(17.sp, FontWeight.Medium, Color.White))
    }
}

@Composable
private fun HideButton(modifier: Modifier = Modifier) {
    Row(
        modifier.height(52.dp).clip(RoundedCornerShape(26.dp)).background(Color.White.copy(alpha = 0.08f))
            .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(26.dp))
            .clickable(role = Role.Button) { DashRepository.hideCall() }.padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(Icons.Rounded.ExpandMore, contentDescription = null, tint = Color.White.copy(alpha = 0.6f))
        Text("Hide, keep ringing", style = dashText(15.sp, color = Color.White.copy(alpha = 0.6f)))
    }
}
