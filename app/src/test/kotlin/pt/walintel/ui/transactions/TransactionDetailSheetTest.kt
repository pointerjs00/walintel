package pt.walintel.ui.transactions

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pt.walintel.core.analysis.MonthTotal
import pt.walintel.core.rules.RuleField
import pt.walintel.core.rules.RuleOrigin
import pt.walintel.core.statement.TransactionKind
import pt.walintel.data.db.PersonEntity
import pt.walintel.data.db.RuleEntity
import pt.walintel.data.db.TransactionWithCategory
import pt.walintel.ui.theme.WalIntelTheme
import java.time.YearMonth
import kotlin.test.assertEquals

/** The redesigned detail sheet on its own, with invented movements. */
@OptIn(ExperimentalMaterial3Api::class)
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w400dp-h2400dp")
class TransactionDetailSheetTest {
    @get:Rule
    val compose = createComposeRule()

    private val bakery = TransactionWithCategory(
        tx(1, Today, "PADARIA AURORA", -1_250, Groceries.id).copy(reference = "REF 12345"),
        Groceries,
    )

    private val voucher = TransactionWithCategory(
        tx(2, Today, "MB CREDIT VOUCHER", 6_490, Sports.id, kind = TransactionKind.OTHER),
        Sports,
    )

    private fun show(
        item: TransactionWithCategory,
        refund: RefundInfo? = null,
        person: PersonInfo? = null,
        rule: RuleEntity? = null,
        history: List<MonthTotal>? = null,
        thisMonth: Pair<Int, Long>? = null,
        onUnlink: () -> Unit = {},
        onUnlinkCredit: (Long) -> Unit = {},
        onChangeShare: () -> Unit = {},
        onClearPerson: () -> Unit = {},
        onOpenRule: (Long) -> Unit = {},
        onSeeMerchant: (String) -> Unit = {},
        onCategory: () -> Unit = {},
        onRefund: () -> Unit = {},
        onPerson: () -> Unit = {},
    ) {
        compose.setContent {
            WalIntelTheme {
                TransactionDetailSheet(
                    item = item,
                    today = Today,
                    onNoteChange = {},
                    onCategory = onCategory,
                    onReset = {},
                    onDismiss = {},
                    refund = refund,
                    onRefund = onRefund,
                    onUnlink = onUnlink,
                    onUnlinkCredit = onUnlinkCredit,
                    person = person,
                    onPerson = onPerson,
                    onChangeShare = onChangeShare,
                    onClearPerson = onClearPerson,
                    rule = rule,
                    merchantHistory = history,
                    merchantThisMonth = thisMonth,
                    onOpenRule = onOpenRule,
                    onSeeMerchant = onSeeMerchant,
                )
            }
        }
        compose.waitForIdle()
    }

    private fun gone(text: String) = compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isEmpty()

    @Test
    fun moreDetailsStartsClosedAndOpensOnATap() {
        show(bakery)
        // The essentials are there from the start.
        compose.onNodeWithText("Descrição original").assertExists()
        compose.onNodeWithText("Saldo após").assertExists()
        compose.onNodeWithText("Referência").assertDoesNotExist()

        compose.onNodeWithText("Mais detalhes").performScrollTo().performClick()

        compose.onNodeWithText("Referência").assertExists()
        compose.onNodeWithText("REF 12345").assertExists()
        compose.onNodeWithText("Tipo").assertExists()
    }

    @Test
    fun moreDetailsSaysItsStateToScreenReadersAndItChangesOnClick() {
        show(bakery)

        val more = compose.onNodeWithText("Mais detalhes").performScrollTo()
        more.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Recolhido"))
        more.performClick()
        more.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Expandido"))
        more.performClick()
        more.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Recolhido"))
    }

    @Test
    fun aCreditOffersToLink() {
        var linked = 0
        show(voucher, refund = RefundInfo.Link, onRefund = { linked++ })
        compose.onNodeWithText("Ligar a uma despesa").performScrollTo().performClick()
        assertEquals(1, linked)
    }

