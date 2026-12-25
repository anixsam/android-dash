package dev.anix.dash.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.CloseFullscreen
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.BluetoothDisabled
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.NearMe
import androidx.compose.material.icons.rounded.Notifications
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.compose.ui.semantics.Role
import dev.anix.dash.protocol.RemoteCommand
import dev.anix.dash.state.DashRepository
import dev.anix.dash.state.DashState
import dev.anix.dash.state.LinkStatus
import dev.anix.dash.state.MediaInfo
import dev.anix.dash.state.clockPattern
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
import dev.anix.dash.ui.map.DashMap
import dev.anix.dash.ui.theme.DashColors
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** What the rail and tiles open. Supplied by MainActivity, which owns the intents. */
class DashNav(
    val openMap: () -> Unit,
    val openNotifications: () -> Unit,
    val openMaps: () -> Unit,
    val goHome: () -> Unit,
    val openSetup: () -> Unit,
    val openApps: () -> Unit,
    val openPhones: () -> Unit = {},
    /** Opens Open Headunit, the open-source Android Auto and CarPlay receiver, if it's installed. */
    val openHeadunit: () -> Unit = {},
)

@Composable
fun DashScreen(state: DashState, nav: DashNav, modifier: Modifier = Modifier) {
    // Big map: the music card and tiles step aside and the map takes their room. It turns
    // on by itself when a route starts; the corner button switches it either way.
    // Only a trip started from the dash counts: Maps' own guidance turning up (as it does
    // right after a restart) must not grow the map.
    val routing = state.route != null || state.googleTrip != null
    // The app always opens with the small map; only a route starting or ending later switches it.
    var bigMap by rememberSaveable { mutableStateOf(false) }
    var lastRouting by rememberSaveable { mutableStateOf(routing) }
    LaunchedEffect(routing) { if (routing != lastRouting) { bigMap = routing; lastRouting = routing } }
    BoxWithConstraints(modifier.fillMaxSize()) {
        if (maxWidth > maxHeight) DashLandscape(state, nav, bigMap) { bigMap = !bigMap }
        else DashPortrait(state, nav, bigMap) { bigMap = !bigMap }
    }
}

@Composable
private fun DashLandscape(s: DashState, nav: DashNav, bigMap: Boolean, toggleBig: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TopBar(s, nav.openPhones)
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Rail(nav, s.unread, vertical = true, modifier = Modifier.width(64.dp).fillMaxHeight())
            MapCard(s, nav.openMap, bigMap, toggleBig, Modifier.weight(1f).fillMaxHeight())
            if (!bigMap) {
                Column(Modifier.width(300.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    MusicCard(s.media, Modifier.weight(1f).fillMaxWidth(), rideLock = s.rideLock)
                    Tiles(nav, Modifier.height(80.dp).fillMaxWidth())
                }
            }
        }
    }
}

@Composable
private fun DashPortrait(s: DashState, nav: DashNav, bigMap: Boolean, toggleBig: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        TopBar(s, nav.openPhones)
        MapCard(s, nav.openMap, bigMap, toggleBig, Modifier.fillMaxWidth().weight(1f))
        if (!bigMap) {
            MusicCard(s.media, Modifier.fillMaxWidth().height(200.dp), big = true, rideLock = s.rideLock)
            Tiles(nav, Modifier.fillMaxWidth().height(96.dp))
        }
        Rail(nav, s.unread, vertical = false, modifier = Modifier.fillMaxWidth().height(72.dp))
    }
}

