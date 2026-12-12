package dev.boltnative.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Bolt's look: the PS2 system menus' deep blue void, crystal blue light and thin, wide-spaced
 * type. Original palette and shapes, no Sony artwork.
 */
object Ps2 {
    val Void = Color(0xFF02041A)
    val Deep = Color(0xFF060B2E)
    val Navy = Color(0xFF0B1450)
    val Glow = Color(0xFF2E5BFF)
    val Crystal = Color(0xFF7FD3FF)
    val Ice = Color(0xFFE8ECFF)
    val Dim = Color(0xFF9AA6D8)
    val Faint = Color(0xFF5A6496)
    val Panel = Color(0x2A7FA8FF)
    val PanelBorder = Color(0x557FD3FF)
    val Ok = Color(0xFF6BE3A4)
    val Warn = Color(0xFFFFC857)
    val Bad = Color(0xFFFF6B6B)

    fun tierColor(tier: String): Color = when (tier) {
        "A" -> Ok
        "A−", "A-" -> Color(0xFFB7E35A)
        "B" -> Warn
        "PRESTO" -> Crystal
        else -> Dim
    }
}

private val Wide = TextStyle(fontFamily = FontFamily.SansSerif, letterSpacing = 2.sp)

val BoltTypography = Typography(
    displaySmall = Wide.copy(fontSize = 34.sp, fontWeight = FontWeight.Light, letterSpacing = 8.sp),
    headlineSmall = Wide.copy(fontSize = 24.sp, fontWeight = FontWeight.Light, letterSpacing = 4.sp),
    titleLarge = Wide.copy(fontSize = 20.sp, fontWeight = FontWeight.Normal, letterSpacing = 2.sp),
    titleMedium = Wide.copy(fontSize = 16.sp, fontWeight = FontWeight.Medium, letterSpacing = 1.5.sp),
    bodyLarge = TextStyle(fontSize = 16.sp, letterSpacing = 0.3.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, letterSpacing = 0.25.sp),
    labelLarge = Wide.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium, letterSpacing = 2.sp),
    labelSmall = Wide.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium, letterSpacing = 1.5.sp),
)

@Composable
fun BoltTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Ps2.Crystal,
            onPrimary = Ps2.Void,
            secondary = Ps2.Glow,
            background = Ps2.Void,
            onBackground = Ps2.Ice,
            surface = Ps2.Deep,
            onSurface = Ps2.Ice,
            surfaceVariant = Ps2.Navy,
            onSurfaceVariant = Ps2.Dim,
            error = Ps2.Bad,
        ),
        typography = BoltTypography,
        content = content,
    )
}
