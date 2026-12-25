package dev.anix.dash.ui

import dev.anix.dash.service.HolderReminder
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.anix.dash.settings.AppSettings
import dev.anix.dash.state.DashRepository
import dev.anix.dash.state.DashState
import dev.anix.dash.state.LinkStatus
import dev.anix.dash.state.TravelMode
import dev.anix.dash.state.NavApp
import dev.anix.dash.ui.components.GlassCard
import dev.anix.dash.ui.components.dashText
import dev.anix.dash.ui.theme.DashColors

class SetupStep(val title: String, val detail: String, val done: Boolean, val action: String?, val onClick: () -> Unit)

/** First-run checklist plus the Bluetooth log, for setting up and for testing at the roadside. */
@Composable
fun SetupScreen(state: DashState, steps: List<SetupStep>, onBluetoothSettings: () -> Unit, onClose: (() -> Unit)?) {
    Row(Modifier.fillMaxSize().padding(20.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Settings", style = dashText(28.sp, FontWeight.Bold), modifier = Modifier.weight(1f))
                if (onClose != null) Button("Back to dash", onClose)
            }
            DisplayCard(state)
            Text("Setup", style = dashText(20.sp, FontWeight.Bold), modifier = Modifier.padding(top = 6.dp))
            steps.forEach { StepRow(it) }
            DevicesCard(state, onBluetoothSettings)
        }
        GlassCard(Modifier.weight(0.6f).fillMaxSize()) {
            Column(Modifier.padding(16.dp)) {
                Text("Bluetooth log", style = dashText(18.sp, FontWeight.Bold))
                Spacer(Modifier.height(8.dp))
                LazyColumn(reverseLayout = true) {
                    items(state.log.asReversed()) { line ->
                        Text(line, style = dashText(13.sp, FontWeight.Medium, DashColors.TextQuiet).copy(fontFamily = FontFamily.Monospace))
                    }
                }
            }
        }
    }
}

/** Theme and clock format. */
@Composable
private fun DisplayCard(state: DashState) {
    GlassCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Display and routing", style = dashText(20.sp, FontWeight.Bold))
            Choice("Theme", listOf("Dark", "Light"), if (state.lightTheme) 1 else 0) { AppSettings.setLight(it == 1) }
            Choice("Clock", listOf("12-hour", "24-hour"), if (state.clock24) 1 else 0) { AppSettings.setClock24(it == 1) }
            Choice("Dim after dark", listOf("Off", "On"), if (state.dimAtNight) 1 else 0) { AppSettings.setDimAtNight(it == 1) }
            Choice("Riding mode (hides message text, locks typing)", listOf("Off", "On"), if (state.ridingModeOn) 1 else 0) { AppSettings.setRidingMode(it == 1) }
            Choice("Overspeed alert", listOf("Off", "On"), if (state.overspeedOn) 1 else 0) { AppSettings.setOverspeed(it == 1) }
            if (state.overspeedOn) LimitRow(state.speedLimitKmh)
            Choice("Holder reminder", listOf("Off", "On"), if (state.holderReminderOn) 1 else 0) { AppSettings.setHolderReminder(it == 1) }
            if (state.holderReminderOn) {
                // See the reminder without a ride: switch to Google Maps within 5 s to see it float there.
                val context = LocalContext.current
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button("Test reminder in 5 s") { HolderReminder.test(context) }
                    Text("Open Google Maps meanwhile to see it float there.", style = dashText(15.sp, color = DashColors.TextQuiet))
                }
            }
            Choice("Navigate with", NavApp.entries.map { it.label }, state.navigateWith.ordinal) {
                DashRepository.nav?.setNavApp(NavApp.entries[it])
            }
            if (state.navigateWith == NavApp.GOOGLE) {
                Choice("Dash's own route line (can differ from Google's)", listOf("Hide", "Show"), if (state.showRouteLine) 1 else 0) {
                    AppSettings.setShowRouteLine(it == 1)
                }
            }
            Choice("Route for", TravelMode.entries.map { it.label }, state.travelMode.ordinal) {
                DashRepository.nav?.setTravelMode(TravelMode.entries[it])
            }
        }
    }
}