@Composable
private fun TopBar(s: DashState, openPhones: () -> Unit) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(1_000) } }
    // Time and date on one line, so nothing is clipped on a short landscape screen.
    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(verticalAlignment = Alignment.Bottom) {
            val time = SimpleDateFormat(clockPattern(s.clock24), Locale.getDefault()).format(Date(now))
            Text(time.substringBefore(' '), style = dashText(30.sp, FontWeight.Bold))
            if (!s.clock24) Text(" " + time.substringAfter(' '), style = dashText(16.sp, FontWeight.SemiBold, DashColors.TextQuiet), modifier = Modifier.padding(bottom = 4.dp))
            Text(
                "   " + SimpleDateFormat("EEE, d MMM", Locale.getDefault()).format(Date(now)),
                style = dashText(17.sp, FontWeight.Medium, DashColors.TextQuiet), modifier = Modifier.padding(bottom = 3.dp),
            )
        }
        Spacer(Modifier.weight(1f))
        // Standing reminder while Holder reminder is on (the full alert still comes at the end).
        if (s.holderReminderOn && s.activeCall == null) {
            Row(
                Modifier.padding(end = 12.dp).clip(RoundedCornerShape(14.dp)).background(DashColors.Accent.copy(alpha = 0.16f))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(Icons.Rounded.PhoneAndroid, contentDescription = null, tint = DashColors.Accent, modifier = Modifier.size(18.dp))
                Text("Take phone off holder", style = dashText(15.sp, FontWeight.SemiBold), maxLines = 1)
            }
        }
        s.activeCall?.let { c ->
            // Call timer; tap to close it when the call is over (iOS doesn't tell us).
            val secs = ((now - c.startedAtMs) / 1000).coerceAtLeast(0)
            Row(
                Modifier.padding(end = 12.dp).heightIn(min = 40.dp).clip(RoundedCornerShape(20.dp))
                    .background(Color(0xFF34C759)).clickable(role = Role.Button) { DashRepository.clearActiveCall() }
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(Icons.Rounded.Call, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                val time = if (secs >= 3600) "%d:%02d:%02d".format(secs / 3600, (secs / 60) % 60, secs % 60)
                else "%d:%02d".format(secs / 60, secs % 60)
                Text(
                    "${c.caller.take(14)} · $time",
                    style = dashText(16.sp, FontWeight.Bold, Color.White), maxLines = 1,
                )
                Text("✕", style = dashText(15.sp, FontWeight.Bold, Color.White.copy(alpha = 0.8f)))
            }
        }
        val linked = s.link == LinkStatus.CONNECTED
        // Tap the phone status to pick a recent phone.
        Row(
            Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button, onClick = openPhones)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                if (s.link == LinkStatus.BLUETOOTH_OFF) Icons.Rounded.BluetoothDisabled else Icons.Rounded.Bluetooth,
                contentDescription = null, tint = if (linked) Color(0xFF5AA2FF) else DashColors.TextFaint, modifier = Modifier.size(20.dp),
            )
            Text(linkLabel(s), style = dashText(17.sp), modifier = Modifier.padding(start = 6.dp))
            val phoneBattery = s.phoneBattery
            if (linked && phoneBattery != null) {
                Text(
                    " $phoneBattery%", style = dashText(17.sp, color = if (phoneBattery <= 15) Color(0xFFFF6B5A) else DashColors.Text),
                )
            }
        }
        Box(Modifier.padding(horizontal = 14.dp).width(1.dp).height(22.dp).background(DashColors.Ink.copy(alpha = 0.25f)))
        Text("Dash " + if (s.usbPower) "USB · ${s.batteryPct}%" else "${s.batteryPct}%", style = dashText(17.sp))
    }
}

private fun linkLabel(s: DashState) = when (s.link) {
    LinkStatus.CONNECTED -> "Phone"
    LinkStatus.PAIRING -> "Pairing…"
    LinkStatus.CONNECTING -> "Connecting…"
    LinkStatus.WAITING_FOR_PHONE -> "No phone"
    LinkStatus.BLUETOOTH_OFF -> "Bluetooth off"
}

