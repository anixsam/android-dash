package dev.anix.dash.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BluetoothDisabled
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.NearMe
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.TurnRight
import androidx.compose.material.icons.rounded.TwoWheeler
import androidx.compose.material.icons.rounded.VolumeDown
import androidx.compose.material.icons.rounded.VolumeUp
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.anix.dash.protocol.RemoteCommand
import dev.anix.dash.state.DashRepository
import dev.anix.dash.state.DashState
import dev.anix.dash.state.LinkStatus
import dev.anix.dash.state.MediaInfo
import dev.anix.dash.ui.components.ArtTile
import dev.anix.dash.ui.components.CardShape
import dev.anix.dash.ui.components.GlassCard
import dev.anix.dash.ui.components.IconTile
import dev.anix.dash.ui.components.Pill
import dev.anix.dash.ui.components.ProgressLine
import dev.anix.dash.ui.components.RoundButton
import dev.anix.dash.ui.components.Tile
import dev.anix.dash.ui.components.dashText
import dev.anix.dash.ui.components.numberText
import dev.anix.dash.ui.theme.DashColors
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** What the rail and tiles open. Supplied by MainActivity, which owns the intents. */
class DashNav(
    val openMaps: () -> Unit,
    val goHome: () -> Unit,
    val openSetup: () -> Unit,
    val openApps: () -> Unit,
)

@Composable
fun DashScreen(state: DashState, nav: DashNav, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        if (maxWidth > maxHeight) DashLandscape(state, nav) else DashPortrait(state, nav)
    }
}

@Composable
private fun DashLandscape(s: DashState, nav: DashNav) {
    Column(Modifier.fillMaxSize().padding(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TopBar(s)
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Rail(nav, vertical = true, modifier = Modifier.width(64.dp).fillMaxHeight())
            MapCard(s, Modifier.weight(1f).fillMaxHeight())
            Column(Modifier.width(330.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                MusicCard(s.media, Modifier.weight(1f).fillMaxWidth())
                Tiles(nav, Modifier.height(84.dp).fillMaxWidth())
            }
        }
        BottomStrip(s, Modifier.height(36.dp).fillMaxWidth().padding(start = 80.dp))
    }
}

@Composable
private fun DashPortrait(s: DashState, nav: DashNav) {
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        TopBar(s)
        MapCard(s, Modifier.fillMaxWidth().weight(1f))
        MusicCard(s.media, Modifier.fillMaxWidth().height(200.dp), big = true)
        Tiles(nav, Modifier.fillMaxWidth().height(96.dp))
        Rail(nav, vertical = false, modifier = Modifier.fillMaxWidth().height(72.dp))
        BottomStrip(s, Modifier.fillMaxWidth().height(36.dp))
    }
}

@Composable
private fun TopBar(s: DashState) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(1_000) } }
    Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
        Column {
            Text(SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(now)), style = dashText(28.sp, FontWeight.Bold))
            Text(SimpleDateFormat("EEE, MMM d", Locale.getDefault()).format(Date(now)), style = dashText(14.sp, FontWeight.Medium, DashColors.TextQuiet))
        }
        Spacer(Modifier.weight(1f))
        val linked = s.link == LinkStatus.CONNECTED
        Icon(
            if (s.link == LinkStatus.BLUETOOTH_OFF) Icons.Rounded.BluetoothDisabled else Icons.Rounded.Bluetooth,
            contentDescription = null, tint = if (linked) Color(0xFF5AA2FF) else DashColors.TextFaint, modifier = Modifier.size(20.dp),
        )
        Text(linkLabel(s), style = dashText(17.sp), modifier = Modifier.padding(start = 6.dp))
        Box(Modifier.padding(horizontal = 14.dp).width(1.dp).height(22.dp).background(Color.White.copy(alpha = 0.25f)))
        Text("${s.batteryPct}%", style = dashText(17.sp))
    }
}

