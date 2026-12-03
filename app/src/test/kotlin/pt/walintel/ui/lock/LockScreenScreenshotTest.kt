package pt.walintel.ui.lock

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import pt.walintel.ui.captureScreen
import pt.walintel.ui.theme.ThemeMode
import pt.walintel.ui.theme.WalIntelTheme

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h860dp-xhdpi")
class LockScreenScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private fun capture(mode: ThemeMode, name: String, error: String? = null) {
        compose.setContent {
            WalIntelTheme(mode) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    LockScreen(onUnlock = {}, error = error)
                }
            }
        }
        compose.waitForIdle()
        captureScreen(name)
    }

    @Test
    fun dark() = capture(ThemeMode.DARK, "lock_dark")

    @Test
    fun lightWithAnError() = capture(ThemeMode.LIGHT, "lock_light_error", error = "Demasiadas tentativas. Tenta mais tarde.")
}
