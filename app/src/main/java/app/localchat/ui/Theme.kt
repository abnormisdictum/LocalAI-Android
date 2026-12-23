package app.localchat.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import androidx.core.graphics.toColorInt

// Material 3 colour roles in a warm, quiet palette with a green accent.
// Only system fonts and bundled icons are used, so nothing is fetched at runtime.
private val Light = lightColorScheme(
    primary = Color(0xFF3D6B5E),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFC4E8DA),
    onPrimaryContainer = Color(0xFF0B2A21),
    secondary = Color(0xFF6B5E4F),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE8E0D2),
    onSecondaryContainer = Color(0xFF2A241B),
    tertiary = Color(0xFF8A5A44),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFDBCA),
    onTertiaryContainer = Color(0xFF331206),
    background = Color(0xFFFAF8F3),
    onBackground = Color(0xFF29261F),
    surface = Color(0xFFFAF8F3),
    onSurface = Color(0xFF29261F),
    surfaceVariant = Color(0xFFEFEBE2),
    onSurfaceVariant = Color(0xFF6B665C),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF3F0E8),
    surfaceContainer = Color(0xFFEEEAE1),
    surfaceContainerHigh = Color(0xFFFFFFFF),
    surfaceContainerHighest = Color(0xFFE6E2D9),
    outline = Color(0xFF8D877B),
    outlineVariant = Color(0xFFDDD8CC),
    error = Color(0xFFB3261E),
    onError = Color.White,
    errorContainer = Color(0xFFF9DEDC),
    onErrorContainer = Color(0xFF410E0B),
    inverseSurface = Color(0xFF34312A),
    inverseOnSurface = Color(0xFFF5F1E8),
    inversePrimary = Color(0xFF8CC2B1),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF8CC2B1),
    onPrimary = Color(0xFF0F2A22),
    primaryContainer = Color(0xFF244F43),
    onPrimaryContainer = Color(0xFFC4E8DA),
    secondary = Color(0xFFD2C5B3),
    onSecondary = Color(0xFF392F23),
    secondaryContainer = Color(0xFF443B30),
    onSecondaryContainer = Color(0xFFEDE1CF),
    tertiary = Color(0xFFE5B9A2),
    onTertiary = Color(0xFF442A1B),
    tertiaryContainer = Color(0xFF5E4030),
    onTertiaryContainer = Color(0xFFFFDBCA),
    background = Color(0xFF1F1E1B),
    onBackground = Color(0xFFECE8DF),
    surface = Color(0xFF1F1E1B),
    onSurface = Color(0xFFECE8DF),
    surfaceVariant = Color(0xFF34322D),
    onSurfaceVariant = Color(0xFFB3ADA1),
    surfaceContainerLowest = Color(0xFF181715),
    surfaceContainerLow = Color(0xFF262521),
    surfaceContainer = Color(0xFF2A2925),
    surfaceContainerHigh = Color(0xFF302E2A),
    surfaceContainerHighest = Color(0xFF3A3833),
    outline = Color(0xFF7D786E),
    outlineVariant = Color(0xFF4A4740),
    error = Color(0xFFF2B8B5),
    onError = Color(0xFF601410),
    errorContainer = Color(0xFF8C1D18),
    onErrorContainer = Color(0xFFF9DEDC),
    inverseSurface = Color(0xFFECE8DF),
    inverseOnSurface = Color(0xFF34312A),
    inversePrimary = Color(0xFF3D6B5E),
)

/** Menus and text fields, the smallest shapes, are as round as the rest of the app. */
private val Rounded = Shapes(extraSmall = RoundedCornerShape(12.dp))

/**
 * The app's colours, those of the phone's light or [dark] look; an accent colour set on the server
 * ("#rrggbb") replaces the main one, as in the web interface.
 */
@Composable
fun AppTheme(accentLight: String = "", accentDark: String = "", dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) =
    MaterialTheme(colorScheme = remember(accentLight, accentDark, dark) { colours(colour(accentLight), colour(accentDark), dark) }, shapes = Rounded, content = content)

/** The light or [dark] colours with the server's accents; what is shown inverted takes the other look's accent. */
internal fun colours(accentLight: Color?, accentDark: Color?, dark: Boolean): ColorScheme {
    val base = if (dark) Dark else Light
    val (own, other) = if (dark) accentDark to accentLight else accentLight to accentDark
    return base.copy(
        primary = own ?: base.primary,
        onPrimary = own?.let { if (it.luminance() > 0.5f) Color.Black else Color.White } ?: base.onPrimary,
        inversePrimary = other ?: base.inversePrimary,
    )
}

private fun colour(hex: String): Color? = runCatching { Color(hex.toColorInt()) }.getOrNull()