private fun linkLabel(s: DashState) = when (s.link) {
    LinkStatus.CONNECTED -> "iPhone"
    LinkStatus.PAIRING -> "Pairing…"
    LinkStatus.CONNECTING -> "Connecting…"
    LinkStatus.WAITING_FOR_IPHONE -> "No iPhone"
    LinkStatus.BLUETOOTH_OFF -> "Bluetooth off"
}

@Composable
private fun Rail(nav: DashNav, vertical: Boolean, modifier: Modifier) {
    val home = Brush.verticalGradient(listOf(DashColors.Blue, DashColors.BlueDeep))
    val content: @Composable () -> Unit = {
        IconTile(Icons.Rounded.Home, "Dash", background = home) {}
        IconTile(Icons.Rounded.Map, "Open Google Maps", tint = DashColors.AcceptGlow, onClick = nav.openMaps)
        IconTile(Icons.Rounded.Settings, "Setup", onClick = nav.openSetup)
        IconTile(Icons.Rounded.Apps, "Other apps", onClick = nav.openApps)
    }
    GlassCard(modifier, shape = RoundedCornerShape(20.dp)) {
        if (vertical) {
            Column(Modifier.fillMaxSize().padding(vertical = 8.dp), verticalArrangement = Arrangement.SpaceBetween, horizontalAlignment = Alignment.CenterHorizontally) { content() }
        } else {
            Row(Modifier.fillMaxSize().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) { content() }
        }
    }
}

