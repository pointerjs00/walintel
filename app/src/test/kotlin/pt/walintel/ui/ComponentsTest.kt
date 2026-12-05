package pt.walintel.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import pt.walintel.ui.components.AmountText
import pt.walintel.ui.components.EmptyState
import pt.walintel.ui.components.EntryTile
import pt.walintel.ui.components.MiniBars
import pt.walintel.ui.components.RingTone
import pt.walintel.ui.components.SpotlightFamily
import pt.walintel.ui.components.SpotlightCard
import pt.walintel.ui.components.ringTone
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

    @Test
    fun ringToneThresholds() {
        assertEquals(RingTone.OK, ringTone(8_400, 10_000))
        assertEquals(RingTone.WARNING, ringTone(8_500, 10_000))
        assertEquals(RingTone.WARNING, ringTone(10_000, 10_000))
        assertEquals(RingTone.OVER, ringTone(10_001, 10_000))
        // Rounded down it is 100%, but it is over: the tone follows the money, not the percent.
        assertEquals(RingTone.OVER, ringTone(10_050, 10_000))
        assertEquals(RingTone.NEUTRAL, ringTone(12_000, null))
        assertEquals(RingTone.NEUTRAL, ringTone(12_000, 0))
    }

    @Test
    fun miniBarsExposeTheirDescriptionOnly() {
        compose.setContent {
            WalIntelTheme {
                MiniBars(
                    values = listOf(100, 250, 0),
                    labels = listOf("set", "out", "nov"),
                    highlightLast = true,
                    description = "x",
                    modifier = Modifier.testTag("bars"),
                )
            }
        }
        compose.onNodeWithTag("bars").assertContentDescriptionEquals("x")
        compose.onNodeWithText("nov").assertDoesNotExist()
    }

    @Test
    fun entryTileIsOneButtonWithTitleAndSummary() {
        var clicks = 0
        compose.setContent {
            WalIntelTheme {
                EntryTile(icon = "calendar_month", title = "Calendário", summary = "Sexta gastas mais", onClick = { clicks++ })
            }
        }
        compose.onNodeWithText("Calendário", useUnmergedTree = false)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .assertTextContains("Sexta gastas mais", substring = true)
            .performClick()
        assertEquals(1, clicks)
    }

    @Test
    fun spotlightCardIsAButtonOnlyWithAnAction() {
        var clicks = 0
        compose.setContent {
            WalIntelTheme {
                Column {
                    SpotlightCard(SpotlightFamily.AMBER, "Dica", "Dica clicável", "detalhe", onClick = { clicks++ })
                    SpotlightCard(SpotlightFamily.GREEN, "Saldo", "Só leitura", null, onClick = null)
                }
            }
        }
        compose.onNodeWithText("Dica clicável").assertHasClickAction().performClick()
        assertEquals(1, clicks)
        compose.onNodeWithText("Só leitura").assertHasNoClickAction()
    }
}
