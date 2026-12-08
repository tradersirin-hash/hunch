package app.hunch.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object Hue {
    val Bg = Color(0xFF0B0E13)
    val Surface = Color(0xFF141920)
    val SurfaceHigh = Color(0xFF1C222B)
    val Outline = Color(0xFF2A323D)
    val Text = Color(0xFFE9EEF4)
    val Muted = Color(0xFF8B97A7)
    val Up = Color(0xFF2FD38A)
    val Down = Color(0xFFFF5C6C)
    val Accent = Color(0xFF9A8CFF)
    val Amber = Color(0xFFFFC35A)
    val Flat = Color(0xFF6F7B8B)
}

private val Scheme = darkColorScheme(
    primary = Hue.Accent,
    onPrimary = Color(0xFF120E2B),
    secondary = Hue.Up,
    background = Hue.Bg,
    onBackground = Hue.Text,
    surface = Hue.Surface,
    onSurface = Hue.Text,
    surfaceVariant = Hue.SurfaceHigh,
    onSurfaceVariant = Hue.Muted,
    surfaceContainer = Hue.Surface,
    surfaceContainerHigh = Hue.SurfaceHigh,
    outline = Hue.Outline,
    error = Hue.Down,
)

val Numbers = FontFamily.Monospace

private val Type = Typography(
    headlineLarge = TextStyle(fontSize = 34.sp, fontWeight = FontWeight.Black, letterSpacing = (-0.5).sp),
    headlineMedium = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.Bold),
    titleLarge = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Bold),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.8.sp),
    labelSmall = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.6.sp),
)

@Composable
fun HunchTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Scheme, typography = Type, content = content)
}
