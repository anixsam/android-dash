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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.anix.dash.protocol.Place
import dev.anix.dash.state.DashRepository
import dev.anix.dash.state.DashState
import dev.anix.dash.ui.components.Pill
import dev.anix.dash.ui.components.dashText
import dev.anix.dash.ui.components.numberText
import dev.anix.dash.ui.map.DashMap
import dev.anix.dash.ui.theme.DashColors

/**
 * The standalone map: search a place, preview the route, start in-app
 * turn-by-turn, set Home. Meant to be used while stopped; once riding, the
 * dash's map card shows the same route and banner.
 */
@Composable
fun MapScreen(state: DashState, onBack: () -> Unit, openGoogleMaps: () -> Unit) {
    val nav = DashRepository.nav
    val focus = LocalFocusManager.current
    var query by remember { mutableStateOf(state.search.query) }
    var follow by remember { mutableStateOf(state.route != null) }
    var recenter by remember { mutableIntStateOf(0) }
    val routing = state.route != null

    Box(Modifier.fillMaxSize().background(DashColors.Map)) {
        DashMap(
            position = state.position, headingDeg = state.headingDeg, route = state.route?.points,
            follow = follow, interactive = true, recenterKey = recenter, modifier = Modifier.fillMaxSize(),
            onLongPress = { p -> nav?.navigateTo(Place("Dropped pin", "%.5f, %.5f".format(p.lat, p.lon), p)) },
        )

        BoxWithConstraints(Modifier.fillMaxSize().padding(14.dp)) {
            val panelWidth = if (maxWidth > maxHeight) 420.dp else maxWidth
            Column(Modifier.width(panelWidth), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SquareButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back to dash", onClick = onBack)
                    if (!routing) {
                        SearchField(
                            query,
                            onChange = { query = it; nav?.search(it) },
                            onClear = { query = ""; nav?.clearSearch(); focus.clearFocus() },
                            onSubmit = { nav?.search(query); focus.clearFocus() },
                            modifier = Modifier.weight(1f),
                        )
                    } else {
                        state.nav?.let { TurnBanner(it, null, Modifier.weight(1f, fill = false), maxWidth = 280.dp) }
                    }
                }

                if (!routing) {
                    val search = state.search
                    when {
                        search.results.isNotEmpty() -> Results(search.results, home = state.home) { focus.clearFocus() }
                        search.loading -> Note("Searching…")
                        search.error != null -> Note(search.error)
                        state.home != null -> HomeRow(state.home)
                        else -> Note("Search a place, or long-press the map to drop a pin.")
                    }
                }
                state.routeError?.let { Note(it) }
                if (state.routing) Note(if (state.route?.rerouting == true) "Rerouting…" else "Finding a route…")
            }

            // Right-hand controls.
            Column(Modifier.align(Alignment.TopEnd), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SquareButton(Icons.Rounded.MyLocation, "Recenter", highlighted = follow) {
                    follow = true; recenter++
                }
                SquareButton(Icons.Rounded.Map, "Open Google Maps", onClick = openGoogleMaps)
            }

            if (routing) {
                RouteBar(state, onStop = { nav?.stopNavigation(); follow = false }, modifier = Modifier.align(Alignment.BottomCenter))
            }
        }
    }
}

@Composable
private fun SearchField(query: String, onChange: (String) -> Unit, onClear: () -> Unit, onSubmit: () -> Unit, modifier: Modifier) {
    Row(
        modifier.height(56.dp).clip(RoundedCornerShape(18.dp)).background(Color(0xE6101622))
            .border(1.dp, DashColors.GlassBorder, RoundedCornerShape(18.dp)).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Icons.Rounded.Search, contentDescription = null, tint = DashColors.TextQuiet)
        Box(Modifier.weight(1f)) {
            if (query.isEmpty()) Text("Where to?", style = dashText(18.sp, FontWeight.Medium, DashColors.TextFaint))
            BasicTextField(
                value = query, onValueChange = onChange, singleLine = true,
                textStyle = dashText(18.sp), cursorBrush = SolidColor(DashColors.Accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (query.isNotEmpty()) {
            Icon(
                Icons.Rounded.Close, contentDescription = "Clear search", tint = DashColors.TextQuiet,
                modifier = Modifier.size(40.dp).clip(RoundedCornerShape(20.dp)).clickable(onClick = onClear).padding(8.dp),
            )
        }
    }
}

@Composable
private fun Results(results: List<Place>, home: Place?, onPicked: () -> Unit) {
    val nav = DashRepository.nav
    LazyColumn(
        Modifier.heightIn(max = 300.dp).clip(RoundedCornerShape(18.dp)).background(Color(0xE6101622))
            .border(1.dp, DashColors.GlassBorder, RoundedCornerShape(18.dp)),
    ) {
        items(results) { place ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(place.name, style = dashText(17.sp, FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (place.detail.isNotEmpty()) Text(place.detail, style = dashText(14.sp, FontWeight.Medium, DashColors.TextQuiet), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                SmallButton("Set Home", outlined = true) { nav?.setHome(place) }
                SmallButton("Go") { onPicked(); nav?.clearSearch(); nav?.navigateTo(place) }
            }
        }
    }
}

@Composable
private fun HomeRow(home: Place) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color(0xE6101622))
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
private fun RouteBar(state: DashState, onStop: () -> Unit, modifier: Modifier) {
    val n = state.nav
    Row(
        modifier.fillMaxWidth().height(72.dp).clip(RoundedCornerShape(18.dp)).background(Color(0xE6080C14))
            .border(1.dp, DashColors.GlassBorder, RoundedCornerShape(18.dp)).padding(start = 18.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(state.speedKmh?.toString() ?: "–", style = numberText(44.sp, DashColors.Accent))
            Text(" km/h", style = dashText(15.sp, color = DashColors.TextQuiet), modifier = Modifier.padding(bottom = 8.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(state.route?.destination?.name.orEmpty(), style = dashText(17.sp, FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(n?.remainingDistance, n?.remainingTime, n?.arrival?.let { "arrive $it" }).joinToString(" · "),
                style = dashText(15.sp, FontWeight.Medium, DashColors.TextQuiet),
            )
        }
        Box(
            Modifier.height(56.dp).clip(RoundedCornerShape(16.dp))
                .background(Brush.verticalGradient(listOf(DashColors.DeclineHi, DashColors.Decline)))
                .clickable(role = Role.Button, onClick = onStop).padding(horizontal = 22.dp),
            contentAlignment = Alignment.Center,
        ) { Text("Stop", style = dashText(19.sp, FontWeight.Bold)) }
    }
}

@Composable
private fun Note(text: String) {
    Pill(background = Color(0xE6101622)) { Text(text, style = dashText(15.sp)) }
}

@Composable
private fun SquareButton(icon: ImageVector, description: String, highlighted: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier.size(56.dp).clip(RoundedCornerShape(16.dp))
            .background(if (highlighted) DashColors.BlueDeep else Color(0xE6101622))
            .border(1.dp, DashColors.GlassBorder, RoundedCornerShape(16.dp))
            .clickable(role = Role.Button, onClickLabel = description, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = description, tint = Color.White, modifier = Modifier.size(26.dp)) }
}

@Composable
private fun SmallButton(label: String, outlined: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier.height(48.dp).clip(RoundedCornerShape(14.dp))
            .background(if (outlined) Color.Transparent else DashColors.Blue)
            .border(1.dp, if (outlined) Color.White.copy(alpha = 0.3f) else Color.Transparent, RoundedCornerShape(14.dp))
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, style = dashText(16.sp, FontWeight.Bold)) }
}
