package pt.walintel.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import pt.walintel.R
import pt.walintel.ui.components.AmountText
import pt.walintel.ui.components.EmptyState
import pt.walintel.ui.components.NavItem
import pt.walintel.ui.components.WalIntelNavBar
import pt.walintel.ui.theme.WalIntelTheme
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
class ComponentsTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun amountTextShowsFormattedEuros() {
        compose.setContent {
            WalIntelTheme { AmountText(cents = 116800, style = MaterialTheme.typography.displaySmall) }
        }
        compose.waitForIdle()
        compose.onNodeWithText("1.168,00 €").assertIsDisplayed()
    }

    @Test
    fun amountTextShowsZero() {
        compose.setContent {
            WalIntelTheme { AmountText(cents = 0, style = MaterialTheme.typography.displaySmall) }
        }
        compose.waitForIdle()
        compose.onNodeWithText("0,00 €").assertIsDisplayed()
    }

    @Test
    fun navBarTapOnSecondItemSelectsIndexOne() {
        val selections = mutableListOf<Int>()
        compose.setContent {
            WalIntelTheme {
                WalIntelNavBar(
                    items = listOf(
                        NavItem("home", R.string.nav_home),
                        NavItem("receipt_long", R.string.nav_transactions),
                    ),
                    selected = 0,
                    onSelect = { selections += it },
                )
            }
        }
        compose.onNodeWithContentDescription("Movimentos").performClick()
        assertEquals(listOf(1), selections)
    }

    @Test
    fun emptyStateShowsTitleTextAndAction() {
        compose.setContent {
            WalIntelTheme {
                EmptyState(
                    icon = "inbox",
                    title = "Nada por aqui",
                    text = "Importa um extrato para começar.",
                    action = { Text("Importar") },
                )
            }
        }
        compose.onNodeWithText("Nada por aqui").assertIsDisplayed()
        compose.onNodeWithText("Importa um extrato para começar.").assertIsDisplayed()
        compose.onNodeWithText("Importar").assertIsDisplayed()
    }
}
