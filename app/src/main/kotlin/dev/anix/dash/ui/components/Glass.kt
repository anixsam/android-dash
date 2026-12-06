package dev.anix.dash.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.anix.dash.ui.theme.DashColors
import dev.anix.dash.ui.theme.DashFonts

val CardShape = RoundedCornerShape(22.dp)

fun dashText(size: TextUnit, weight: FontWeight = FontWeight.SemiBold, color: Color = DashColors.Text) =
    TextStyle(fontFamily = DashFonts.Barlow, fontSize = size, fontWeight = weight, color = color)

fun numberText(size: TextUnit, color: Color = DashColors.Text) =
    TextStyle(fontFamily = DashFonts.Condensed, fontSize = size, fontWeight = FontWeight.Bold, color = color)

/** The navy gradient with the blue wave glow along the bottom. Drawn once; it never changes. */
@Composable
fun WaveBackground(modifier: Modifier = Modifier) {
    Canvas(modifier.fillMaxSize()) {
        drawRect(Brush.verticalGradient(0f to DashColors.Ground0, 0.6f to DashColors.Ground1, 1f to DashColors.Ground2))
        val w = size.width
        val h = size.height
        val top = h - 130.dp.toPx()
        fun y(f: Float) = top + f * 130.dp.toPx()
        val crest = Path().apply {
            moveTo(0f, y(0.85f))
            cubicTo(w * 0.2f, y(0.54f), w * 0.37f, y(1.0f), w * 0.53f, y(0.62f))
            cubicTo(w * 0.7f, y(0.25f), w * 0.85f, y(0.35f), w, y(0.69f))
        }
        val fill = Path().apply {
            addPath(crest); lineTo(w, h); lineTo(0f, h); close()
        }
        drawPath(fill, Brush.verticalGradient(listOf(DashColors.Wave.copy(alpha = 0.35f), DashColors.WaveDeep.copy(alpha = 0.9f)), startY = top, endY = h))
        drawPath(crest, Brush.horizontalGradient(listOf(DashColors.Wave.copy(alpha = 0.2f), Color(0xFF5AA2FF), DashColors.Wave.copy(alpha = 0.3f))), style = Stroke(2.5.dp.toPx()))
        val low = Path().apply {
            moveTo(0f, y(0.94f))
            cubicTo(w * 0.25f, y(0.73f), w * 0.42f, y(0.96f), w * 0.62f, y(0.77f))
            cubicTo(w * 0.8f, y(0.6f), w * 0.9f, y(0.66f), w, y(0.83f))
        }
        drawPath(low, DashColors.Wave.copy(alpha = 0.45f), style = Stroke(1.5.dp.toPx()))
    }
}

/** A frosted card. Over the static background a translucent fill looks the same as blur and costs nothing. */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = CardShape,
    brush: Brush? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier
            .clip(shape)
            .then(if (brush != null) Modifier.background(brush) else Modifier.background(DashColors.Glass))
            .border(1.dp, DashColors.GlassBorder, shape),
        content = content,
    )
}

@Composable
fun Pill(
    modifier: Modifier = Modifier,
    background: Color = DashColors.PanelDeep,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier
            .clip(RoundedCornerShape(50))
            .background(background)
            .border(1.dp, DashColors.Ink.copy(alpha = 0.15f), RoundedCornerShape(50))
            .padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

/** A square glass tile with an icon and a label, sized for gloves. */
@Composable
fun Tile(label: String, icon: ImageVector, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(
        modifier
            .clip(RoundedCornerShape(18.dp))
            .background(DashColors.Glass)
            .border(1.dp, DashColors.GlassBorder, RoundedCornerShape(18.dp))
            .clickable(role = Role.Button, onClickLabel = label, onClick = onClick),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, contentDescription = null, tint = DashColors.Text, modifier = Modifier.size(28.dp))
        Text(label, style = dashText(15.sp), modifier = Modifier.padding(top = 4.dp))
    }
}

@Composable
fun IconTile(
    icon: ImageVector,
    description: String,
    modifier: Modifier = Modifier,
    size: Dp = 56.dp,
    background: Brush = Brush.linearGradient(listOf(DashColors.Ink.copy(alpha = 0.08f), DashColors.Ink.copy(alpha = 0.08f))),
    tint: Color = DashColors.Text,
    onClick: () -> Unit,
) {
    Box(
        modifier
            .size(size)
            .clip(RoundedCornerShape(16.dp))
            .background(background)
            .clickable(role = Role.Button, onClickLabel = description, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = description, tint = tint, modifier = Modifier.size(28.dp))
    }
}

@Composable
fun RoundButton(
    icon: ImageVector,
    description: String,
    modifier: Modifier = Modifier,
    size: Dp = 60.dp,
    filled: Boolean = false,
    onClick: () -> Unit,
) {
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .background(if (filled) (if (DashColors.light) DashColors.Blue else Color.White) else Color.Transparent)
            .clickable(role = Role.Button, onClickLabel = description, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon, contentDescription = description,
            tint = if (filled) Color(0xFF0B1020) else DashColors.Text,
            modifier = Modifier.size(size * 0.5f),
        )
    }
}

/** A thin progress line, 0f..1f. */
@Composable
fun ProgressLine(fraction: Float, modifier: Modifier = Modifier, color: Color = DashColors.Text) {
    Box(modifier.height(4.dp).clip(RoundedCornerShape(2.dp)).background(DashColors.Ink.copy(alpha = 0.2f))) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(fraction.coerceIn(0f, 1f)).background(color))
    }
}

/** Placeholder until a cover lookup exists (v2): AMS sends no artwork. */
@Composable
fun ArtTile(modifier: Modifier = Modifier, size: Dp = 60.dp) {
    Box(
        modifier
            .size(size)
            .clip(RoundedCornerShape(12.dp))
            .background(Brush.linearGradient(listOf(DashColors.ArtA, DashColors.ArtB), start = Offset.Zero, end = Offset.Infinite)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.Rounded.MusicNote, contentDescription = null,
            tint = Color.White, modifier = Modifier.size(size * 0.46f),
        )
    }
}
