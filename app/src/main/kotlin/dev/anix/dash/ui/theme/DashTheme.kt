package dev.anix.dash.ui.theme

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import dev.anix.dash.R

/**
 * Colours from the canvas design: navy ground, frosted glass, one amber accent, red and
 * green for calls. [light] switches the ground, text and glass to a light theme for
 * bright sun; accents stay the same. Reading a colour in a composable follows the switch.
 */
object DashColors {
    var light by mutableStateOf(false)

    private fun pick(dark: Color, day: Color) = if (light) day else dark

    val Ground0 get() = pick(Color(0xFF05070C), Color(0xFFEEF2F8))
    val Ground1 get() = pick(Color(0xFF070B16), Color(0xFFE4EAF3))
    val Ground2 get() = pick(Color(0xFF0A1430), Color(0xFFD3DEEF))
    val Wave = Color(0xFF3D8BFF)
    val WaveDeep get() = pick(Color(0xFF0A2A8A), Color(0xFF6FA2F5))

    val Text get() = pick(Color(0xFFF4F6F8), Color(0xFF0B1220))
    val TextQuiet get() = pick(Color(0xFFC3CBD8), Color(0xFF34405A))
    val TextFaint get() = pick(Color(0xFFA9B3C2), Color(0xFF55617A))

    /** White on the dark theme, near-black on the light one: tints, hairlines, glass. */
    val Ink get() = pick(Color.White, Color(0xFF0B1220))
    val Glass get() = Ink.copy(alpha = if (light) 0.05f else 0.06f)
    val GlassStrong get() = Ink.copy(alpha = if (light) 0.08f else 0.10f)
    val GlassBorder get() = Ink.copy(alpha = if (light) 0.14f else 0.12f)
    val Scrim get() = pick(Color(0xD9040810), Color(0xD9E8EEF6))
    /** Solid-ish panels floating over the map. */
    val Panel get() = pick(Color(0xE6101622), Color(0xF2FFFFFF))
    val PanelDeep get() = pick(Color(0xF0080C14), Color(0xF7F7F9FC))
    val PanelHi get() = pick(Color(0xF21A2233), Color(0xFAFFFFFF))
    val PanelLo get() = pick(Color(0xF20E1320), Color(0xF7EEF2F8))

    val Accent get() = pick(Color(0xFFFFB020), Color(0xFFC77A00))   // speed and live values
    /** The speed itself: amber, or red while over the rider's limit. */
    fun speed(over: Boolean) = if (over) pick(Color(0xFFFF6B5A), Color(0xFFC62A30)) else Accent
    val Blue = Color(0xFF3D8BFF)
    val BlueDeep = Color(0xFF1F5FE0)
    val NavGreen = Color(0xEB107A4A) // turn banner
    val Map get() = pick(Color(0xFF141D2B), Color(0xFFE6E9EE))
    val MapRoad get() = pick(Color(0xFF24324A), Color(0xFFFFFFFF))

    val AcceptHi = Color(0xFF7CF5C0)
    val Accept = Color(0xFF1FB874)
    val AcceptInk = Color(0xFF03170D)
    val AcceptGlow get() = pick(Color(0xFF5BE3A6), Color(0xFF0E8A55))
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
