package pt.walintel.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

/** The WalIntel colour values from the design doc. The brand never follows the wallpaper. */
object WalPalette {
    // Dark (default)
    val Background = Color(0xFF0B0D12)
    val Surface1 = Color(0xFF12151C)
    val Surface2 = Color(0xFF191D26)
    val Surface3 = Color(0xFF222734)
    val Text = Color(0xFFF2F4F8)
    val TextMuted = Color(0xFF9AA3B2)

    // Light
    val LightBackground = Color(0xFFF5F6FA)
    val LightSurface1 = Color(0xFFFFFFFF)
    val LightSurface2 = Color(0xFFEEF0F5)
    val LightSurface3 = Color(0xFFE3E6EE)
    val LightText = Color(0xFF0E1116)
    val LightTextMuted = Color(0xFF5B6475)

    // Common
    val BrandA = Color(0xFF7C6CFF)
    val BrandB = Color(0xFF4FD1E8)
    val Income = Color(0xFF34D399)
    val Expense = Color(0xFFF87171)
    val Warning = Color(0xFFFBBF24)

    // Darker shades of the semantic colours, so text stays readable on the light surfaces.
    val IncomeOnLight = Color(0xFF059669)
    val ExpenseOnLight = Color(0xFFDC2626)
    val WarningOnLight = Color(0xFFB45309)

    val CategoryColors: List<Color> = listOf(
        Color(0xFF7C6CFF), // violet
        Color(0xFF4FD1E8), // cyan
        Color(0xFF4ADE80), // green
        Color(0xFFFB7185), // rose
        Color(0xFFFACC15), // yellow
        Color(0xFFF472B6), // pink
        Color(0xFF60A5FA), // blue
        Color(0xFFA3E635), // lime
        Color(0xFFFB923C), // orange
        Color(0xFF2DD4BF), // teal
        Color(0xFFE879F9), // fuchsia
        Color(0xFF94A3B8), // slate
    )
}

fun walDarkScheme(): ColorScheme = darkColorScheme(
    primary = WalPalette.BrandA,
    onPrimary = WalPalette.Background,
    primaryContainer = Color(0xFF2B2660),
    onPrimaryContainer = Color(0xFFE3DFFF),
    secondary = WalPalette.BrandB,
    onSecondary = WalPalette.Background,
    secondaryContainer = Color(0xFF123F48),
    onSecondaryContainer = Color(0xFFCFF5FB),
    tertiary = WalPalette.Income,
    onTertiary = WalPalette.Background,
    background = WalPalette.Background,
    onBackground = WalPalette.Text,
    surface = WalPalette.Background,
    onSurface = WalPalette.Text,
    surfaceVariant = WalPalette.Surface2,
    onSurfaceVariant = WalPalette.TextMuted,
    surfaceDim = WalPalette.Background,
    surfaceBright = WalPalette.Surface3,
    surfaceContainerLowest = WalPalette.Background,
    surfaceContainerLow = WalPalette.Surface1,
    surfaceContainer = WalPalette.Surface1,
    surfaceContainerHigh = WalPalette.Surface2,
    surfaceContainerHighest = WalPalette.Surface3,
    inverseSurface = WalPalette.Text,
    inverseOnSurface = WalPalette.Background,
    outline = Color(0xFF3A4152),
    outlineVariant = WalPalette.Surface3,
    error = WalPalette.Expense,
    onError = WalPalette.Background,
)

