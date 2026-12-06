package dev.anix.dash.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PhoneIphone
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.anix.dash.state.BondedDevice
import dev.anix.dash.state.DashRepository
import dev.anix.dash.state.DashState
import dev.anix.dash.state.LinkStatus
import dev.anix.dash.ui.components.GlassCard
import dev.anix.dash.ui.components.dashText
import dev.anix.dash.ui.theme.DashColors

/**
 * Phones the dash connected to before, newest first, each with a Connect button.
 * Shared by the quick picker (tap the phone status in the top bar) and Settings.
 */
@Composable
fun PhoneList(state: DashState, modifier: Modifier = Modifier) {
    val actions = DashRepository.actions
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (state.bonded.isEmpty()) {
            Text("No phones yet. Pair one from its Settings › Bluetooth first.", style = dashText(15.sp, FontWeight.Medium, DashColors.TextQuiet))
        }
        state.bonded.forEach { d ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Rounded.PhoneIphone, null, tint = if (d.isLinked) DashColors.AcceptGlow else DashColors.TextQuiet, modifier = Modifier.size(26.dp))
                Column(Modifier.weight(1f)) {
                    Text(d.name, style = dashText(17.sp, FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        phoneDetail(d, state),
                        style = dashText(14.sp, FontWeight.Medium, if (d.isLinked) DashColors.AcceptGlow else DashColors.TextQuiet),
                    )
                }
                when {
                    d.isLinked -> Unit
                    connecting(d, state) -> Text("Connecting…", style = dashText(15.sp, FontWeight.Bold, DashColors.TextQuiet))
                    else -> PanelButton("Connect") { actions?.useDevice(d.address) }
                }
                if (!d.isLinked && !d.paired) PanelButton("Remove") { actions?.forgetRecent(d.address) }
            }
        }
    }
}

private fun connecting(d: BondedDevice, s: DashState) =
    d.isSaved && (s.link == LinkStatus.CONNECTING || s.link == LinkStatus.PAIRING)

private fun phoneDetail(d: BondedDevice, s: DashState): String = when {
    d.isLinked -> "Connected" + (s.phoneBattery?.let { " · battery $it%" } ?: "")
    !d.paired -> "Pairing removed · Connect pairs again"
    d.lastConnectedMs > 0 -> "Last connected ${ago(d.lastConnectedMs)}"
    else -> "Paired"
}

private fun ago(ms: Long): String {
    val min = (System.currentTimeMillis() - ms) / 60_000
    return when {
        min < 1 -> "just now"
        min < 60 -> "$min min ago"
        min < 24 * 60 -> "${min / 60} h ago"
        else -> "${min / (24 * 60)} d ago"
    }
}

/** The quick picker: a card over the dash, closed by tapping outside or the X. */
@Composable
fun PhonesPanel(state: DashState, onClose: () -> Unit, onSettings: () -> Unit) {
    val none = remember { MutableInteractionSource() }
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.65f))
            .clickable(interactionSource = none, indication = null, onClick = onClose),
        contentAlignment = Alignment.Center,
    ) {
        // Solid, not glass: the list must stay readable over a busy map.
        GlassCard(
            Modifier.widthIn(max = 520.dp).fillMaxWidth().padding(20.dp)
                .clickable(interactionSource = none, indication = null) {},
            brush = androidx.compose.ui.graphics.SolidColor(DashColors.PanelDeep),
        ) {
            Column(Modifier.padding(18.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Phones", style = dashText(22.sp, FontWeight.Bold), modifier = Modifier.weight(1f))
                    Icon(
                        Icons.Rounded.Close, "Close", tint = DashColors.Text,
                        modifier = Modifier.size(48.dp).clip(RoundedCornerShape(24.dp)).clickable(onClick = onClose).padding(10.dp),
                    )
                }
                PhoneList(state)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PanelButton("Reconnect") { DashRepository.actions?.reconnect() }
                    PanelButton("Settings", onSettings)
                }
            }
        }
    }
}

@Composable
private fun PanelButton(label: String, onClick: () -> Unit) {
    Box(
        Modifier.heightIn(min = 52.dp).clip(RoundedCornerShape(16.dp)).background(DashColors.Ink.copy(alpha = 0.10f))
            .border(1.dp, DashColors.Ink.copy(alpha = 0.18f), RoundedCornerShape(16.dp))
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, style = dashText(16.sp, FontWeight.Bold)) }
}
