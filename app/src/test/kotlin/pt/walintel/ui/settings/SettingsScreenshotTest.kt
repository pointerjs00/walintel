package pt.walintel.ui.settings

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberNavBackStack
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import pt.walintel.ui.captureScreen
import pt.walintel.ui.components.EuroSheetTags
import pt.walintel.ui.home.staticHome
import pt.walintel.ui.navigation.CategoriesRoute
import pt.walintel.ui.navigation.HomeRoute
import pt.walintel.ui.navigation.ImportsRoute
import pt.walintel.ui.navigation.RulesRoute
import pt.walintel.ui.navigation.SettingsRoute
import pt.walintel.ui.navigation.SettingsScreens
import pt.walintel.ui.navigation.WalIntelRoot
import pt.walintel.ui.navigation.WishlistServerRoute
import pt.walintel.ui.theme.ThemeMode

/**
 * Definições, Categorias (list, editor, delete), Regras and Importações inside the shell, as on a
 * phone.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h860dp-xhdpi")
class SettingsScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun settingsDark() = capture(ThemeMode.DARK, "settings_dark", SettingsRoute)

    @Test
    fun settingsLight() = capture(
        ThemeMode.LIGHT,
        "settings_light",
        SettingsRoute,
        screens = staticSettingsScreens(settings = SettingsUiState(themeMode = ThemeMode.LIGHT, importCount = 2)),
    )

    private fun settingsWithDismissedTips(mode: ThemeMode) =
        staticSettingsScreens(settings = SettingsUiState(themeMode = mode, importCount = 2, dismissedTips = 2))

    @Test
    fun tipsDark() = capture(ThemeMode.DARK, "settings_tips_dark", SettingsRoute, screens = settingsWithDismissedTips(ThemeMode.DARK)) {
        compose.onNodeWithText("Procurar atualizações").performScrollTo()
    }

    @Test
    fun tipsLight() = capture(ThemeMode.LIGHT, "settings_tips_light", SettingsRoute, screens = settingsWithDismissedTips(ThemeMode.LIGHT)) {
        compose.onNodeWithText("Procurar atualizações").performScrollTo()
    }

    @Test
    fun thresholdSheetDark() = capture(ThemeMode.DARK, "settings_threshold_dark", SettingsRoute) {
        compose.onNodeWithText("Pequeno gasto até").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
    }

    @Test
    fun paceSheetWithAnErrorLight() = capture(ThemeMode.LIGHT, "settings_threshold_light", SettingsRoute) {
        compose.onNodeWithText("Alerta de ritmo a partir de uma média de").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onNodeWithTag(EuroSheetTags.AMOUNT).performTextReplacement("0")
        compose.onNodeWithTag(EuroSheetTags.SAVE).performSemanticsAction(SemanticsActions.OnClick)
    }

    @Test
    fun categoriesDark() = capture(ThemeMode.DARK, "categories_list_dark", SettingsRoute, CategoriesRoute)

    @Test
    fun categoriesLight() = capture(ThemeMode.LIGHT, "categories_list_light", SettingsRoute, CategoriesRoute)

    @Test
    fun editorOpenDark() = capture(ThemeMode.DARK, "categories_editor_dark", SettingsRoute, CategoriesRoute) {
        compose.onNodeWithText("Apostas").performClick()
    }

    @Test
    fun newCategoryLight() = capture(ThemeMode.LIGHT, "categories_editor_new_light", SettingsRoute, CategoriesRoute) {
        compose.onNodeWithText("Nova categoria").performClick()
    }

    @Test
    fun deleteConfirmationDark() = capture(
        ThemeMode.DARK,
        "categories_delete_dark",
        SettingsRoute,
        CategoriesRoute,
        screens = staticSettingsScreens(categories = categoriesState(pendingDelete = pendingDeleteOf("Futebol", 2, 1))),
    )

    @Test
    fun rulesDark() = capture(ThemeMode.DARK, "rules_list_dark", SettingsRoute, RulesRoute())

    @Test
    fun ruleEditorDark() = capture(ThemeMode.DARK, "rules_editor_dark", SettingsRoute, RulesRoute()) {
        compose.onNodeWithText("Ordenados → Ordenado").performClick()
    }

    @Test
    fun importsDark() = capture(ThemeMode.DARK, "imports_list_dark", SettingsRoute, ImportsRoute)

    @Test
    fun wishlistServerDark() = capture(ThemeMode.DARK, "wishlist_server_dark", SettingsRoute, WishlistServerRoute())

    @Test
    fun wishlistServerLight() = capture(ThemeMode.LIGHT, "wishlist_server_light", SettingsRoute, WishlistServerRoute())

    private fun capture(
        mode: ThemeMode,
        name: String,
        vararg route: NavKey,
        screens: SettingsScreens = staticSettingsScreens(),
        before: () -> Unit = {},
    ) {
        compose.setContent {
            WalIntelRoot(
                mode = mode,
                home = staticHome(),
                backStack = rememberNavBackStack(HomeRoute, *route),
                settingsScreens = screens,
            )
        }
        compose.waitForIdle()
        before()
        compose.waitForIdle()
        captureScreen(name)
    }
}
