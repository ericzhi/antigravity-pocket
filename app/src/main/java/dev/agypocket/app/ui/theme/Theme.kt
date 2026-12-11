package dev.agypocket.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

enum class ThemeMode(val label: String) {
    SYSTEM("跟随系统"),
    LIGHT("浅色"),
    DARK("深色"),
}

/**
 * Pocket tablet palette: distinct tones for reading, navigation, and task controls.
 */
private val DarkColors = darkColorScheme(
    primary = Color(0xFFAABFFF),
    onPrimary = Color(0xFF172A5F),
    primaryContainer = Color(0xFF273765),
    onPrimaryContainer = Color(0xFFDDE6FF),
    secondary = Color(0xFFA8C7FA),
    onSecondary = Color(0xFF0B254B),
    secondaryContainer = Color(0xFF202530),
    onSecondaryContainer = Color(0xFFE3E8F0),
    tertiary = Color(0xFF6DD58C),
    background = Color(0xFF10131E),          // Main chat canvas
    onBackground = Color(0xFFE8EAED),
    surface = Color(0xFF171C2B),             // Sidebars / Workbench tonal layer
    onSurface = Color(0xFFE8EAED),
    surfaceVariant = Color(0xFF222A3A),      // Floating composer & cards
    onSurfaceVariant = Color(0xFFB4B9C8),
    outline = Color(0xFF8593B3),
    outlineVariant = Color(0xFF414C68),
    error = Color(0xFFF28B82),
    onError = Color(0xFF601410),
    errorContainer = Color(0xFF411819),
    onErrorContainer = Color(0xFFF9DEDC),
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF3855A0),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDDE6FF),    // Signature Google M3 active pill tint
    onPrimaryContainer = Color(0xFF041E49),
    secondary = Color(0xFF555E73),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE8EEF7),
    onSecondaryContainer = Color(0xFF1F2937),
    tertiary = Color(0xFF188038),
    background = Color(0xFFF8F9FE),          // Airy pure canvas
    onBackground = Color(0xFF1F1F1F),
    surface = Color(0xFFF0F3FA),             // Soft Google Workspace sidebar tint
    onSurface = Color(0xFF1F1F1F),
    surfaceVariant = Color(0xFFEBEFF8),      // Soft tonal card surface (no harsh border needed)
    onSurfaceVariant = Color(0xFF555E73),
    outline = Color(0xFF748199),
    outlineVariant = Color(0xFFD9E1EE),
    error = Color(0xFFD93025),
    onError = Color.White,
    errorContainer = Color(0xFFFCE8E6),
    onErrorContainer = Color(0xFF601410),
)

private val AppTypography = Typography(
    headlineSmall = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 28.sp,
        lineHeight = 36.sp,
        letterSpacing = (-0.3).sp,
    ),
    titleLarge = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 27.sp,
        letterSpacing = (-0.2).sp,
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 16.sp,
        lineHeight = 22.sp,
    ),
    bodyLarge = TextStyle(
        fontSize = 16.sp,
        lineHeight = 24.sp,
    ),
    bodyMedium = TextStyle(
        fontSize = 15.sp,
        lineHeight = 23.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        lineHeight = 18.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 15.sp,
    ),
)

@Composable
fun AntigravityPocketTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit,
) {
    val darkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
    }
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = AppTypography,
        content = content,
    )
}
