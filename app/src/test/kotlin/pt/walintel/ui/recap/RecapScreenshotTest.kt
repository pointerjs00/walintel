package pt.walintel.ui.recap

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberNavBackStack
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import pt.walintel.data.testTransaction
import pt.walintel.ui.captureScreen
import pt.walintel.ui.home.staticHome
import pt.walintel.ui.navigation.HomeRoute
import pt.walintel.ui.navigation.RecapRoute
import pt.walintel.ui.navigation.WalIntelRoot
import pt.walintel.ui.theme.ThemeMode
import java.time.LocalDate

/** The four cards of the month recap inside the app shell, as on a phone. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h860dp-xhdpi")
class RecapScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun totalsDark() = capture("recap_1_dark", card = 1)

    @Test
    fun totalsLight() = capture("recap_1_light", card = 1, mode = ThemeMode.LIGHT, state = sampleRecapState(needsImport = true))

    @Test
    fun riseDark() = capture("recap_2_dark", card = 2)

    @Test
    fun topDark() = capture("recap_3_dark", card = 3)

    @Test
    fun habitsDark() = capture("recap_4_dark", card = 4)

    @Test
    fun withoutDataDark() = capture(
        "recap_4_empty_dark",
        card = 4,
        state = RecapUiState(RecapNovember, recapAnalysisOf(testTransaction(amountCents = -4_000, bookingDate = LocalDate.of(2026, 11, 30)))),
    )

    @Test
    @Config(qualifiers = "w360dp-h640dp-xhdpi", fontScale = 1.5f)
    fun totalsOnASmallPhoneWithLargeText() = capture("recap_1_large_text_dark", card = 1, state = sampleRecapState(needsImport = true))

    private fun capture(name: String, card: Int, mode: ThemeMode = ThemeMode.DARK, state: RecapUiState = sampleRecapState()) {
        compose.setContent {
            WalIntelRoot(
                mode = mode,
                backStack = rememberNavBackStack(HomeRoute, RecapRoute(RecapNovember) as NavKey),
                home = staticHome(),
                recap = { _, padding, nav -> RecapScreen(state, padding, nav.onClose, onSeeAnalysis = {}) },
            )
        }
        compose.waitForIdle()
        repeat(card - 1) {
            compose.onNodeWithText("Seguinte").performClick()
            compose.waitForIdle()
        }
        captureScreen(name)
    }
}
