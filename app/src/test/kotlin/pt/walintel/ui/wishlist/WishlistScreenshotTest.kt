package pt.walintel.ui.wishlist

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
import pt.walintel.ui.home.staticHome
import pt.walintel.ui.navigation.HomeRoute
import pt.walintel.ui.navigation.WalIntelRoot
import pt.walintel.ui.navigation.WishlistListRoute
import pt.walintel.ui.navigation.WishlistRoute
import pt.walintel.ui.settings.staticSettingsScreens
import pt.walintel.ui.theme.ThemeMode

/** The Wishlist tab (lists, no server) and a list's grid, inside the shell, dark and light. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h860dp-xhdpi")
class WishlistScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun listsDark() = capture(ThemeMode.DARK, "wishlist_lists_dark", WishlistRoute)

    @Test
    fun listsLight() = capture(ThemeMode.LIGHT, "wishlist_lists_light", WishlistRoute)

    @Test
    fun gridDark() = capture(ThemeMode.DARK, "wishlist_grid_dark", WishlistRoute, WishlistListRoute(1))

    @Test
    fun gridLight() = capture(ThemeMode.LIGHT, "wishlist_grid_light", WishlistRoute, WishlistListRoute(1))

    @Test
    fun noServerDark() = capture(ThemeMode.DARK, "wishlist_no_server_dark", WishlistRoute, state = NoServer)

    @Test
    fun noServerLight() = capture(ThemeMode.LIGHT, "wishlist_no_server_light", WishlistRoute, state = NoServer)

    private fun capture(mode: ThemeMode, name: String, vararg route: NavKey, state: WishlistUiState = SampleWishlist) {
        compose.setContent {
            WalIntelRoot(
                mode = mode,
                home = staticHome(),
                backStack = rememberNavBackStack(HomeRoute, *route),
                wishlist = staticWishlist(state),
                wishlistList = staticWishlistList(state),
                settingsScreens = staticSettingsScreens(),
            )
        }
        compose.waitForIdle()
        captureScreen(name)
    }
}
