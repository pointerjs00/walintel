package pt.walintel.ui.wishlist

import androidx.compose.ui.test.junit4.createComposeRule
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
import pt.walintel.ui.navigation.WishlistProductRoute
import pt.walintel.ui.navigation.WishlistRoute
import pt.walintel.ui.settings.staticSettingsScreens
import pt.walintel.ui.theme.ThemeMode

/** The product page with four stores (one to confirm, one failing to be read), dark and light. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h1700dp-xhdpi")
class ProductScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun productDark() = capture(ThemeMode.DARK, "wishlist_product_dark")

    @Test
    fun productLight() = capture(ThemeMode.LIGHT, "wishlist_product_light")

    private fun capture(mode: ThemeMode, name: String) {
        compose.setContent {
            WalIntelRoot(
                mode = mode,
                home = staticHome(),
                backStack = rememberNavBackStack(HomeRoute, WishlistRoute, WishlistProductRoute(1)),
                wishlist = staticWishlist(),
                wishlistList = staticWishlistList(),
                wishlistProduct = staticWishlistProduct(),
                settingsScreens = staticSettingsScreens(),
            )
        }
        compose.waitForIdle()
        captureScreen(name)
    }
}
