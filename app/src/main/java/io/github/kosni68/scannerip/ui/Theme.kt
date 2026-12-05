package io.github.kosni68.scannerip.ui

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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/*
 * Palette de l'application : indigo (réseau), sarcelle et violet, sur des surfaces
 * légèrement bleutées. Les mêmes couleurs sur tous les téléphones, pour que les types
 * d'appareils et les temps de réponse restent lisibles.
 */

private val LightColors = lightColorScheme(
    primary = Color(0xFF2E5BD8),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFDCE2FF),
    onPrimaryContainer = Color(0xFF001849),
    secondary = Color(0xFF00796B),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFB4EFE3),
    onSecondaryContainer = Color(0xFF00201B),
    tertiary = Color(0xFF7A4BC8),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFEFDCFF),
    onTertiaryContainer = Color(0xFF2B0052),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    background = Color(0xFFF6F7FC),
    onBackground = Color(0xFF191B23),
    surface = Color(0xFFF6F7FC),
    onSurface = Color(0xFF191B23),
    surfaceVariant = Color(0xFFE1E2EC),
    onSurfaceVariant = Color(0xFF454750),
    outline = Color(0xFF767781),
    outlineVariant = Color(0xFFC6C6D1),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFEEF0F8),
    surfaceContainerHigh = Color(0xFFE8EAF3),
    surfaceContainerHighest = Color(0xFFE2E4ED),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFB4C5FF),
    onPrimary = Color(0xFF002A78),
    primaryContainer = Color(0xFF1B43B0),
    onPrimaryContainer = Color(0xFFDCE2FF),
    secondary = Color(0xFF80D5C6),
    onSecondary = Color(0xFF003730),
    secondaryContainer = Color(0xFF005046),
    onSecondaryContainer = Color(0xFFB4EFE3),
    tertiary = Color(0xFFD9B9FF),
    onTertiary = Color(0xFF441A7F),
    tertiaryContainer = Color(0xFF5E36A3),
    onTertiaryContainer = Color(0xFFEFDCFF),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF0E1017),
    onBackground = Color(0xFFE2E2EB),
    surface = Color(0xFF0E1017),
    onSurface = Color(0xFFE2E2EB),
    surfaceVariant = Color(0xFF454750),
    onSurfaceVariant = Color(0xFFC6C6D1),
    outline = Color(0xFF90909B),
    outlineVariant = Color(0xFF454750),
    surfaceContainerLowest = Color(0xFF090B11),
    surfaceContainerLow = Color(0xFF161821),
    surfaceContainer = Color(0xFF1A1D26),
    surfaceContainerHigh = Color(0xFF242731),
    surfaceContainerHighest = Color(0xFF2F323C),
)

/** Couleurs propres à l'application, en plus de celles de Material. */
@Immutable
data class ScannerColors(
    val dark: Boolean,
    /** Dégradé de l'en-tête réseau. */
    val hero: List<Color>,
    val onHero: Color,
    val good: Color,
    val fair: Color,
    val poor: Color,
)

private val LightExtra = ScannerColors(
    dark = false,
    hero = listOf(Color(0xFF2E5BD8), Color(0xFF5A46D0), Color(0xFF8A4BC8)),
    onHero = Color.White,
    good = Color(0xFF1E8E4E),
    fair = Color(0xFFB7791F),
    poor = Color(0xFFC62828),
)

private val DarkExtra = ScannerColors(
    dark = true,
    hero = listOf(Color(0xFF1C3F9E), Color(0xFF34298A), Color(0xFF55267E)),
    onHero = Color.White,
    good = Color(0xFF6CD79A),
    fair = Color(0xFFF2C46B),
    poor = Color(0xFFFF8A80),
)

val LocalScannerColors = staticCompositionLocalOf { LightExtra }

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

private val AppTypography = Typography().let { base ->
    base.copy(
        headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
        titleLarge = base.titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        labelLarge = base.labelLarge.copy(fontWeight = FontWeight.SemiBold),
    )
}

@Composable
fun ScannerTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    CompositionLocalProvider(LocalScannerColors provides if (dark) DarkExtra else LightExtra) {
        MaterialTheme(
            colorScheme = if (dark) DarkColors else LightColors,
            shapes = AppShapes,
            typography = AppTypography,
            content = content,
        )
    }
}
