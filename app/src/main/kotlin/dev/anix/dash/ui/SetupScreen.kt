package dev.anix.dash.ui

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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.anix.dash.state.DashState
import dev.anix.dash.state.LinkStatus
import dev.anix.dash.ui.components.GlassCard
import dev.anix.dash.ui.components.dashText
import dev.anix.dash.ui.theme.DashColors

class SetupStep(val title: String, val detail: String, val done: Boolean, val action: String?, val onClick: () -> Unit)

/** First-run checklist plus the Bluetooth log, for setting up and for testing at the roadside. */
@Composable
fun SetupScreen(state: DashState, steps: List<SetupStep>, onForget: () -> Unit, onClose: (() -> Unit)?) {
    Row(Modifier.fillMaxSize().padding(20.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Set up Redmi Dash", style = dashText(28.sp, FontWeight.Bold), modifier = Modifier.weight(1f))
                if (onClose != null) Button("Back to dash", onClose)
            }
            steps.forEach { StepRow(it) }
            GlassCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Pair your iPhone", style = dashText(18.sp, FontWeight.Bold))
                    Text(
                        "1. Keep this screen open near the iPhone.\n" +
                            "2. On the iPhone: Settings › Bluetooth › tap this phone under Other Devices.\n" +
                            "3. Confirm the code on both phones.\n" +
                            "4. Allow \"Share System Notifications\" when iOS asks.",
                        style = dashText(15.sp, FontWeight.Medium, DashColors.TextQuiet),
                    )
                    Text("Status: ${state.link.label()}${state.iphoneName?.let { " · $it" } ?: ""}", style = dashText(15.sp))
                    if (state.link != LinkStatus.WAITING_FOR_IPHONE) Button("Forget this iPhone", onForget)
                }
            }
        }
        GlassCard(Modifier.weight(1f).fillMaxSize()) {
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

private fun LinkStatus.label() = when (this) {
    LinkStatus.BLUETOOTH_OFF -> "Bluetooth is off"
    LinkStatus.WAITING_FOR_IPHONE -> "Waiting for the iPhone"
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
        Modifier.heightIn(min = 56.dp).clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha = 0.10f))
            .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(16.dp))
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, style = dashText(16.sp, FontWeight.Bold)) }
}