@Composable
private fun MapCard(s: DashState, modifier: Modifier) {
    Box(modifier.clip(CardShape).background(DashColors.Map).border(1.dp, DashColors.GlassBorder, CardShape)) {
        // Placeholder map until the offline MapLibre card lands (milestone 5): grid + heading arrow.
        Canvas(Modifier.fillMaxSize()) {
            val step = 56.dp.toPx()
            var x = -step / 2
            while (x < size.width) { drawLine(DashColors.MapRoad, androidx.compose.ui.geometry.Offset(x, 0f), androidx.compose.ui.geometry.Offset(x + step, size.height), 6.dp.toPx()); x += step * 1.6f }
            var y = step / 3
            while (y < size.height) { drawLine(DashColors.MapRoad, androidx.compose.ui.geometry.Offset(0f, y), androidx.compose.ui.geometry.Offset(size.width, y + step / 3), 6.dp.toPx()); y += step * 1.4f }
        }
        Box(Modifier.align(Alignment.Center).padding(bottom = 40.dp).size(40.dp).clip(RoundedCornerShape(50)).background(Color(0xFF2E7BFF)).border(3.dp, Color.White, RoundedCornerShape(50)), contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(18.dp).rotate(s.headingDeg ?: 0f)) {
                val p = Path().apply { moveTo(size.width / 2, 0f); lineTo(size.width, size.height); lineTo(size.width / 2, size.height * 0.75f); lineTo(0f, size.height); close() }
                drawPath(p, Color.White)
            }
        }

        val n = s.nav
        if (n != null) {
            Row(
                Modifier.padding(10.dp).clip(RoundedCornerShape(16.dp)).background(DashColors.NavGreen)
                    .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(16.dp))
                    .padding(start = 12.dp, end = 18.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val icon = s.navIcon
                if (icon != null) {
                    Image(icon.asImageBitmap(), contentDescription = null, colorFilter = ColorFilter.tint(Color.White), modifier = Modifier.size(44.dp))
                } else {
                    Icon(Icons.Rounded.TurnRight, contentDescription = null, tint = Color.White, modifier = Modifier.size(44.dp))
                }
                Column(Modifier.widthIn(max = 220.dp)) {
                    if (n.distance != null) Text(n.distance!!, style = dashText(30.sp, FontWeight.Bold))
                    Text(n.instruction, style = dashText(18.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        } else {
            Pill(Modifier.padding(10.dp)) { Text("Start a route in Google Maps", style = dashText(15.sp)) }
        }

        Row(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(10.dp).height(64.dp)
                .clip(RoundedCornerShape(16.dp)).background(Color(0xD1080C14))
                .border(1.dp, DashColors.GlassBorder, RoundedCornerShape(16.dp)).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(s.speedKmh?.toString() ?: "–", style = numberText(46.sp, DashColors.Accent))
                Text(" km/h", style = dashText(16.sp, color = DashColors.TextQuiet), modifier = Modifier.padding(bottom = 8.dp))
            }
            if (n != null) {
                TwoLine(n.remainingDistance ?: "", n.remainingTime ?: "")
                TwoLine(n.arrival ?: "", "Arrival")
            }
        }
    }
}


@Composable
private fun TwoLine(top: String, bottom: String) {
    Column {
        Text(top, style = dashText(17.sp))
        Text(bottom, style = dashText(17.sp, FontWeight.Medium, DashColors.TextQuiet))
    }
}

@Composable
private fun MusicCard(m: MediaInfo, modifier: Modifier, big: Boolean = false) {
    val send: (RemoteCommand) -> Unit = { DashRepository.actions?.media(it) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(m.playing) { while (m.playing) { now = System.currentTimeMillis(); delay(1_000) } }
    val elapsed = m.elapsedSec + if (m.playing) (now - m.elapsedAtMs) / 1000f * m.rate.coerceAtLeast(0f) else 0f
    val fraction = if (m.durationSec > 0f) elapsed / m.durationSec else 0f

    GlassCard(modifier, brush = Brush.linearGradient(listOf(Color(0x38785AA0), Color(0x2E28468C)))) {
        Column(Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ArtTile(size = 60.dp)
                Column(Modifier.weight(1f)) {
                    Text(m.title.ifEmpty { "Nothing playing" }, style = dashText(22.sp, FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val sub = listOf(m.artist, m.player.ifEmpty { "iPhone" }).filter { it.isNotEmpty() }.joinToString(" · ")
                    Text(sub, style = dashText(16.sp, FontWeight.Medium, DashColors.TextQuiet), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            ProgressLine(fraction, Modifier.fillMaxWidth())
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround, verticalAlignment = Alignment.CenterVertically) {
                val size = if (big) 72.dp else 60.dp
                RoundButton(Icons.Rounded.SkipPrevious, "Previous track", size = size) { send(RemoteCommand.PREVIOUS_TRACK) }
                RoundButton(if (m.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (m.playing) "Pause" else "Play", size = size, filled = true) {
                    send(RemoteCommand.TOGGLE_PLAY_PAUSE)
                }
                RoundButton(Icons.Rounded.SkipNext, "Next track", size = size) { send(RemoteCommand.NEXT_TRACK) }
            }
        }
    }
}

@Composable
private fun Tiles(nav: DashNav, modifier: Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Tile("Vol –", Icons.Rounded.VolumeDown, Modifier.weight(1f).fillMaxHeight()) { DashRepository.actions?.media(RemoteCommand.VOLUME_DOWN) }
        Tile("Vol +", Icons.Rounded.VolumeUp, Modifier.weight(1f).fillMaxHeight()) { DashRepository.actions?.media(RemoteCommand.VOLUME_UP) }
        Tile("Go Home", Icons.Rounded.NearMe, Modifier.weight(1f).fillMaxHeight(), onClick = nav.goHome)
    }
}

@Composable
private fun BottomStrip(s: DashState, modifier: Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.TwoWheeler, contentDescription = null, tint = Color(0xFF9FB4D6), modifier = Modifier.size(40.dp))
        Spacer(Modifier.weight(1f))
        Pill {
            Text(if (s.usbPower) "USB power on" else "On battery", style = dashText(15.sp))
            Box(Modifier.width(1.dp).height(18.dp).background(Color.White.copy(alpha = 0.25f)))
            Text(if (s.link == LinkStatus.CONNECTED) "iPhone linked" else linkLabel(s), style = dashText(15.sp))
        }
    }
}
