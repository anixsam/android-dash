package dev.anix.dash.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.anix.dash.state.DashRepository
import dev.anix.dash.state.OfflinePhase
import dev.anix.dash.state.OfflineState
import dev.anix.dash.ui.components.ProgressLine
import dev.anix.dash.ui.components.dashText
import dev.anix.dash.ui.theme.DashColors
import java.text.DateFormat
import java.util.Date

private val SIZES = listOf(30 to "City", 80 to "District", 160 to "State")

/** Download, check and delete the offline area (map, routing data, search index). */
@Composable
fun OfflinePanel(offline: OfflineState, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val nav = DashRepository.nav
    var radius by remember { mutableIntStateOf(offline.area?.radiusKm ?: 80) }
    Column(
        modifier.width(400.dp).clip(RoundedCornerShape(22.dp)).background(DashColors.PanelDeep)
            .border(1.dp, DashColors.GlassBorder, RoundedCornerShape(22.dp)).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Offline maps", style = dashText(24.sp, FontWeight.Bold), modifier = Modifier.weight(1f))
            PanelButton("Close", outlined = true, onClick = onClose)
        }
        val area = offline.area
        Text(
            if (area == null) "Nothing downloaded yet. Pick an area around where you are now. Map, routing and search then work without data."
            else "${area.radiusKm} km around ${"%.3f, %.3f".format(area.center.lat, area.center.lon)} · " +
                "${area.bytes / 1_000_000} MB · ${area.places} places · " +
                DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(area.downloadedAtMs)),
            style = dashText(15.sp, FontWeight.Medium, DashColors.TextQuiet),
        )

        if (offline.busy) {
            val step = when (offline.phase) {
                OfflinePhase.MAP -> "1 of 3 · Map"
                OfflinePhase.ROUTING -> "2 of 3 · Road data"
                else -> "3 of 3 · Search index"
            }
            Text(step, style = dashText(17.sp, FontWeight.Bold))
            ProgressLine(offline.progress, Modifier.fillMaxWidth().height(6.dp), color = DashColors.Blue)
            offline.message?.let { Text(it, style = dashText(14.sp, FontWeight.Medium, DashColors.TextQuiet)) }
            PanelButton("Stop download", outlined = true) { nav?.cancelOfflineDownload() }
        } else {
            Text("Area around you", style = dashText(16.sp, FontWeight.Bold))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((km, label) in SIZES) {
                    val on = km == radius
                    Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(14.dp))
                            .background(if (on) DashColors.BlueDeep else DashColors.Ink.copy(alpha = 0.08f))
                            .clickable(role = Role.RadioButton) { radius = km }.padding(vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(label, style = dashText(16.sp, FontWeight.Bold))
                        Text("$km km", style = dashText(14.sp, FontWeight.Medium, DashColors.TextQuiet))
                    }
                }
            }
            Text(
                "Use Wi-Fi. A district is roughly 150–400 MB, a state can be over 1 GB, mostly road data for routing.",
                style = dashText(14.sp, FontWeight.Medium, DashColors.TextFaint),
            )
            offline.message?.let { Text(it, style = dashText(15.sp, FontWeight.Medium, if (offline.phase == OfflinePhase.FAILED) DashColors.DeclineHi else DashColors.TextQuiet)) }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PanelButton(if (area == null) "Download" else "Download again", modifier = Modifier.weight(1f)) { nav?.downloadOffline(radius) }
                if (area != null) PanelButton("Delete", outlined = true) { nav?.deleteOffline() }
            }
        }
    }
}

@Composable
private fun PanelButton(label: String, outlined: Boolean = false, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.height(50.dp).clip(RoundedCornerShape(14.dp))
            .background(if (outlined) Color.Transparent else DashColors.Blue)
            .border(1.dp, if (outlined) DashColors.Ink.copy(alpha = 0.3f) else Color.Transparent, RoundedCornerShape(14.dp))
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, style = dashText(16.sp, FontWeight.Bold)) }
}
