package pt.walintel.ui.rules

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pt.walintel.core.rules.RuleField
import pt.walintel.core.statement.TransactionKind
import pt.walintel.ui.settings.DefaultCategoryEntities
import pt.walintel.ui.settings.SampleRuleRows
import pt.walintel.ui.theme.WalIntelTheme
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w400dp-h1600dp")
class RulesScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val saved = mutableListOf<RuleDraft>()

    private fun show(editRuleId: Long? = null) = compose.setContent {
        WalIntelTheme {
            RulesScreen(
                state = RulesUiState(SampleRuleRows, DefaultCategoryEntities, loaded = true),
                contentPadding = PaddingValues(),
                onBack = {},
                onSave = { saved += it },
                onDelete = {},
                editRuleId = editRuleId,
            )
        }
    }

    /** From a movement's «Editar»: the Regras open with that rule's editor. */
    @Test
    fun aRuleAskedForOpensWithItsEditor() {
        show(editRuleId = 103)
        compose.waitUntilAtLeastOneExists(hasText("Editar regra"))
        compose.onNode(hasSetTextAction() and hasText("PINGO DOCE")).assertIsDisplayed()
    }

    @Test
    fun aRuleThatIsGoneOpensNoEditor() {
        show(editRuleId = 999)
        compose.waitForIdle()
        compose.onNodeWithText("Editar regra").assertDoesNotExist()
        compose.onNodeWithText("Nova regra").assertIsDisplayed()
    }

    @Test
    fun kindRulesReadByTheirKind() {
        show()
        compose.onNodeWithText("Ordenados → Ordenado").assertIsDisplayed()
        compose.onNodeWithText("Levantamentos → Dinheiro levantado").assertIsDisplayed()
        compose.onNodeWithText("UBER (Compras) → Transportes").assertIsDisplayed()
    }

    @Test
    fun aKindOnlyRuleCanBeSavedAndKeepsItsVisibleKind() {
        show()
        compose.onNodeWithText("Ordenados → Ordenado").performClick()
        compose.waitUntilAtLeastOneExists(hasText("Texto (opcional)"))
        compose.onNodeWithContentDescription("Tirar o tipo Ordenados").assertIsDisplayed()

        compose.onNodeWithText("Gravar").assertIsEnabled().performClick()
        compose.waitForIdle()

        val ordenado = DefaultCategoryEntities.single { it.name == "Ordenado" }.id
        assertEquals(listOf(RuleDraft(106, "", RuleField.MERCHANT, ordenado, TransactionKind.SALARY)), saved)
    }

    @Test
    fun clearingTheKindMakesTheTextRequired() {
        show()
        compose.onNodeWithText("Ordenados → Ordenado").performClick()
        compose.waitUntilAtLeastOneExists(hasText("Texto (opcional)"))

        compose.onNodeWithContentDescription("Tirar o tipo Ordenados").performClick()

        compose.onNodeWithText("Texto").assertIsDisplayed()
        compose.onNodeWithText("Gravar").assertIsNotEnabled()
        compose.onNode(hasSetTextAction()).performTextInput("ordenado empresa")
        compose.onNodeWithText("Gravar").assertIsEnabled()
    }

    @Test
    fun theSameTextFieldAndKindAsAnotherRuleIsRefused() {
        show()
        compose.onNodeWithText("Nova regra").performClick()
        compose.waitUntilAtLeastOneExists(hasText("Gravar"))

        compose.onNode(hasSetTextAction()).performTextInput("pingo doce")

        compose.onNodeWithText("Já tens uma regra igual.").assertIsDisplayed()
        compose.onNodeWithText("Gravar").assertIsNotEnabled()
    }
}
