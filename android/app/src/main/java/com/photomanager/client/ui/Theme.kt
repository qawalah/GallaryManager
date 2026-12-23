package com.photomanager.client.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.photomanager.client.R

/*
 * The light table (android/DESIGN.md): photos lie on it as slides, a month is a
 * strip of film, a group of tools is a box of film, and a red grease pencil
 * marks what you picked. By day the room is lit; by night it is a darkroom.
 *
 * Not dynamic colour: the marks here ARE colours (red, yellow, green, blue,
 * purple), and a theme that recolours the interface around them makes "the
 * blue one" ambiguous.
 */

private val Day = lightColorScheme(
    // The one filled key on a screen is printed in ink. The pencil is kept for marks.
    primary = Color(0xFF1C1D1B),
    onPrimary = Color(0xFFF7F7F4),
    primaryContainer = Color(0xFFD9D9D4),
    onPrimaryContainer = Color(0xFF1C1D1B),
    secondary = Color(0xFF55574F),
    onSecondary = Color(0xFFF7F7F4),
    secondaryContainer = Color(0xFFD9D9D4),
    onSecondaryContainer = Color(0xFF1C1D1B),
    background = Color(0xFFE7E7E3),
    onBackground = Color(0xFF1C1D1B),
    surface = Color(0xFFF7F7F4),
    onSurface = Color(0xFF1C1D1B),
    surfaceVariant = Color(0xFFDCDCD7),
    onSurfaceVariant = Color(0xFF55574F),
    outline = Color(0xFF7C7E76),
    outlineVariant = Color(0xFFCBCCC6),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF7F7F4),
    surfaceContainer = Color(0xFFF7F7F4),
    surfaceContainerHigh = Color(0xFFF7F7F4),
    surfaceContainerHighest = Color(0xFFDCDCD7),
    inverseSurface = Color(0xFF1C1D1B),
    inverseOnSurface = Color(0xFFF1F1ED),
    inversePrimary = Color(0xFFFF8A5F),
    error = Color(0xFFB0123B),
    surfaceTint = Color(0xFFF7F7F4),
)

private val Night = darkColorScheme(
    primary = Color(0xFFEDECE7),
    onPrimary = Color(0xFF161715),
    primaryContainer = Color(0xFF383A35),
    onPrimaryContainer = Color(0xFFEDECE7),
    secondary = Color(0xFFA9ABA2),
    onSecondary = Color(0xFF161715),
    secondaryContainer = Color(0xFF383A35),
    onSecondaryContainer = Color(0xFFEDECE7),
    background = Color(0xFF121312),
    onBackground = Color(0xFFEDECE7),
    surface = Color(0xFF1E1F1D),
    onSurface = Color(0xFFEDECE7),
    surfaceVariant = Color(0xFF2C2D2A),
    onSurfaceVariant = Color(0xFFA9ABA2),
    outline = Color(0xFF7D8077),
    outlineVariant = Color(0xFF373934),
    surfaceContainerLowest = Color(0xFF0C0D0C),
    surfaceContainerLow = Color(0xFF1E1F1D),
    surfaceContainer = Color(0xFF242522),
    surfaceContainerHigh = Color(0xFF242522),
    surfaceContainerHighest = Color(0xFF2C2D2A),
    inverseSurface = Color(0xFFEDECE7),
    inverseOnSurface = Color(0xFF1C1D1B),
    inversePrimary = Color(0xFFB93A0C),
    error = Color(0xFFFF7D93),
    surfaceTint = Color(0xFF1E1F1D),
)

/** What the light table needs beyond Material's own roles. */
@Immutable
data class Table(
    /** The grease pencil: what you picked, where you are, what is live. Nothing else is this colour. */
    val pencil: Color,
    /** The card a slide sits in, its edge, and what is printed on it. */
    val mount: Color, val mountEdge: Color, val print: Color,
    /** Film: the strip, a frame not exposed yet, and the lettering along its edge. */
    val film: Color, val blank: Color, val edgePrint: Color,
    private val boxes: Map<String, Color>,
) {
    /** The film box a group of tools comes in. The tones are the server's own (`tone` in `/api/tasks`). */
    fun box(tone: String): Color = boxes[tone] ?: boxes.getValue("grey")
    /** Ink that reads on that box. */
    fun onBox(tone: String): Color =
        if (box(tone).luminance() > 0.35f) Color(0xFF1C1D1B) else Color(0xFFFAFAF7)
}

