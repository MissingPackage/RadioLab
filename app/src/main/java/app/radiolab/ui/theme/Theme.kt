package app.radiolab.ui.theme

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** Measuring-instrument palette: graphite, amber and cyan traces. */
object Lab {
    val Background = Color(0xFF0E1114)
    val Panel = Color(0xFF171B20)
    val PanelHigh = Color(0xFF20262C)
    /** Plot background, slightly darker than the panel, like the glass of a screen. */
    val Screen = Color(0xFF101418)
    val Line = Color(0xFF2C343C)
    val Grid = Color(0xFF242B32)
    val Text = Color(0xFFE6EAEE)
    val TextDim = Color(0xFFA3AEB9)

    // Plot series: fixed order, also checked for colour-blind readers.
    val Amber = Color(0xFFD98A00)
    val Cyan = Color(0xFF12A5BE)
    val Rose = Color(0xFFE0507A)
    val Violet = Color(0xFF9A78E0)

    // Light versions for text and controls.
    val AmberText = Color(0xFFFFB84D)
    val CyanText = Color(0xFF5CD3E8)
    val Good = Color(0xFF6CCB7F)
    val Warning = Color(0xFFFFC46B)
    val Critical = Color(0xFFFF8A80)

    /** Single-hue sequential scale for spectrograms and maps: t from 0 to 1. */
    fun heat(t: Float): Color {
        val x = t.coerceIn(0f, 1f)
        return if (x < 0.6f) lerp(Screen, Amber, x / 0.6f) else lerp(Amber, Color(0xFFFFF1D6), (x - 0.6f) / 0.4f)
    }
}

val LocalMono = staticCompositionLocalOf<FontFamily> { FontFamily.Monospace }

private val scheme = darkColorScheme(
    primary = Lab.AmberText,
    onPrimary = Color(0xFF2A1800),
    primaryContainer = Color(0xFF4A3208),
    onPrimaryContainer = Color(0xFFFFDDB0),
    secondary = Lab.CyanText,
    onSecondary = Color(0xFF00363F),
    secondaryContainer = Color(0xFF14404A),
    onSecondaryContainer = Color(0xFFC0EFF8),
    background = Lab.Background,
    onBackground = Lab.Text,
    surface = Lab.Background,
    onSurface = Lab.Text,
    surfaceVariant = Lab.PanelHigh,
    onSurfaceVariant = Lab.TextDim,
    outline = Color(0xFF55606B),
    outlineVariant = Lab.Line,
    error = Lab.Critical,
    onError = Color(0xFF3A0A06),
)

private val type = Typography(
    headlineSmall = TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 21.sp),
    bodySmall = TextStyle(fontSize = 12.5.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.Medium),
)

@Composable
fun RadioLabTheme(mono: FontFamily = FontFamily.Monospace, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalMono provides mono) {
        MaterialTheme(colorScheme = scheme, typography = type) {
            CompositionLocalProvider(LocalContentColor provides Lab.Text, content = content)
        }
    }
}
