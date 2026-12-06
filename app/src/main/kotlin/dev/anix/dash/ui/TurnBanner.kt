package dev.anix.dash.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.NearMe
import androidx.compose.material.icons.rounded.RoundaboutRight
import androidx.compose.material.icons.rounded.Straight
import androidx.compose.material.icons.rounded.TurnLeft
import androidx.compose.material.icons.rounded.TurnRight
import androidx.compose.material.icons.rounded.TurnSharpLeft
import androidx.compose.material.icons.rounded.TurnSharpRight
import androidx.compose.material.icons.rounded.TurnSlightLeft
import androidx.compose.material.icons.rounded.TurnSlightRight
import androidx.compose.material.icons.rounded.UTurnLeft
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.anix.dash.protocol.Maneuver
import dev.anix.dash.protocol.NavInfo
import dev.anix.dash.ui.components.dashText
import dev.anix.dash.ui.theme.DashColors

fun Maneuver?.icon(): ImageVector = when (this) {
    Maneuver.DEPART -> Icons.Rounded.NearMe
    Maneuver.STRAIGHT, null -> Icons.Rounded.Straight
    Maneuver.SLIGHT_LEFT -> Icons.Rounded.TurnSlightLeft
    Maneuver.LEFT -> Icons.Rounded.TurnLeft
    Maneuver.SHARP_LEFT -> Icons.Rounded.TurnSharpLeft
    Maneuver.SLIGHT_RIGHT -> Icons.Rounded.TurnSlightRight
    Maneuver.RIGHT -> Icons.Rounded.TurnRight
    Maneuver.SHARP_RIGHT -> Icons.Rounded.TurnSharpRight
    Maneuver.UTURN -> Icons.Rounded.UTurnLeft
    Maneuver.ROUNDABOUT -> Icons.Rounded.RoundaboutRight
    Maneuver.ARRIVE -> Icons.Rounded.Flag
}

/** The green next-turn banner, shared by the dash's map card and the map screen. */
@Composable
fun TurnBanner(
    nav: NavInfo,
    mapsIcon: Bitmap?,
    modifier: Modifier = Modifier,
    iconSize: Dp = 44.dp,
    distanceSize: TextUnit = 30.sp,
    maxWidth: Dp = 240.dp,
) {
    Row(
        modifier.clip(RoundedCornerShape(16.dp)).background(DashColors.NavGreen)
            .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(16.dp))
            .padding(start = 12.dp, end = 18.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (nav.maneuver == null && mapsIcon != null) {
            Image(mapsIcon.asImageBitmap(), contentDescription = null, colorFilter = ColorFilter.tint(Color.White), modifier = Modifier.size(iconSize))
        } else {
            Icon(nav.maneuver.icon(), contentDescription = null, tint = Color.White, modifier = Modifier.size(iconSize))
        }
        Column(Modifier.widthIn(max = maxWidth)) {
            nav.distance?.let { Text(it, style = dashText(distanceSize, FontWeight.Bold, Color.White)) }
            Text(nav.instruction, style = dashText(18.sp, color = Color.White), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
