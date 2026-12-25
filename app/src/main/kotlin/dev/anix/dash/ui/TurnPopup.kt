package dev.anix.dash.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.anix.dash.protocol.NavInfo
import dev.anix.dash.ui.components.dashText
import dev.anix.dash.ui.components.numberText
import dev.anix.dash.ui.theme.DashColors

/**
 * The floating turn-by-turn card: next turn, its distance, and what's left. Shown over
 * other apps while a route runs and the dash isn't on screen, and over the setup screen.
 */
@Composable
fun TurnPopup(nav: NavInfo, destination: String?, speedKmh: Int?, overspeed: Boolean, modifier: Modifier = Modifier) {
    Column(
        modifier.width(300.dp).clip(RoundedCornerShape(22.dp)).background(DashColors.PanelDeep)
            .border(1.dp, DashColors.Ink.copy(alpha = 0.18f), RoundedCornerShape(22.dp)),
    ) {
        Row(
            Modifier.clip(RoundedCornerShape(22.dp)).background(DashColors.NavGreen).padding(12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(nav.maneuver.icon(), contentDescription = null, tint = Color.White, modifier = Modifier.size(56.dp))
            Column(Modifier.width(200.dp)) {
                nav.distance?.let { Text(it, style = dashText(34.sp, FontWeight.Bold, Color.White)) }
                Text(nav.instruction, style = dashText(18.sp, color = Color.White), maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            speedKmh?.let {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text("$it", style = numberText(28.sp, DashColors.speed(overspeed)))
                    Text(" km/h", style = dashText(13.sp, color = DashColors.TextQuiet), modifier = Modifier.padding(bottom = 4.dp))
                }
            }
            Column(Modifier.weight(1f)) {
                destination?.let { Text(it, style = dashText(15.sp, FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                Text(
                    listOfNotNull(nav.remainingDistance, nav.arrival?.let { "arrive $it" }).joinToString(" · "),
                    style = dashText(14.sp, FontWeight.Medium, DashColors.TextQuiet), maxLines = 1,
                )
            }
        }
    }
}

/** Over Google Maps: speed and a tap target back to the dash (the overlay opens it on tap). */
@Composable
fun BackToDashChip(
    speedKmh: Int?,
    overspeed: Boolean,
    modifier: Modifier = Modifier,
    phoneLinked: Boolean = false,
    phoneBattery: Int? = null,
) {
    Row(
        modifier.clip(RoundedCornerShape(20.dp)).background(if (overspeed) DashColors.Decline else DashColors.PanelDeep)
            .border(1.dp, DashColors.Ink.copy(alpha = 0.18f), RoundedCornerShape(20.dp))
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(speedKmh?.toString() ?: "–", style = numberText(30.sp, if (overspeed) Color.White else DashColors.Accent))
        Text("km/h", style = dashText(14.sp, color = if (overspeed) Color.White else DashColors.TextQuiet))
        // The iPhone: green dot while linked, red when the link is down, plus its battery.
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Box(Modifier.size(10.dp).clip(RoundedCornerShape(5.dp)).background(if (phoneLinked) DashColors.Accept else DashColors.DeclineHi))
            Text(
                if (phoneLinked) phoneBattery?.let { "$it%" } ?: "Phone" else "No phone",
                style = dashText(15.sp, FontWeight.SemiBold, if (overspeed) Color.White else DashColors.Text),
            )
        }
        Text("Dash ›", style = dashText(17.sp, FontWeight.Bold, if (overspeed) Color.White else DashColors.Text))
    }
}