fun walLightScheme(): ColorScheme = lightColorScheme(
    primary = WalPalette.BrandA,
    onPrimary = WalPalette.Background,
    primaryContainer = Color(0xFFE6E2FF),
    onPrimaryContainer = Color(0xFF231C6B),
    secondary = Color(0xFF0E7C8E),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD4F5FA),
    onSecondaryContainer = Color(0xFF07343C),
    tertiary = WalPalette.IncomeOnLight,
    onTertiary = Color.White,
    background = WalPalette.LightBackground,
    onBackground = WalPalette.LightText,
    surface = WalPalette.LightBackground,
    onSurface = WalPalette.LightText,
    surfaceVariant = WalPalette.LightSurface2,
    onSurfaceVariant = WalPalette.LightTextMuted,
    surfaceDim = WalPalette.LightSurface3,
    surfaceBright = WalPalette.LightSurface1,
    surfaceContainerLowest = WalPalette.LightSurface1,
    surfaceContainerLow = WalPalette.LightSurface1,
    surfaceContainer = WalPalette.LightSurface1,
    surfaceContainerHigh = WalPalette.LightSurface2,
    surfaceContainerHighest = WalPalette.LightSurface3,
    inverseSurface = WalPalette.LightText,
    inverseOnSurface = WalPalette.LightBackground,
    outline = Color(0xFFC5CAD6),
    outlineVariant = WalPalette.LightSurface3,
    error = WalPalette.ExpenseOnLight,
    onError = Color.White,
)

/**
 * One highlight family for the spotlight cards: a soft [container], the [strong] hue for the
 * eyebrow, and the [text] and [muted] colours for the title and detail. Every text colour has at
 * least 4.5:1 against its [container].
 */
@Immutable
data class SpotlightColors(val container: Color, val strong: Color, val text: Color, val muted: Color)

/** The four highlight families, in the light or the dark theme. */
@Immutable
data class SpotlightPalette(
    val amber: SpotlightColors,
    val green: SpotlightColors,
    val cyan: SpotlightColors,
    val violet: SpotlightColors,
)

private val LightSpotlight = SpotlightPalette(
    amber = SpotlightColors(Color(0xFFFFF1CF), Color(0xFF92400E), Color(0xFF0E1116), Color(0xFF4B4538)),
    green = SpotlightColors(Color(0xFFDDF5E7), Color(0xFF047857), Color(0xFF0E1116), Color(0xFF3F5247)),
    cyan = SpotlightColors(Color(0xFFD7F2F8), Color(0xFF0E7490), Color(0xFF0E1116), Color(0xFF3D5159)),
    violet = SpotlightColors(Color(0xFFE8E4FF), Color(0xFF5B49E0), Color(0xFF0E1116), Color(0xFF494566)),
)

private val DarkSpotlight = SpotlightPalette(
    amber = SpotlightColors(Color(0xFF3A2C0C), Color(0xFFFBBF24), Color(0xFFF2F4F8), Color(0xFFD2C8AE)),
    green = SpotlightColors(Color(0xFF0F3325), Color(0xFF6EE7B7), Color(0xFFF2F4F8), Color(0xFFB4D2C3)),
    cyan = SpotlightColors(Color(0xFF0F3540), Color(0xFF67E0F2), Color(0xFFF2F4F8), Color(0xFFB0D0D8)),
    violet = SpotlightColors(Color(0xFF2B2660), Color(0xFFB8AEFF), Color(0xFFF2F4F8), Color(0xFFC6C2E6)),
)

/** Colours the Material scheme has no slot for. Read them through [WalTheme.colors]. */
@Immutable
data class WalColors(
    val income: Color,
    val expense: Color,
    val warning: Color,
    val brand: Brush,
    val categories: List<Color>,
    val spotlight: SpotlightPalette,
)

private val BrandGradient = Brush.linearGradient(listOf(WalPalette.BrandA, WalPalette.BrandB))

internal val DarkWalColors = WalColors(
    income = WalPalette.Income,
    expense = WalPalette.Expense,
    warning = WalPalette.Warning,
    brand = BrandGradient,
    categories = WalPalette.CategoryColors,
    spotlight = DarkSpotlight,
)

internal val LightWalColors = WalColors(
    income = WalPalette.IncomeOnLight,
    expense = WalPalette.ExpenseOnLight,
    warning = WalPalette.WarningOnLight,
    brand = BrandGradient,
    categories = WalPalette.CategoryColors,
    spotlight = LightSpotlight,
)

val LocalWalColors = staticCompositionLocalOf { DarkWalColors }

object WalTheme {
    val colors: WalColors
        @Composable
        @ReadOnlyComposable
        get() = LocalWalColors.current
}
