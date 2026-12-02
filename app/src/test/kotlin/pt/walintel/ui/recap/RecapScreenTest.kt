package pt.walintel.ui.recap

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnySibling
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pt.walintel.analysis.AnalysisInputs
import pt.walintel.analysis.MonthAnalysis
import pt.walintel.analysis.computeAnalysis
import pt.walintel.core.format.formatEuros
import pt.walintel.core.tips.TipThresholds
import pt.walintel.data.db.TransactionEntity
import pt.walintel.data.testTransaction
import pt.walintel.ui.analysis.sampleAnalysis
import pt.walintel.ui.settings.DefaultCategoryEntities
import pt.walintel.ui.theme.WalIntelTheme
import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.assertEquals

internal val RecapNovember: YearMonth = YearMonth.of(2026, 11)

/** The recap of [sampleAnalysis], with the month closed unless [needsImport]. */
internal fun sampleRecapState(needsImport: Boolean = false): RecapUiState {
    val analysis = sampleAnalysis()
    return RecapUiState(RecapNovember, analysis.copy(recap = analysis.recap.copy(needsImport = needsImport)))
}

/** November over [transactions] only, with no fixed cost confirmed. */
internal fun recapAnalysisOf(vararg transactions: TransactionEntity): MonthAnalysis = computeAnalysis(
    RecapNovember,
    AnalysisInputs(
        transactions = transactions.mapIndexed { i, t -> t.copy(id = i + 1L) },
        categories = DefaultCategoryEntities,
        budgets = emptyMap(),
        links = emptyMap(),
        recurringStates = emptyMap(),
        dismissed = emptySet(),
        thresholds = TipThresholds(),
    ),
)

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w400dp-h860dp")
class RecapScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private var closed = 0
    private var analysisOpened = 0
    private var imports = 0

    private fun start(state: RecapUiState) = compose.setContent {
        WalIntelTheme {
            RecapScreen(state, PaddingValues(), onClose = { closed++ }, onSeeAnalysis = { analysisOpened++ }, onImport = { imports++ })
        }
    }

    private fun next() {
        compose.onNodeWithText("Seguinte").performClick()
        compose.waitForIdle()
    }

    /** The sentence shows in the card titled [card] (the pager may keep its neighbours too). */
    private fun assertNoMovementsIn(card: String) = compose.onNode(
        hasText("Ainda não há movimentos de novembro.") and hasAnySibling(hasText(card)),
        useUnmergedTree = true,
    ).assertIsDisplayed()

    @Test
    fun advancesThroughTheFourCardsAndOpensTheAnalysis() {
        start(sampleRecapState())
        compose.onNodeWithText("Como correu novembro").assertIsDisplayed()
        compose.onNodeWithText("Entrou").assertIsDisplayed()
        compose.onNodeWithText("Saiu").assertIsDisplayed()
        compose.onNodeWithText("Sobrou").assertIsDisplayed()
        compose.onNodeWithContentDescription("Cartão 1 de 4").assertExists()

        // Tapping the card advances too.
        compose.onNodeWithText("Como correu novembro").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("A maior subida").assertIsDisplayed()
        compose.onNodeWithContentDescription("Cartão 2 de 4").assertExists()

        next()
        compose.onNodeWithText("Onde mais gastaste").assertIsDisplayed()

        next()
        compose.onNodeWithText("Pequenos e fixos").assertIsDisplayed()
        compose.onNodeWithContentDescription("Cartão 4 de 4").assertExists()
        compose.onNodeWithText("Seguinte").assertDoesNotExist()
        assertEquals(0, analysisOpened)

        compose.onNodeWithText("Ver a análise").performClick()
        assertEquals(1, analysisOpened)
        assertEquals(0, closed)
    }

    @Test
    fun theNumbersRollToTheMonthsTotals() {
        val state = sampleRecapState()
        start(state)
        compose.waitForIdle()
        compose.onNodeWithText(formatEuros(state.analysis!!.recap.inCents)).assertIsDisplayed()
        compose.onNodeWithText(formatEuros(state.analysis.recap.outCents)).assertIsDisplayed()
        compose.onNodeWithText(formatEuros(state.analysis.recap.savedCents)).assertIsDisplayed()
        compose.onNodeWithText("Importa o extrato", substring = true).assertDoesNotExist()
    }

    @Test
    fun closeLeaves() {
        start(sampleRecapState())
        compose.onNodeWithContentDescription("Fechar").performClick()
        assertEquals(1, closed)
    }

    @Test
    fun anUnfinishedMonthAsksForTheStatementAboveTheNumbers() {
        start(sampleRecapState(needsImport = true))
        compose.onNodeWithText("Importa o extrato para fechar novembro.").assertIsDisplayed()
        compose.onNodeWithText("Entrou").assertIsDisplayed()
        assertEquals(0, imports)
    }

    @Test
    fun theRequestForTheStatementOpensTheFilePicker() {
        start(sampleRecapState(needsImport = true))
        compose.onNode(hasText("Importa o extrato para fechar novembro.") and hasClickAction()).performClick()
        assertEquals(1, imports)
        // It opens the picker and does not advance the card.
        compose.onNodeWithContentDescription("Cartão 1 de 4").assertExists()
    }

    @Test
    fun anIncompletePreviousMonthIsNotComparedWith() {
        // October starts on the 20th: the history begins partway through it.
        start(
            RecapUiState(
                RecapNovember,
                recapAnalysisOf(
                    testTransaction(amountCents = -4_000, bookingDate = LocalDate.of(2026, 10, 20), categoryId = 1),
                    testTransaction(amountCents = -9_000, bookingDate = LocalDate.of(2026, 11, 30), categoryId = 1),
                ),
            ),
        )
        next()
        compose.onNodeWithText("Outubro não está completo, não há com que comparar.").assertIsDisplayed()
    }

    @Test
    fun cardsWithoutDataSaySoInsteadOfZeros() {
        // One uncategorized purchase over the small limit, and no October to compare with.
        start(RecapUiState(RecapNovember, recapAnalysisOf(testTransaction(amountCents = -4_000, bookingDate = LocalDate.of(2026, 11, 30)))))
        next()
        compose.onNodeWithText("Sem movimentos de outubro, não há com que comparar.").assertIsDisplayed()
        next()
        compose.onNodeWithText("As despesas de novembro ainda não têm categoria.").assertIsDisplayed()
        next()
        compose.onNodeWithText("Nenhuma compra até 5,00 € em novembro.").assertIsDisplayed()
        compose.onNodeWithText("Ainda não há pagamentos fixos detetados.").assertIsDisplayed()
        compose.onNodeWithText("0,00", substring = true).assertDoesNotExist()
    }

    @Test
    fun aMonthWithoutMovementsShowsNoZeros() {
        start(RecapUiState(RecapNovember, recapAnalysisOf(testTransaction(bookingDate = LocalDate.of(2026, 10, 12)))))
        compose.onNodeWithText("Importa o extrato para fechar novembro.").assertIsDisplayed()
        assertNoMovementsIn("Como correu novembro")
        compose.onNodeWithText("Entrou").assertDoesNotExist()
        next()
        compose.onNodeWithText("Nenhuma subida", substring = true).assertDoesNotExist()
        assertNoMovementsIn("A maior subida")
        next()
        compose.onNodeWithText("Sem despesas", substring = true).assertDoesNotExist()
        assertNoMovementsIn("Onde mais gastaste")
        next()
        compose.onNodeWithText("Nenhuma compra", substring = true).assertDoesNotExist()
        assertNoMovementsIn("Pequenos e fixos")
    }

    @Test
    fun aFailedAnalysisSaysSoAndCanBeClosed() {
        start(RecapUiState(RecapNovember, failed = true))
        compose.onNodeWithText("Não consegui calcular a análise. Tenta outra vez daqui a pouco.").assertIsDisplayed()
        compose.onNodeWithContentDescription("Fechar").performClick()
        assertEquals(1, closed)
    }
}