/** The overspeed limit, in steps of 5 km/h. */
@Composable
private fun LimitRow(limit: Int) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button("– 5") { AppSettings.setSpeedLimit(limit - 5) }
        Text("Alert above $limit km/h", style = dashText(18.sp, FontWeight.Bold), textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
        Button("+ 5") { AppSettings.setSpeedLimit(limit + 5) }
    }
}

@Composable
private fun Choice(label: String, options: List<String>, selected: Int, onPick: (Int) -> Unit) {
    // Label above the options, so three options get the full card width.
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = dashText(16.sp, FontWeight.SemiBold, DashColors.TextQuiet))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEachIndexed { i, o ->
                val on = i == selected
                Box(
                    Modifier.weight(1f).height(50.dp).clip(RoundedCornerShape(14.dp))
                        .background(if (on) DashColors.BlueDeep else DashColors.Ink.copy(alpha = 0.08f))
                        .clickable(role = Role.RadioButton) { onPick(i) },
                    contentAlignment = Alignment.Center,
                ) { Text(o, style = dashText(16.sp, FontWeight.Bold, if (on) Color.White else DashColors.Text), maxLines = 1) }
            }
        }
    }
}

/**
 * Phones already paired with the dash phone, with the one in use marked. A new iPhone
 * can't appear here before pairing: iPhones don't advertise themselves, so the
 * first pairing always starts from the iPhone's Settings › Bluetooth.
 */
@Composable
private fun DevicesCard(state: DashState, onBluetoothSettings: () -> Unit) {
    val actions = DashRepository.actions
    GlassCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Phone connection", style = dashText(18.sp, FontWeight.Bold))
            Text(
                "Status: ${state.link.label()}${state.phoneName?.let { " · $it" } ?: ""}" +
                    (state.phoneBattery?.let { " · battery $it%" } ?: "") +
                    if (state.advertising) " · visible to phones" else "",
                style = dashText(15.sp),
            )
            Text("Recent phones", style = dashText(15.sp, FontWeight.Bold, DashColors.TextQuiet))
            PhoneList(state)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button("Reconnect") { actions?.reconnect() }
                Button("Forget") { actions?.forget() }
                Button("Bluetooth settings", onBluetoothSettings)
            }
            Text(
                "New phone: keep this screen open, then on the phone go to Settings › Bluetooth, " +
                    "tap this phone under Other Devices, confirm the code on both phones and allow " +
                    "\"Share System Notifications\". To unpair completely, use Bluetooth settings on both phones.",
                style = dashText(14.sp, FontWeight.Medium, DashColors.TextQuiet),
            )
        }
    }
}

private fun LinkStatus.label() = when (this) {
    LinkStatus.BLUETOOTH_OFF -> "Bluetooth is off"
    LinkStatus.WAITING_FOR_PHONE -> "Waiting for the phone"
    LinkStatus.CONNECTING -> "Connecting"
    LinkStatus.PAIRING -> "Pairing"
    LinkStatus.CONNECTED -> "Connected"
}

@Composable
private fun StepRow(step: SetupStep) {
    GlassCard(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(14.dp).heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(
                if (step.done) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, contentDescription = null,
                tint = if (step.done) DashColors.AcceptGlow else DashColors.TextFaint, modifier = Modifier.size(28.dp),
            )
            Column(Modifier.weight(1f)) {
                Text(step.title, style = dashText(17.sp, FontWeight.Bold))
                Text(step.detail, style = dashText(14.sp, FontWeight.Medium, DashColors.TextQuiet))
            }
            if (step.action != null) Button(step.action, step.onClick)
        }
    }
}

@Composable
private fun Button(label: String, onClick: () -> Unit) {
    Box(
        Modifier.heightIn(min = 56.dp).clip(RoundedCornerShape(16.dp)).background(DashColors.Ink.copy(alpha = 0.10f))
            .border(1.dp, DashColors.Ink.copy(alpha = 0.18f), RoundedCornerShape(16.dp))
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, style = dashText(16.sp, FontWeight.Bold)) }
}
