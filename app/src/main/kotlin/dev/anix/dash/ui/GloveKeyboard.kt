package dev.anix.dash.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.KeyboardHide
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.anix.dash.ui.components.dashText
import dev.anix.dash.ui.theme.DashColors

/**
 * The dash's own keyboard: big keys you can hit with gloves, a buzz on every press, and
 * no system keyboard taking over the screen. Letters only plus digits, which is all a
 * place search needs.
 */
@Composable
fun GloveKeyboard(
    onKey: (Char) -> Unit,
    onBackspace: () -> Unit,
    onSearch: () -> Unit,
    onHide: () -> Unit,
    modifier: Modifier = Modifier,
    keyHeight: Dp = 54.dp,
) {
    val haptic = LocalHapticFeedback.current
    fun tap(block: () -> Unit) = { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); block() }
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
            .background(DashColors.PanelDeep).border(1.dp, DashColors.GlassBorder, RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        for ((i, row) in ROWS.withIndex()) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (i == 2) Spacer(Modifier.weight(0.5f))
                for (c in row) Key(c.uppercase(), keyHeight, onClick = tap { onKey(c) })
                if (i == 2) Spacer(Modifier.weight(0.5f))
                if (i == 3) IconKey(Icons.AutoMirrored.Rounded.Backspace, "Delete", keyHeight, weight = 1.5f, onClick = tap(onBackspace))
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            IconKey(Icons.Rounded.KeyboardHide, "Hide keyboard", keyHeight, weight = 1.5f, onClick = tap(onHide))
            Key(",", keyHeight, onClick = tap { onKey(',') })
            Key("space", keyHeight, weight = 5f, small = true, onClick = tap { onKey(' ') })
            Key("-", keyHeight, onClick = tap { onKey('-') })
            IconKey(Icons.Rounded.Search, "Search", keyHeight, weight = 2f, accent = true, onClick = tap(onSearch))
        }
    }
}

@Composable
private fun RowScope.Key(label: String, height: Dp, weight: Float = 1f, small: Boolean = false, onClick: () -> Unit) {
    KeyBox(height, weight, accent = false, description = label, onClick = onClick) {
        Text(label, style = dashText(if (small) 17.sp else 24.sp, FontWeight.SemiBold, if (small) DashColors.TextQuiet else DashColors.Text))
    }
}

@Composable
private fun RowScope.IconKey(icon: ImageVector, description: String, height: Dp, weight: Float, accent: Boolean = false, onClick: () -> Unit) {
    KeyBox(height, weight, accent, description, onClick) {
        Icon(icon, contentDescription = description, tint = if (accent) Color.White else DashColors.Text, modifier = Modifier.size(26.dp))
    }
}

@Composable
private fun RowScope.KeyBox(height: Dp, weight: Float, accent: Boolean, description: String, onClick: () -> Unit, content: @Composable () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val bg = when {
        pressed -> DashColors.Blue
        accent -> DashColors.BlueDeep
        else -> DashColors.Ink.copy(alpha = 0.10f)
    }
    Box(
        Modifier.weight(weight).height(height).clip(RoundedCornerShape(12.dp)).background(bg)
            .clickable(interactionSource = source, indication = null, role = Role.Button, onClickLabel = description, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { content() }
}

private val ROWS = listOf("1234567890", "qwertyuiop", "asdfghjkl", "zxcvbnm")
