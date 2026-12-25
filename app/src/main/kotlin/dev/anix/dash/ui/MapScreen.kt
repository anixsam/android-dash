package dev.anix.dash.ui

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.TwoWheeler
import androidx.compose.material.icons.automirrored.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.anix.dash.protocol.Geo
import dev.anix.dash.protocol.LatLon
import dev.anix.dash.protocol.Place
import dev.anix.dash.state.DashRepository
import dev.anix.dash.state.DashState
import dev.anix.dash.state.TravelMode
import dev.anix.dash.state.PendingPlace
import kotlinx.coroutines.delay
import java.util.Locale
import dev.anix.dash.ui.components.Pill
import dev.anix.dash.ui.components.dashText
import dev.anix.dash.ui.components.numberText
import dev.anix.dash.ui.map.DashMap
import dev.anix.dash.ui.theme.DashColors

/**
 * The standalone map: search a place (with the dash's own big-key keyboard), preview it,
 * start in-app turn-by-turn, set Home, and manage offline maps. Meant to be used while
 * stopped; once riding, the dash's map card and the turn popup show the same route.
 */
@Composable
fun MapScreen(state: DashState, onBack: () -> Unit, openGoogleMaps: () -> Unit) {
    val nav = DashRepository.nav
    var query by remember { mutableStateOf(state.search.query) }
    var typing by remember { mutableStateOf(false) }
    var showOffline by remember { mutableStateOf(false) }
    var mapCenter by remember { mutableStateOf<LatLon?>(null) }
    var follow by remember { mutableStateOf(state.route != null) }
    var recenter by remember { mutableIntStateOf(0) }
    val routing = state.route != null
    val pending = state.pending

    // A search started from a shared link fills the box.
    LaunchedEffect(state.search.query) { if (state.search.query.isNotEmpty()) query = state.search.query }
    // Riding: no typing and no download panel; both stay closed after the stop.
    val locked = state.rideLock
    LaunchedEffect(locked) { if (locked) { typing = false; showOffline = false } }
    LaunchedEffect(routing) { if (routing) { typing = false; follow = true } }

    Box(Modifier.fillMaxSize().background(DashColors.Map)) {
        DashMap(
            position = state.position, headingDeg = state.headingDeg, route = state.route?.points ?: state.googleLine,
            follow = follow, interactive = true, recenterKey = recenter, modifier = Modifier.fillMaxSize(),
            onLongPress = { p ->
                follow = false
                nav?.preview(Place("Dropped pin", "%.5f, %.5f".format(Locale.US, p.lat, p.lon), p))
            },
            pin = pending?.place?.location ?: state.googleTrip?.destination?.location,
            stops = (pending?.stops ?: state.googleTrip?.stops ?: state.route?.stops.orEmpty()).map { it.location },
            onCameraIdle = { mapCenter = it },
        )

        BoxWithConstraints(Modifier.fillMaxSize().padding(14.dp)) {
            val wide = maxWidth > maxHeight
            val panelWidth = if (wide) 440.dp else maxWidth
            Column(Modifier.width(panelWidth), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SquareButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back to dash", onClick = onBack)
                    if (!routing) {
                        SearchBox(
                            query, active = typing, locked = locked,
                            onTap = { typing = true; showOffline = false },
                            onClear = { query = ""; nav?.clearSearch() },
                            modifier = Modifier.weight(1f),
                        )
                    } else {
                        state.nav?.let { TurnBanner(it, null, Modifier.weight(1f, fill = false), maxWidth = 300.dp) }
                    }
                }

                if (!routing) {
                    val search = state.search
                    when {
                        pending != null && !typing -> PendingCard(pending, state, onGo = { follow = true })
                        search.results.isNotEmpty() -> Results(search.results, state, maxHeight = if (typing && wide) 190.dp else 320.dp) {
                            typing = false; follow = false
                        }
                        search.loading -> Note("Searching…")
                        search.error != null -> Note(search.error)
                        query.isEmpty() -> Shortcuts(state, onPicked = { typing = false; follow = false })
                    }
                }
                state.routeError?.let { Note(it) }
                if (state.routing) Note(if (state.route?.rerouting == true) "Rerouting…" else "Finding a route…")
                if (routing && state.routeSource == "offline") Note("Offline route")
            }

            // Right-hand controls.
            Column(Modifier.align(Alignment.TopEnd), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // While riding: only the three useful buttons, bigger.
                val size = if (locked) 72.dp else 50.dp
                SquareButton(Icons.Rounded.MyLocation, "Recenter", highlighted = follow, size = size) { follow = true; recenter++ }
                SquareButton(
                    if (state.voiceOn) Icons.AutoMirrored.Rounded.VolumeUp else Icons.AutoMirrored.Rounded.VolumeOff,
                    if (state.voiceOn) "Voice directions on" else "Voice directions off",
                    highlighted = state.voiceOn, size = size,
                ) { nav?.setVoice(!state.voiceOn) }
                if (!locked) SquareButton(
                    when (state.travelMode) {
                        TravelMode.CAR -> Icons.Rounded.DirectionsCar
                        TravelMode.BIKE -> Icons.Rounded.TwoWheeler
                        TravelMode.WALK -> Icons.AutoMirrored.Rounded.DirectionsWalk
                    },
                    "Route for: ${state.travelMode.label}. Tap to change.",
                ) { nav?.setTravelMode(TravelMode.entries[(state.travelMode.ordinal + 1) % TravelMode.entries.size]) }
                if (!locked) SquareButton(Icons.Rounded.DownloadForOffline, "Offline maps", highlighted = showOffline || state.offline.busy) {
                    showOffline = !showOffline; typing = false
                }
                SquareButton(Icons.Rounded.Map, "Open Google Maps", size = size, onClick = openGoogleMaps)
            }

            if (showOffline) {
                OfflinePanel(state.offline, hasGps = state.position != null, mapCenter = mapCenter, onClose = { showOffline = false }, modifier = Modifier.align(Alignment.TopEnd).padding(end = 66.dp))
            }

            if (routing || state.googleTrip != null) {
                RouteBar(
                    state, onStop = { nav?.stopNavigation(); follow = false },
                    onOpenGoogle = { nav?.openGoogleNav() }, modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        }

        if (typing && !routing) {
            GloveKeyboard(
                onKey = { c -> query = (query + c).take(60); nav?.search(query) },
                onBackspace = { query = query.dropLast(1); if (query.isEmpty()) nav?.clearSearch() else nav?.search(query) },
                onSearch = { typing = false; if (query.isNotBlank()) nav?.search(query) },
                onHide = { typing = false },
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
}

/** Looks like a text box; tapping it opens the glove keyboard instead of the system one. */
@Composable
private fun SearchBox(query: String, active: Boolean, locked: Boolean, onTap: () -> Unit, onClear: () -> Unit, modifier: Modifier) {
    Row(
        modifier.height(56.dp).clip(RoundedCornerShape(18.dp)).background(DashColors.Panel)
            .border(if (active) 2.dp else 1.dp, if (active) DashColors.Blue else DashColors.GlassBorder, RoundedCornerShape(18.dp))
            .clickable(enabled = !locked, role = Role.Button, onClickLabel = "Type a place", onClick = onTap).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Icons.Rounded.Search, contentDescription = null, tint = DashColors.TextQuiet)
        Text(
            if (query.isEmpty()) (if (locked) "Stop to search" else "Where to?") else (if (query.length > 26) "…" + query.takeLast(25) else query) + if (active) "|" else "",
            style = if (query.isEmpty()) dashText(19.sp, FontWeight.Medium, DashColors.TextFaint) else dashText(19.sp),
            maxLines = 1, overflow = TextOverflow.Clip, modifier = Modifier.weight(1f),
        )
        if (query.isNotEmpty()) {
            Icon(
                Icons.Rounded.Close, contentDescription = "Clear search", tint = DashColors.TextQuiet,
                modifier = Modifier.size(44.dp).clip(RoundedCornerShape(22.dp)).clickable(onClick = onClear).padding(9.dp),
            )
        }
    }
}

@Composable
private fun Results(results: List<Place>, state: DashState, maxHeight: Dp, onPicked: () -> Unit) {
    val nav = DashRepository.nav
    LazyColumn(
        Modifier.heightIn(max = maxHeight).clip(RoundedCornerShape(18.dp)).background(DashColors.Panel)
            .border(1.dp, DashColors.GlassBorder, RoundedCornerShape(18.dp)),
    ) {
        items(results) { place -> PlaceRow(place, state.position, onTap = { onPicked(); nav?.preview(place) }) }
    }
}

/** Home and recent places, shown before anything is typed. */
@Composable
private fun Shortcuts(state: DashState, onPicked: () -> Unit) {
    val nav = DashRepository.nav
    state.home?.let { HomeRow(it) }
    if (state.recents.isNotEmpty()) {
        LazyColumn(
            Modifier.heightIn(max = 260.dp).clip(RoundedCornerShape(18.dp)).background(DashColors.Panel)
                .border(1.dp, DashColors.GlassBorder, RoundedCornerShape(18.dp)),
        ) {
            items(state.recents) { place ->
                PlaceRow(place, state.position, icon = Icons.Rounded.History, onTap = { onPicked(); nav?.preview(place) })
            }
        }
    } else if (state.home == null) {
        Note("Tap the box to search, or long-press the map to drop a pin.")
    }
}

@Composable
private fun PlaceRow(place: Place, here: LatLon?, icon: ImageVector? = null, onTap: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onTap).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (icon != null) Icon(icon, contentDescription = null, tint = DashColors.TextQuiet)
        Column(Modifier.weight(1f)) {
            Text(place.name, style = dashText(18.sp, FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (place.detail.isNotEmpty()) Text(place.detail, style = dashText(14.sp, FontWeight.Medium, DashColors.TextQuiet), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        here?.let { Text(Geo.formatDistance(Geo.distance(it, place.location)), style = numberText(18.sp, DashColors.Accent)) }
    }
}

/** The place being previewed: Go, Set Home, Cancel, and the countdown for a shortcut-sent place. */
@Composable
private fun PendingCard(pending: PendingPlace, state: DashState, onGo: () -> Unit) {
    val nav = DashRepository.nav
    val place = pending.place
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    if (pending.autoStartAtMs != null) LaunchedEffect(pending) {
        while (true) { now = System.currentTimeMillis(); delay(250) }
    }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(DashColors.Panel)
            .border(1.dp, DashColors.GlassBorder, RoundedCornerShape(18.dp)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (pending.stops.isNotEmpty()) {
            // A shared route: show the whole way.
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Route with ${pending.stops.size} stop${if (pending.stops.size > 1) "s" else ""}", style = dashText(15.sp, FontWeight.SemiBold, DashColors.TextQuiet))
                StopLine("From here", DashColors.Blue)
                pending.stops.forEachIndexed { i, s -> StopLine("${i + 1}. ${s.name}", DashColors.Ink) }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(place.name, style = dashText(20.sp, FontWeight.Bold), maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (place.detail.isNotEmpty()) Text(place.detail, style = dashText(14.sp, FontWeight.Medium, DashColors.TextQuiet), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            state.position?.let { Text(Geo.formatDistance(Geo.distance(it, place.location)), style = numberText(22.sp, DashColors.Accent)) }
        }
        pending.autoStartAtMs?.let { at ->
            val left = ((at - now) / 1000).coerceAtLeast(0)
            Text("Starting the route in $left s", style = dashText(16.sp, FontWeight.Bold, DashColors.Accent))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SmallButton("Go", modifier = Modifier.weight(1f)) { onGo(); nav?.navigateTo(place, pending.stops) }
            SmallButton("Set Home", outlined = true) { nav?.setHome(place) }
            SmallButton("Cancel", outlined = true) { nav?.cancelPending() }
        }
    }
}

@Composable
private fun StopLine(text: String, dot: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(10.dp).clip(RoundedCornerShape(5.dp)).background(dot))
        Text(text, style = dashText(16.sp, FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun HomeRow(home: Place) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(DashColors.Panel)
            .border(1.dp, DashColors.GlassBorder, RoundedCornerShape(18.dp)).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Icons.Rounded.Home, contentDescription = null, tint = DashColors.Blue)
        Column(Modifier.weight(1f)) {
            Text("Home", style = dashText(17.sp, FontWeight.Bold))
            Text(home.name, style = dashText(14.sp, FontWeight.Medium, DashColors.TextQuiet), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        SmallButton("Go") { DashRepository.nav?.goHome() }
    }
}

@Composable
private fun RouteBar(state: DashState, onStop: () -> Unit, onOpenGoogle: () -> Unit, modifier: Modifier) {
    val n = state.nav
    val google = state.googleTrip
    val buttonHeight = if (state.rideLock) 68.dp else 56.dp
    Row(
        modifier.fillMaxWidth().height(if (state.rideLock) 84.dp else 72.dp).clip(RoundedCornerShape(18.dp)).background(DashColors.PanelDeep)
            .border(1.dp, DashColors.GlassBorder, RoundedCornerShape(18.dp)).padding(start = 8.dp, end = 18.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        // Buttons on the left: Google Maps' picture-in-picture window sits bottom right.
        Box(
            Modifier.height(buttonHeight).clip(RoundedCornerShape(16.dp))
                .background(Brush.verticalGradient(listOf(DashColors.DeclineHi, DashColors.Decline)))
                .clickable(role = Role.Button, onClick = onStop).padding(horizontal = 22.dp),
            contentAlignment = Alignment.Center,
        ) { Text("Stop", style = dashText(19.sp, FontWeight.Bold)) }
        if (google != null) {
            Box(
                Modifier.height(buttonHeight).clip(RoundedCornerShape(16.dp)).background(DashColors.BlueDeep)
                    .clickable(role = Role.Button, onClick = onOpenGoogle).padding(horizontal = 18.dp),
                contentAlignment = Alignment.Center,
            ) { Text("Google Maps", style = dashText(17.sp, FontWeight.Bold)) }
        }
        Row(verticalAlignment = Alignment.Bottom) {
            Text(state.speedKmh?.toString() ?: "–", style = numberText(44.sp, DashColors.speed(state.overspeed)))
            Text(" km/h", style = dashText(15.sp, color = DashColors.TextQuiet), modifier = Modifier.padding(bottom = 8.dp))
        }
        Column(Modifier.weight(1f)) {
            val next = google?.stops?.firstOrNull() ?: state.route?.stops?.firstOrNull()
            Text(
                if (next != null) "Next stop: ${next.name}" else (google?.destination ?: state.route?.destination)?.name.orEmpty(),
                style = dashText(17.sp, FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                listOfNotNull(n?.remainingDistance, n?.remainingTime, n?.arrival?.let { "arrive $it" }).joinToString(" · ")
                    .ifEmpty { if (google != null) "Navigating in Google Maps" else "" },
                style = dashText(15.sp, FontWeight.Medium, DashColors.TextQuiet),
            )
        }
    }
}

@Composable
private fun Note(text: String) {
    Pill(background = DashColors.Panel) { Text(text, style = dashText(15.sp)) }
}

@Composable
private fun SquareButton(icon: ImageVector, description: String, highlighted: Boolean = false, size: Dp = 50.dp, onClick: () -> Unit) {
    Box(
        Modifier.size(size).clip(RoundedCornerShape(14.dp))
            .background(if (highlighted) DashColors.BlueDeep else DashColors.Panel)
            .border(1.dp, DashColors.GlassBorder, RoundedCornerShape(16.dp))
            .clickable(role = Role.Button, onClickLabel = description, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = description, tint = if (highlighted) Color.White else DashColors.Text, modifier = Modifier.size(size * 0.52f)) }
}

@Composable
private fun SmallButton(label: String, outlined: Boolean = false, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.height(52.dp).clip(RoundedCornerShape(14.dp))
            .background(if (outlined) Color.Transparent else DashColors.Blue)
            .border(1.dp, if (outlined) DashColors.Ink.copy(alpha = 0.3f) else Color.Transparent, RoundedCornerShape(14.dp))
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, style = dashText(16.sp, FontWeight.Bold)) }
}
