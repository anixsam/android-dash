package dev.anix.dash.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.anix.dash.state.DashRepository
import dev.anix.dash.ui.components.dashText
import dev.anix.dash.ui.theme.DashColors

/**
 * "Take the dash phone" card at the end of a ride: full screen on the dash, or with
 * [floating] just the card, for the window over Google Maps and other apps.
 */
@Composable
fun ReminderCard(text: String, floating: Boolean = false) {
    val none = remember { MutableInteractionSource() }
    val dismiss = { DashRepository.update { it.copy(holderReminder = null) } }
    Box(
        if (floating) Modifier else Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f))
            .clickable(interactionSource = none, indication = null) {},
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(24.dp).clip(RoundedCornerShape(26.dp))
                .background(DashColors.PanelDeep).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Icon(Icons.Rounded.PhoneAndroid, null, tint = DashColors.Accent, modifier = Modifier.size(56.dp))
            Text("Take the dash phone", style = dashText(28.sp, FontWeight.Bold))
            Text(text, style = dashText(19.sp, FontWeight.Medium, DashColors.TextQuiet), textAlign = TextAlign.Center)
            Box(
                Modifier.fillMaxWidth().height(64.dp).clip(RoundedCornerShape(18.dp)).background(DashColors.Blue)
                    .clickable(role = Role.Button, onClick = dismiss),
                contentAlignment = Alignment.Center,
            ) { Text("Got it", style = dashText(22.sp, FontWeight.Bold)) }
        }
    }
}
