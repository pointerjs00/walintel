package pt.walintel.ui.settings

import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import pt.walintel.ui.theme.WalIntelTheme
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
class AppLockSwitchTest {
    @get:Rule
    val compose = createComposeRule()

    private var turnedOn = 0
    private var askedToTurnOff = 0

    private fun show(checked: Boolean, available: Boolean) = compose.setContent {
        WalIntelTheme {
            AppLockSwitchRow(
                checked = checked,
                available = available,
                onTurnOn = { turnedOn++ },
                onRequestTurnOff = { askedToTurnOff++ },
            )
        }
    }

    private fun row() = compose.onNode(isToggleable())

    @Test
    fun turningItOffOnlyAsks() {
        show(checked = true, available = true)
        row().assertIsOn().performClick()
        assertEquals(1, askedToTurnOff)
        assertEquals(0, turnedOn)
    }

    @Test
    fun turningItOnIsImmediate() {
        show(checked = false, available = true)
        row().performClick()
        assertEquals(1, turnedOn)
    }

    @Test
    fun withoutAScreenLockItIsOffDisabledAndSaysWhy() {
        show(checked = false, available = false)
        compose.onNodeWithText("Define um bloqueio de ecrã no telemóvel para usar isto", useUnmergedTree = true).assertExists()
        row().assertIsOff().assertIsNotEnabled().performClick()
        assertEquals(0, turnedOn)
        assertEquals(0, askedToTurnOff)
    }
}
