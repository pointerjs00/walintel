package pt.walintel.ui.importing

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import pt.walintel.core.importing.ImportError
import pt.walintel.ui.captureScreen
import pt.walintel.ui.theme.ThemeMode
import pt.walintel.ui.theme.WalIntelTheme

/** The import sheet over an empty screen, as it opens on a phone. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h860dp-xhdpi")
class ImportSheetScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun readingDark() = capture(ImportUiState.Reading, ThemeMode.DARK, "import_reading_dark")

    @Test
    fun doneDark() = capture(SampleDone, ThemeMode.DARK, "import_done_dark") {
        compose.onNodeWithText("1 linha não lida").performSemanticsAction(SemanticsActions.OnClick)
    }

    @Test
    fun doneWithBudgetsDark() = capture(SampleDoneWithBudgets, ThemeMode.DARK, "import_done_budgets_dark")

    @Test
    fun doneLight() = capture(SampleDone, ThemeMode.LIGHT, "import_done_light")

    @Test
    fun doneMealCardDark() = capture(SampleDoneMealCard, ThemeMode.DARK, "import_done_meal_card_dark")

    @Test
    fun doneAllCategorizedDark() = capture(
        ImportUiState.Done(importResult(added = 1, duplicates = 0, categorized = 1)),
        ThemeMode.DARK,
        "import_done_all_categorized_dark",
    )

    @Test
    fun failedDark() = capture(ImportUiState.Failed(ImportError.UNKNOWN_FORMAT), ThemeMode.DARK, "import_failed_dark")

    @Test
    fun unexpectedFailureDark() = capture(ImportUiState.Failed(null), ThemeMode.DARK, "import_failed_unexpected_dark")

    private fun capture(state: ImportUiState, mode: ThemeMode, name: String, before: () -> Unit = {}) {
        compose.setContent {
            WalIntelTheme(mode) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background))
                ImportSheet(state = state, onClassify = {}, onPickAnother = {}, onDismiss = {})
            }
        }
        compose.waitForIdle()
        before()
        compose.waitForIdle()
        captureScreen(name)
    }
}
