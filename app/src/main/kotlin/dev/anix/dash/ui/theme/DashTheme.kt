package dev.anix.dash.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import dev.anix.dash.R

/** Colours from the canvas design: navy ground, frosted glass, one amber accent, red and green for calls. */
object DashColors {
    val Ground0 = Color(0xFF05070C)
    val Ground1 = Color(0xFF070B16)
    val Ground2 = Color(0xFF0A1430)
    val Wave = Color(0xFF3D8BFF)
    val WaveDeep = Color(0xFF0A2A8A)

    val Text = Color(0xFFF4F6F8)
    val TextQuiet = Color(0xFFC3CBD8)
    val TextFaint = Color(0xFFA9B3C2)

    val Glass = Color.White.copy(alpha = 0.06f)
    val GlassStrong = Color.White.copy(alpha = 0.10f)
    val GlassBorder = Color.White.copy(alpha = 0.12f)
    val Scrim = Color(0xD9040810)

    val Accent = Color(0xFFFFB020)   // speed and live values
    val Blue = Color(0xFF3D8BFF)
    val BlueDeep = Color(0xFF1F5FE0)
    val NavGreen = Color(0xEB107A4A) // turn banner
    val Map = Color(0xFF141D2B)
    val MapRoad = Color(0xFF24324A)

    val AcceptHi = Color(0xFF7CF5C0)
    val Accept = Color(0xFF1FB874)
    val AcceptInk = Color(0xFF03170D)
    val AcceptGlow = Color(0xFF5BE3A6)
    val DeclineHi = Color(0xFFFF6B70)
    val Decline = Color(0xFFC62A30)

    val ArtA = Color(0xFFFF9A3D)
    val ArtB = Color(0xFF7A3DFF)
}

object DashFonts {
    val Barlow = FontFamily(
        Font(R.font.barlow_medium, FontWeight.Medium),
        Font(R.font.barlow_semibold, FontWeight.SemiBold),
        Font(R.font.barlow_bold, FontWeight.Bold),
    )
    val Condensed = FontFamily(Font(R.font.barlow_condensed_bold, FontWeight.Bold))
}