    @Test
    fun aDebitDoesNotOfferToLink() {
        show(bakery, person = PersonInfo.OfferPurchase)
        assert(gone("Ligar a uma despesa"))
        compose.onNodeWithText("É de outra pessoa").assertExists()
    }

    @Test
    fun theActionsListChangesTheCategoryAndSeesTheShop() {
        var categories = 0
        var merchant: String? = null
        show(bakery, onCategory = { categories++ }, onSeeMerchant = { merchant = it })

        compose.onNodeWithText("Mudar categoria").performScrollTo().performClick()
        compose.onNodeWithText("Ver todos nesta loja").performScrollTo().performClick()

        assertEquals(1, categories)
        assertEquals("Padaria Aurora", merchant)
    }

    @Test
    fun aSplitPurchaseShowsTheOwnPartAndKeepsChangeAndClear() {
        val mae = PersonEntity(id = 1, name = "Mãe")
        var changed = 0
        var cleared = 0
        show(
            bakery.copy(transaction = bakery.transaction.copy(personId = mae.id, personShareCents = 750)),
            person = PersonInfo.Purchase(mae, shareCents = 750, amountCents = 1_250),
            onChangeShare = { changed++ },
            onClearPerson = { cleared++ },
        )

        compose.onNodeWithText("A tua parte").assertExists()
        compose.onNodeWithText("Parte de Mãe").assertExists()
        assert(gone("Falta receber"))
        compose.onNodeWithText("Mudar parte").performScrollTo().performClick()
        compose.onNodeWithText("Já não é de ninguém").performScrollTo().performClick()
        assertEquals(1, changed)
        assertEquals(1, cleared)
        // Already someone's: not offered again.
        assert(gone("É de outra pessoa"))
    }

    @Test
    fun anExpenseWithRefundsShowsItsPartAndUnlinksEachCredit() {
        val credit = tx(
            9, Today, "FULANO DE TAL", 600,
            kind = TransactionKind.TRANSFER_IN,
            counterparty = "Fulano de Tal",
        )
        var unlinked: Long? = null
        show(
            bakery,
            refund = RefundInfo.Split(paidCents = 1_250, receivedCents = 600, shareCents = 650, credits = listOf(credit)),
            onUnlinkCredit = { unlinked = it },
        )

        compose.onNodeWithText("A tua parte").assertExists()
        compose.onNodeWithText("Fulano de Tal").assertExists()
        compose.onNode(hasText("Desligar") and hasClickAction()).performScrollTo().performClick()
        assertEquals(9L, unlinked)
    }

    @Test
    fun aLinkedCreditUnlinks() {
        var unlinked = 0
        show(voucher, refund = RefundInfo.RefundOf(bakery.transaction), onUnlink = { unlinked++ })

        compose.onNodeWithText("Desligar").performScrollTo().performClick()
        assertEquals(1, unlinked)
        // Its category is the expense's.
        assert(gone("Mudar categoria"))
    }

    @Test
    fun theRuleSaysWhichAndOpensItsEditor() {
        val rule = RuleEntity(
            id = 42, text = "PADARIA", field = RuleField.MERCHANT, kind = null, categoryId = Groceries.id,
            priority = 10, origin = RuleOrigin.MANUAL, createdAt = 0,
        )
        var opened: Long? = null
        show(bakery, rule = rule, onOpenRule = { opened = it })

        compose.onNodeWithText("Regra: «PADARIA» → Supermercado").assertIsDisplayed()
        compose.onNodeWithText("Editar").performScrollTo().performClick()
        assertEquals(42L, opened)
    }

    @Test
    fun theShopHistoryShowsThisMonth() {
        val history = (5 downTo 0).map { MonthTotal(YearMonth.of(2026, 11).minusMonths(it.toLong()), if (it % 2 == 0) 1_000L else 0L) }
        show(bakery, history = history, thisMonth = 2 to 1_000L)

        compose.onNodeWithText("Nesta loja").assertExists()
        compose.onNodeWithText("2× este mês · 10,00 €").assertExists()
    }

    @Test
    fun withoutHistoryThereIsNoShopBlock() {
        show(bakery)
        assert(gone("Nesta loja"))
        assert(gone("Regra:"))
    }
}
