package pt.walintel.ui.update

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberNavBackStack
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import pt.walintel.ui.captureScreen
import pt.walintel.ui.home.HomeNavigation
import pt.walintel.ui.home.HomeScreen
import pt.walintel.ui.home.HomeUiState
import pt.walintel.ui.home.emptyHomeState
import pt.walintel.ui.home.sampleHomeState
import pt.walintel.ui.navigation.HomeRoute
import pt.walintel.ui.navigation.SettingsRoute
import pt.walintel.ui.navigation.WalIntelRoot
import pt.walintel.ui.settings.SettingsUiState
import pt.walintel.ui.settings.staticSettingsScreens
import pt.walintel.ui.theme.ThemeMode

// Synthetic notes only.
private const val Notes = "- Notas de exemplo: uma melhoria inventada.\n- Outra correção fictícia."

/** The update dialog over Definições and the banner on Início, as on a phone. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h860dp-xhdpi")
class UpdateScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun availableDark() = captureDialog(UpdateDialogState.Available("0.1.1", Notes), ThemeMode.DARK, "update_available_dark")

    @Test
    fun availableLight() = captureDialog(UpdateDialogState.Available("0.1.1", Notes), ThemeMode.LIGHT, "update_available_light")

    @Test
    fun downloadingDark() = captureDialog(
        UpdateDialogState.Downloading("0.1.1", downloaded = 3_400_000, total = 8_200_000),
        ThemeMode.DARK,
        "update_downloading_dark",
    )

    @Test
    fun downloadingLight() = captureDialog(
        UpdateDialogState.Downloading("0.1.1", downloaded = 3_400_000, total = 8_200_000),
        ThemeMode.LIGHT,
        "update_downloading_light",
    )

    @Test
    fun installingDark() = captureDialog(UpdateDialogState.Installing("0.1.1"), ThemeMode.DARK, "update_installing_dark")

    @Test
    fun needsPermissionDark() = captureDialog(UpdateDialogState.NeedsPermission, ThemeMode.DARK, "update_permission_dark")

    @Test
    fun bannerDark() = captureHome(sampleHomeState(), ThemeMode.DARK, "update_banner_home_dark")

    @Test
    fun bannerLight() = captureHome(sampleHomeState(), ThemeMode.LIGHT, "update_banner_home_light")

    @Test
    fun bannerOnEmptyHomeDark() = captureHome(emptyHomeState(), ThemeMode.DARK, "update_banner_home_empty_dark")

    private fun captureDialog(state: UpdateDialogState, mode: ThemeMode, name: String) = capture(mode, name, SettingsRoute) {
        UpdateDialog(state = state, onUpdate = {}, onCancel = {}, onGrant = {}, onDismiss = {})
    }

    private fun captureHome(state: HomeUiState, mode: ThemeMode, name: String) {
        compose.setContent {
            WalIntelRoot(mode = mode, home = homeWithBanner(state))
        }
        compose.waitForIdle()
        captureScreen(name)
    }

    private fun capture(mode: ThemeMode, name: String, vararg route: NavKey, updateFlow: @Composable () -> Unit) {
        compose.setContent {
            WalIntelRoot(
                mode = mode,
                backStack = rememberNavBackStack(HomeRoute, *route),
                settingsScreens = staticSettingsScreens(settings = SettingsUiState(themeMode = mode, importCount = 2)),
                updateFlow = updateFlow,
            )
        }
        compose.waitForIdle()
        captureScreen(name)
    }
}

internal fun homeWithBanner(
    state: HomeUiState,
    version: String? = "0.1.1",
    onUpdate: () -> Unit = {},
    onDismiss: () -> Unit = {},
): @Composable (PaddingValues, HomeNavigation) -> Unit = { padding, nav ->
    HomeScreen(
        state = state,
        contentPadding = padding,
        onShowMonth = {},
        onOpenSettings = nav.openSettings,
        onOpenTransactions = nav.openTransactions,
        onImport = {},
        updateVersion = version,
        onUpdate = onUpdate,
        onDismissUpdate = onDismiss,
    )
}
