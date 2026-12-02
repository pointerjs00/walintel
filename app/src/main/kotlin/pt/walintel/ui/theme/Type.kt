package pt.walintel.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import pt.walintel.R

private val WEIGHTS = listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold)

/** One [Font] per weight, all from the same variable file, with the `wght` axis set to match. */
private fun variableFamily(resId: Int) = FontFamily(
    WEIGHTS.map { weight ->
        Font(resId, weight = weight, variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)))
    },
)

val SpaceGrotesk = variableFamily(R.font.space_grotesk)
val Inter = variableFamily(R.font.inter)

private val base = Typography()

private fun TextStyle.display(weight: FontWeight = FontWeight.Medium) =
    copy(fontFamily = SpaceGrotesk, fontWeight = weight)

private fun TextStyle.text() = copy(fontFamily = Inter)

val WalTypography: Typography = Typography(
    displayLarge = base.displayLarge.display(),
    displayMedium = base.displayMedium.display(),
    displaySmall = base.displaySmall.display(),
    headlineLarge = base.headlineLarge.display(),
    headlineMedium = base.headlineMedium.display(),
    headlineSmall = base.headlineSmall.display(),
    titleLarge = base.titleLarge.display(FontWeight.SemiBold),
    titleMedium = base.titleMedium.display(FontWeight.SemiBold),
    titleSmall = base.titleSmall.display(FontWeight.SemiBold),
    bodyLarge = base.bodyLarge.text(),
    bodyMedium = base.bodyMedium.text(),
    bodySmall = base.bodySmall.text(),
    labelLarge = base.labelLarge.text(),
    labelMedium = base.labelMedium.text(),
    labelSmall = base.labelSmall.text(),
)

/** Tabular figures, so digits keep their width while amounts change. */
fun TextStyle.tabular(): TextStyle = copy(fontFeatureSettings = "tnum")
