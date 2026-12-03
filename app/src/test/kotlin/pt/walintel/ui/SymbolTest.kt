package pt.walintel.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import pt.walintel.ui.components.MEAL_CARD_SYMBOL
import pt.walintel.ui.components.Symbol
import pt.walintel.ui.theme.WalIntelTheme
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The glyphs are drawn whole and in the middle of their box, whatever the font's own line is. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h400dp-xhdpi")
class SymbolTest {
    @get:Rule
    val compose = createComposeRule()

    /**
     * Where [name] is drawn, as fractions of its box: left, top, right and bottom. The box has as
     * much room around it, so what is drawn outside shows as negative or over 1.
     */
    private fun drawnBounds(name: String, size: Dp): List<Float> {
        compose.setContent {
            WalIntelTheme {
                Box(Modifier.testTag("around").background(Color.Black).padding(size)) {
                    Symbol(name, tint = Color.White, size = size, modifier = Modifier.testTag("symbol"))
                }
            }
        }
        compose.waitForIdle()
        val pixels = compose.onNodeWithTag("around").captureToImage().toPixelMap()
        val box = pixels.width / 3f
        val columns = (0 until pixels.width).filter { x -> (0 until pixels.height).any { y -> pixels[x, y].red > 0.5f } }
        val rows = (0 until pixels.height).filter { y -> (0 until pixels.width).any { x -> pixels[x, y].red > 0.5f } }
        assertTrue(rows.isNotEmpty(), "$name is not drawn")
        fun fraction(pixel: Int) = (pixel - box) / box
        return listOf(fraction(columns.first()), fraction(rows.first()), fraction(columns.last() + 1), fraction(rows.last() + 1))
    }

    /** `radio_button_unchecked` is a circle from 2/24 to 22/24 of the box on every side. */
    private fun assertCircleIsWholeAndCentred(size: Dp) {
        val expected = listOf(2 / 24f, 2 / 24f, 22 / 24f, 22 / 24f)
        val bounds = drawnBounds("radio_button_unchecked", size)
        bounds.zip(expected).forEach { (actual, wanted) -> assertEquals(wanted, actual, 0.04f, "Drawn at $bounds") }
    }

    @Test
    fun aSmallSymbolIsWholeAndCentred() = assertCircleIsWholeAndCentred(24.dp)

    @Test
    fun aLargeSymbolIsWholeAndCentred() = assertCircleIsWholeAndCentred(72.dp)

    @Test
    @Config(fontScale = 1.5f)
    fun aSymbolDoesNotFollowTheFontScale() = assertCircleIsWholeAndCentred(24.dp)

    @Test
    fun theSymbolTakesExactlyItsSize() {
        compose.setContent { WalIntelTheme { Symbol("home", Modifier.testTag("symbol"), size = 20.dp) } }
        compose.onNodeWithTag("symbol").assertWidthIsEqualTo(20.dp).assertHeightIsEqualTo(20.dp)
    }

    /**
     * The meal card's mark is a glyph of the font (its ligature exists), not the word drawn as
     * text, which would spill far outside its box.
     */
    @Test
    fun theMealCardSymbolIsAGlyphOfTheFont() {
        assertEquals("credit_card", MEAL_CARD_SYMBOL)
        val bounds = drawnBounds(MEAL_CARD_SYMBOL, 24.dp)
        assertTrue(bounds.all { it in 0f..1f }, "Drawn at $bounds")
    }
}