private val DayTable = Table(
    pencil = Color(0xFFD23F0E),
    mount = Color(0xFFFFFFFF), mountEdge = Color(0xFFCBCCC6), print = Color(0xFF55574F),
    film = Color(0xFF181917), blank = Color(0xFF3D3F3A), edgePrint = Color(0xFFF6B73C),
    boxes = mapOf("blue" to Color(0xFF2450D6), "teal" to Color(0xFF0D7656), "orange" to Color(0xFFF2B134),
                  "purple" to Color(0xFF6A42C9), "grey" to Color(0xFF5C5E57), "paper" to Color(0xFFFFFFFF)),
)

private val NightTable = Table(
    pencil = Color(0xFFFF6B3A),
    mount = Color(0xFF30322E), mountEdge = Color(0xFF444640), print = Color(0xFFB4B6AD),
    film = Color(0xFF2B2D29), blank = Color(0xFF474A43), edgePrint = Color(0xFFF6B73C),
    boxes = mapOf("blue" to Color(0xFF2747B4), "teal" to Color(0xFF0E614A), "orange" to Color(0xFFDDA02B),
                  "purple" to Color(0xFF5938AB), "grey" to Color(0xFF4A4C46), "paper" to Color(0xFF30322E)),
)

val LocalTable = staticCompositionLocalOf { DayTable }

/** Lightroom's five, as Lightroom draws them. The photo's data, so the same by day and by night. */
val MarkColours = listOf(
    "red" to Color(0xFFE5484D),
    "yellow" to Color(0xFFF5C518),
    "green" to Color(0xFF30A46C),
    "blue" to Color(0xFF3E63DD),
    "purple" to Color(0xFF8E4EC6),
)
val StarColour = Color(0xFFFFC53D)

/** One variable face does everything, the same one the web page is set in: weight and width make the difference. */
@OptIn(ExperimentalTextApi::class)
private fun archivo(width: Float, vararg weights: Int) = FontFamily(weights.map { w ->
    Font(R.font.archivo, FontWeight(w), variationSettings = FontVariation.Settings(
        FontVariation.weight(w), FontVariation.width(width)))
})
private val Text = archivo(100f, 400, 500, 600, 700)
private val Wide = archivo(114f, 700, 800)
private val Light = archivo(96f, 300)

private fun set(family: FontFamily, weight: Int, size: Int, line: Int, tight: Double = 0.0) = TextStyle(
    fontFamily = family, fontWeight = FontWeight(weight), fontSize = size.sp, lineHeight = line.sp,
    letterSpacing = tight.sp, fontFeatureSettings = "tnum")

/** Figures are large and light; titles are heavy and a little wide; what is read is plain. */
private val Type = Typography(
    displayLarge = set(Light, 300, 60, 62, -1.2), displayMedium = set(Light, 300, 44, 48, -0.8),
    displaySmall = set(Light, 300, 34, 38, -0.5),
    headlineLarge = set(Wide, 800, 30, 34, -0.4), headlineMedium = set(Wide, 800, 25, 29, -0.3),
    headlineSmall = set(Wide, 700, 21, 26, -0.2),
    titleLarge = set(Wide, 700, 19, 24, -0.1), titleMedium = set(Text, 600, 16, 21), titleSmall = set(Text, 600, 14, 19),
    bodyLarge = set(Text, 400, 16, 23), bodyMedium = set(Text, 400, 15, 21), bodySmall = set(Text, 400, 13, 18),
    labelLarge = set(Text, 600, 15, 20), labelMedium = set(Text, 600, 12, 16), labelSmall = set(Text, 500, 12, 15),
)

/** Cut like card: small corners on keys, a mount's corner on panels. No pills. */
private val Cut = Shapes(
    extraSmall = RoundedCornerShape(4.dp), small = RoundedCornerShape(4.dp), medium = RoundedCornerShape(6.dp),
    large = RoundedCornerShape(8.dp), extraLarge = RoundedCornerShape(12.dp))

@Composable
fun PhotoManagerTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalTable provides if (dark) NightTable else DayTable) {
        MaterialTheme(colorScheme = if (dark) Night else Day, typography = Type, shapes = Cut, content = content)
    }
}
