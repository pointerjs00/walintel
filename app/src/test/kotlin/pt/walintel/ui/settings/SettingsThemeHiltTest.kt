package pt.walintel.ui.settings

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import pt.walintel.MainActivity
import pt.walintel.data.SettingsRepository
import pt.walintel.ui.theme.ThemeMode
import javax.inject.Inject
import kotlin.test.assertEquals

/**
 * The production path for the theme: MainActivity reads `SettingsRepository.themeMode`, and
 * choosing «Claro» in Definições stores LIGHT and repaints the app on the light background.
 */
@OptIn(ExperimentalTestApi::class)
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = HiltTestApplication::class, qualifiers = "w400dp-h860dp")
class SettingsThemeHiltTest {
    @get:Rule(order = 0)
    val hilt = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Inject lateinit var settings: SettingsRepository

    @Before
    fun setUp() = hilt.inject()

    /** A pixel of the window's background, left of the content's 16 dp margin. */
    private fun backgroundPixel(): Color {
        val image = compose.onRoot().captureToImage().toPixelMap()
        return image[2, image.height / 2]
    }

    @Test
    fun choosingLightStoresItAndRepaintsTheBackground() {
        // The splash holds the first frame until the saved theme is read.
        compose.waitUntilAtLeastOneExists(hasContentDescription("Definições"), timeoutMillis = 5_000)
        assertEquals(Color(0xFF0B0D12), backgroundPixel())

        compose.onNodeWithContentDescription("Definições").performClick()
        compose.waitUntilAtLeastOneExists(hasText("Claro"), timeoutMillis = 5_000)
        compose.onNodeWithText("Claro").performClick()
        compose.waitForIdle()

        // The write goes through DataStore on its own thread.
        assertEquals(ThemeMode.LIGHT, runBlocking { withTimeout(5_000) { settings.themeMode.first { it == ThemeMode.LIGHT } } })
        compose.waitForIdle()
        assertEquals(Color(0xFFF5F6FA), backgroundPixel())
    }
}
