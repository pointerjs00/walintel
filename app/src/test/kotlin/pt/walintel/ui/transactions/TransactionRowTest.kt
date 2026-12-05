package pt.walintel.ui.transactions

import android.app.Application
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pt.walintel.core.statement.Account
import pt.walintel.data.db.TransactionWithCategory
import pt.walintel.ui.theme.WalIntelTheme

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w400dp-h860dp")
class TransactionRowTest {
    @get:Rule
    val compose = createComposeRule()

    private fun show(item: TransactionWithCategory) {
        compose.setContent {
            WalIntelTheme { TransactionRow(item, day = "hoje", onClick = {}) }
        }
    }

    @Test
    fun uncategorizedRowSaysPorClassificar() {
        show(TransactionWithCategory(tx(1, Today, "CAFE CENTRAL", -180), null))
        compose.onNodeWithText("Por classificar").assertIsDisplayed()
    }

    @Test
    fun mealCardRowShowsTheAccountTag() {
        val item = TransactionWithCategory(
            tx(2, Today, "CANTINA EXEMPLO", -900, Restaurants.id).copy(account = Account.MEAL_CARD),
            Restaurants,
        )
        show(item)
        compose.onNodeWithText("Cartão refeição").assertIsDisplayed()
        // Screen readers get the row's description, so it must name the account too.
        compose.onNode(
            SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("Cantina Exemplo, Restaurantes, -9,00 €, hoje, Cartão refeição")),
        ).assertExists()
    }

    @Test
    fun currentAccountRowHasNoAccountTag() {
        show(TransactionWithCategory(tx(3, Today, "PINGO DOCE M", -2_350, Groceries.id), Groceries))
        compose.onNodeWithText("Cartão refeição").assertDoesNotExist()
    }
}
