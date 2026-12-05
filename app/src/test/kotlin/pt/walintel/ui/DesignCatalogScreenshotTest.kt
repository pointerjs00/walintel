package pt.walintel.ui

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollTo
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import pt.walintel.ui.catalog.CATALOG_CARDS_TAG
import pt.walintel.ui.catalog.CATALOG_CHARTS_TAG
import pt.walintel.ui.catalog.DesignCatalog
import pt.walintel.ui.theme.ThemeMode
import pt.walintel.ui.theme.WalIntelTheme

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h2000dp-xhdpi")
class DesignCatalogScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun catalogDark() = capture(ThemeMode.DARK, "design_catalog_dark")

    @Test
    fun catalogLight() = capture(ThemeMode.LIGHT, "design_catalog_light")

    @Test
    fun chartsDark() = captureCharts(ThemeMode.DARK, "design_catalog_charts_dark")

    @Test
    fun chartsLight() = captureCharts(ThemeMode.LIGHT, "design_catalog_charts_light")

    @Test
    fun cardsDark() = captureSection(CATALOG_CARDS_TAG, ThemeMode.DARK, "design_catalog_cards_dark")

    @Test
    fun cardsLight() = captureSection(CATALOG_CARDS_TAG, ThemeMode.LIGHT, "design_catalog_cards_light")

    private fun captureCharts(mode: ThemeMode, name: String) = captureSection(CATALOG_CHARTS_TAG, mode, name)

    private fun captureSection(tag: String, mode: ThemeMode, name: String) {
        compose.setContent { WalIntelTheme(mode) { DesignCatalog() } }
        compose.onNodeWithTag(tag).performScrollTo()
        compose.waitForIdle()
        presentScreen()
        compose.onNodeWithTag(tag).captureRoboImage("src/test/screenshots/$name.png")
    }

    private fun capture(mode: ThemeMode, name: String) {
        compose.setContent { WalIntelTheme(mode) { DesignCatalog() } }
        compose.waitForIdle()
        presentScreen()
        compose.onRoot().captureRoboImage("src/test/screenshots/$name.png")
    }
}