@Composable
private fun Rail(nav: DashNav, unread: Int, vertical: Boolean, modifier: Modifier) {
    val home = Brush.verticalGradient(listOf(DashColors.Blue, DashColors.BlueDeep))
    val content: @Composable () -> Unit = {
        IconTile(Icons.Rounded.Home, "Dash", background = home) {}
        IconTile(Icons.Rounded.Map, "Map", tint = DashColors.AcceptGlow, onClick = nav.openMap)
        Box {
            IconTile(Icons.Rounded.Notifications, "Notifications", onClick = nav.openNotifications)
            if (unread > 0) {
                Box(
                    Modifier.align(Alignment.TopEnd).size(24.dp).clip(RoundedCornerShape(12.dp)).background(DashColors.Decline),
                    contentAlignment = Alignment.Center,
                ) { Text(if (unread > 9) "9+" else "$unread", style = dashText(13.sp, FontWeight.Bold)) }
            }
        }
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
private fun MapCard(s: DashState, onOpen: () -> Unit, bigMap: Boolean, toggleBig: () -> Unit, modifier: Modifier) {
    Box(modifier.clip(CardShape).background(DashColors.Map).border(1.dp, DashColors.GlassBorder, CardShape)) {
        DashMap(
            position = s.position, headingDeg = s.headingDeg, route = s.route?.points ?: s.googleLine,
            follow = true, interactive = false, modifier = Modifier.fillMaxSize(),
            pin = s.googleTrip?.destination?.location,
            stops = s.googleTrip?.stops.orEmpty().map { it.location },
        )
        // The card itself is a button into the full map screen.
        Box(Modifier.fillMaxSize().clickable(role = Role.Button, onClickLabel = "Open map", onClick = onOpen))

        // Overlays stay small and in the corners so the road ahead stays visible.
        val n = s.nav
        if (n != null) {
            TurnBanner(n, s.navIcon, Modifier.padding(8.dp), iconSize = 38.dp, distanceSize = 26.sp, maxWidth = 210.dp)
        } else {
            Pill(Modifier.padding(8.dp)) { Text("Tap to plan a route", style = dashText(14.sp)) }
        }

        RoundButton(
            if (bigMap) Icons.Rounded.CloseFullscreen else Icons.Rounded.OpenInFull,
            if (bigMap) "Smaller map" else "Bigger map",
            modifier = Modifier.align(Alignment.TopEnd).padding(8.dp), size = if (s.rideLock) 68.dp else 52.dp, onClick = toggleBig,
        )

        // Over the limit: the whole speed box turns red.
        val over = s.overspeed
        Row(
            Modifier.align(Alignment.BottomStart).padding(8.dp).height(if (s.rideLock) 72.dp else 56.dp)
                .clip(RoundedCornerShape(16.dp)).background(if (over) DashColors.Decline else DashColors.PanelDeep)
                .border(1.dp, DashColors.GlassBorder, RoundedCornerShape(16.dp)).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(s.speedKmh?.toString() ?: "–", style = numberText(if (s.rideLock) 54.sp else 40.sp, if (over) Color.White else DashColors.Accent))
                Text(" km/h", style = dashText(14.sp, color = if (over) Color.White else DashColors.TextQuiet), modifier = Modifier.padding(bottom = 7.dp))
            }
            if (n != null) {
                TwoLine(n.remainingDistance ?: "", n.arrival?.let { "arrive $it" } ?: n.remainingTime ?: "", over)
            }
        }

        if (bigMap) MiniPlayer(s.media, s.rideLock, Modifier.align(Alignment.BottomEnd).padding(8.dp))
    }
}

/** Now playing in one line with play/pause and next, for the big map. */
@Composable
private fun MiniPlayer(m: MediaInfo, rideLock: Boolean, modifier: Modifier) {
    val send: (RemoteCommand) -> Unit = { DashRepository.actions?.media(it) }
    val button = if (rideLock) 64.dp else 48.dp
    Row(
        modifier.height(if (rideLock) 72.dp else 56.dp).widthIn(max = 340.dp).clip(RoundedCornerShape(16.dp)).background(DashColors.PanelDeep)
            .border(1.dp, DashColors.GlassBorder, RoundedCornerShape(16.dp)).padding(start = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Column(Modifier.weight(1f, fill = false)) {
            Text(m.title.ifEmpty { "Nothing playing" }, style = dashText(15.sp, FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (m.artist.isNotEmpty()) Text(m.artist, style = dashText(13.sp, FontWeight.Medium, DashColors.TextQuiet), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        RoundButton(if (m.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (m.playing) "Pause" else "Play", size = button, filled = true) {
            send(RemoteCommand.TOGGLE_PLAY_PAUSE)
        }
        RoundButton(Icons.Rounded.SkipNext, "Next track", size = button) { send(RemoteCommand.NEXT_TRACK) }
    }
}

@Composable
private fun TwoLine(top: String, bottom: String, onRed: Boolean) {
    Column {
        Text(top, style = dashText(17.sp, color = if (onRed) Color.White else DashColors.Text))
        Text(bottom, style = dashText(17.sp, FontWeight.Medium, if (onRed) Color.White else DashColors.TextQuiet))
    }
}

@Composable
private fun MusicCard(m: MediaInfo, modifier: Modifier, big: Boolean = false, rideLock: Boolean = false) {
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
                    val sub = listOf(m.artist, m.player.ifEmpty { "Phone" }).filter { it.isNotEmpty() }.joinToString(" · ")
                    Text(sub, style = dashText(16.sp, FontWeight.Medium, DashColors.TextQuiet), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            ProgressLine(fraction, Modifier.fillMaxWidth())
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround, verticalAlignment = Alignment.CenterVertically) {
                val size = if (rideLock) 80.dp else if (big) 72.dp else 60.dp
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
        Tile("Auto", Icons.Rounded.DirectionsCar, Modifier.weight(1f).fillMaxHeight(), onClick = nav.openHeadunit)
    }
}
