package pt.walintel.ui.transactions

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import pt.walintel.core.analysis.MonthTotal
import pt.walintel.core.rules.CategoryType
import pt.walintel.core.rules.RuleField
import pt.walintel.core.rules.RuleOrigin
import pt.walintel.core.rules.RuleSuggestion
import pt.walintel.core.statement.Account
import pt.walintel.core.statement.TransactionKind
import pt.walintel.data.db.PersonEntity
import pt.walintel.data.db.RuleEntity
import pt.walintel.data.db.TransactionWithCategory
import pt.walintel.ui.captureScreen
import pt.walintel.ui.components.personRuleText
import pt.walintel.ui.categories.CategoryDraft
import pt.walintel.ui.categories.CategoryEditor
import pt.walintel.ui.theme.ThemeMode
import pt.walintel.ui.theme.WalIntelTheme
import java.time.YearMonth

/** The movement detail, the category picker and the rule question, as they open on a phone. */
@OptIn(ExperimentalMaterial3Api::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h860dp-xhdpi")
class DetailScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    // Synthetic: an invented person.
    private val transfer = TransactionWithCategory(
        tx(
            7, Today.minusDays(1), "FULANO DE TAL", -4_250, Restaurants.id,
            kind = TransactionKind.TRANSFER_OUT,
            counterparty = "Fulano de Tal",
            description = "TRF IMEDIATA Fulano de Tal",
        ).copy(
            categoryManual = true,
            note = "Jantar de anos",
            balanceAfterCents = 123_456,
            beneficiaryName = "FULANO DE TAL",
            reference = "JANTAR",
        ),
        Restaurants,
    )

    private val purchase = TransactionWithCategory(tx(8, Today, "CAFE CENTRAL", -180), null)

    @Test
    fun detailDark() = capture(ThemeMode.DARK, "transaction_detail_dark") { Detail(transfer) }

    @Test
    fun detailLight() = capture(ThemeMode.LIGHT, "transaction_detail_light") { Detail(transfer) }

    /** A meal card purchase: «Conta» and the balance the app adds up. */
    @Test
    fun detailCardDark() = capture(ThemeMode.DARK, "transaction_detail_card_dark") { Detail(cardPurchase) }

    @Test
    fun detailCardLight() = capture(ThemeMode.LIGHT, "transaction_detail_card_light") { Detail(cardPurchase) }

    private val cardPurchase = TransactionWithCategory(
        tx(9, Today, "CANTINA EXEMPLO", -900, Restaurants.id)
            .copy(account = Account.MEAL_CARD, balanceAfterCents = 7_500),
        Restaurants,
    )

    // A shop the user goes to often, categorized by a rule (invented).
    private val bakery = TransactionWithCategory(tx(15, Today, "PADARIA AURORA", -1_240, Groceries.id), Groceries)

    private val bakeryRule = RuleEntity(
        id = 7, text = "PADARIA", field = RuleField.MERCHANT, kind = null, categoryId = Groceries.id,
        priority = 10, origin = RuleOrigin.LEARNED, createdAt = 0,
    )

    private val bakeryHistory = listOf(2_150L, 1_830L, 0L, 2_640L, 1_990L, 3_120L).mapIndexed { i, cents ->
        MonthTotal(YearMonth.from(Today).minusMonths(5L - i), cents)
    }

    /** By a rule, with the shop's last six months: «Regra: …» and «Nesta loja». */
    @Test
    fun detailShopDark() = capture(ThemeMode.DARK, "transaction_detail_shop_dark") {
        Detail(bakery, person = PersonInfo.OfferPurchase, rule = bakeryRule, history = bakeryHistory, thisMonth = 3 to 3_120L)
    }

    @Test
    fun detailShopLight() = capture(ThemeMode.LIGHT, "transaction_detail_shop_light") {
        Detail(bakery, person = PersonInfo.OfferPurchase, rule = bakeryRule, history = bakeryHistory, thisMonth = 3 to 3_120L)
    }

    @Test
    fun detailUncategorizedDark() = capture(ThemeMode.DARK, "transaction_detail_uncategorized_dark") { Detail(purchase) }

    @Test
    fun pickerDark() = capture(ThemeMode.DARK, "transaction_category_picker_dark") { Picker() }

    @Test
    fun pickerLight() = capture(ThemeMode.LIGHT, "transaction_category_picker_light") { Picker() }

    @Test
    fun questionDark() = capture(ThemeMode.DARK, "transaction_rule_question_dark") {
        RuleQuestionDialog(
            question = RuleQuestion(8, Groceries.id, Groceries.name, RuleSuggestion("CAFE CENTRAL", RuleField.MERCHANT), 3),
            onAlways = {},
            onOnlyThis = {},
            onDismiss = {},
        )
    }

    // A dinner split with an invented friend.
    private val dinner = TransactionWithCategory(
        tx(9, Today.minusDays(11), "TASCA FICTICIA", -8_000, Restaurants.id).copy(categoryManual = true),
        Restaurants,
    )

    private val received = TransactionWithCategory(
        tx(
            10, Today.minusDays(9), "FULANO DE TAL", 6_000,
            kind = TransactionKind.TRANSFER_IN,
            counterparty = "Fulano de Tal",
            description = "IPS/RXX-Fulano de Tal",
        ),
        null,
    )

    private val linked = TransactionWithCategory(
        received.transaction.copy(categoryId = Restaurants.id, categoryManual = true),
        Restaurants,
    )

    @Test
    fun refundQuestionDark() = capture(ThemeMode.DARK, "refund_question_dark") { Detail(received, RefundInfo.Ask) }

    @Test
    fun refundQuestionLight() = capture(ThemeMode.LIGHT, "refund_question_light") { Detail(received, RefundInfo.Ask) }

    @Test
    fun refundLinkedDark() = capture(ThemeMode.DARK, "refund_linked_dark") {
        Detail(linked, RefundInfo.RefundOf(dinner.transaction))
    }

    // A shop's refund, not a transfer (invented reference).
    private val voucher = TransactionWithCategory(
        tx(
            13, Today.minusDays(2), "MB CREDIT VOUCHER", 6_490,
            kind = TransactionKind.OTHER,
            description = "MB CREDIT VOUCHER 1234567/00",
        ),
        null,
    )

    private val voucherByRule = TransactionWithCategory(voucher.transaction.copy(categoryId = Sports.id), Sports)

    private val voucherByHand = TransactionWithCategory(
        voucher.transaction.copy(categoryId = Sports.id, categoryManual = true),
        Sports,
    )

    @Test
    fun voucherQuestionDark() = capture(ThemeMode.DARK, "refund_voucher_question_dark") { Detail(voucher, RefundInfo.Ask) }

    @Test
    fun voucherQuestionLight() = capture(ThemeMode.LIGHT, "refund_voucher_question_light") { Detail(voucher, RefundInfo.Ask) }

    @Test
    fun linkRowDark() = capture(ThemeMode.DARK, "refund_link_row_dark") { Detail(voucherByRule, RefundInfo.Link) }

    @Test
    fun linkRowManualLight() = capture(ThemeMode.LIGHT, "refund_link_row_manual_light") {
        Detail(voucherByHand, RefundInfo.Link)
    }

    private val split = RefundInfo.Split(paidCents = 8_000, receivedCents = 6_000, shareCents = 2_000, credits = listOf(received.transaction))

    @Test
    fun refundSplitDark() = capture(ThemeMode.DARK, "refund_split_dark") { Detail(dinner, split) }

    @Test
    fun refundSplitLight() = capture(ThemeMode.LIGHT, "refund_split_light") { Detail(dinner, split) }

    @Test
    fun refundSurplusDark() = capture(ThemeMode.DARK, "refund_surplus_dark") {
        val other = tx(16, Today.minusDays(8), "SICRANO EXEMPLO", 2_500, kind = TransactionKind.TRANSFER_IN, counterparty = "Sicrano Exemplo")
        Detail(
            dinner,
            RefundInfo.Split(paidCents = 8_000, receivedCents = 8_500, shareCents = -500, credits = listOf(received.transaction, other)),
        )
    }

    /** The longest message of a bulk categorization, with its action. */
    @Test
    fun bulkLinkedSnackbarDark() = capture(ThemeMode.DARK, "selection_linked_snackbar_dark") {
        val snackbar = remember { SnackbarHostState() }
        val message = bulkMessage(LocalResources.current, count = 12, linkedSkipped = 2, ruleLearned = false).orEmpty()
        LaunchedEffect(Unit) { snackbar.showSnackbar(message, actionLabel = "Desfazer", duration = SnackbarDuration.Indefinite) }
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) { SnackbarHost(snackbar) }
    }

    /** «Nova» from «É rendimento»: no type to choose. */
    @Test
    fun incomeCategoryEditorDark() = capture(ThemeMode.DARK, "refund_income_category_dark") {
        CategoryEditor(
            initial = CategoryDraft(type = CategoryType.INCOME),
            existing = SampleCategories,
            onSave = {},
            onDismiss = {},
            typeLocked = true,
        )
    }

    // Invented people.
    private val mae = PersonEntity(id = 1, name = "Mãe")
    private val people = listOf(mae, PersonEntity(id = 2, name = "Pai"), PersonEntity(id = 3, name = "INÊS EXEMPLO"))

    private val shared = TransactionWithCategory(
        tx(14, Today.minusDays(1), "MERCADO FICTICIO", -5_000, Groceries.id).copy(personId = mae.id, personShareCents = 3_000),
        Groceries,
    )

    /** A purchase 30,00 € of it the Mãe's: whose, her part, «Mudar parte» and «Já não é de ninguém». */
    @Test
    fun personShareDark() = capture(ThemeMode.DARK, "person_detail_share_dark") {
        Detail(shared, person = PersonInfo.Purchase(mae, shareCents = 3_000, amountCents = 5_000))
    }

    @Test
    fun personShareLight() = capture(ThemeMode.LIGHT, "person_detail_share_light") {
        Detail(shared, person = PersonInfo.Purchase(mae, shareCents = 3_000, amountCents = 5_000))
    }

    /** An uncategorized credit: «De onde vem isto?» and «Pagamento de…». */
    @Test
    fun personOfferPaymentDark() = capture(ThemeMode.DARK, "person_detail_payment_offer_dark") {
        Detail(received, RefundInfo.Ask, person = PersonInfo.OfferPayment)
    }

    /** A payment from the Mãe: no refund question. */
    @Test
    fun personPaymentDark() = capture(ThemeMode.DARK, "person_detail_payment_dark") {
        Detail(received.copy(transaction = received.transaction.copy(personId = mae.id)), person = PersonInfo.Payment(mae))
    }

    @Test
    fun personOfferPurchaseLight() = capture(ThemeMode.LIGHT, "person_detail_offer_light") {
        Detail(purchase, person = PersonInfo.OfferPurchase)
    }

    @Test
    fun personPickerDark() = capture(ThemeMode.DARK, "person_picker_dark") {
        PersonPickerSheet(people = people, selectedId = mae.id, onPick = {}, onNew = {}, onDismiss = {})
    }

    @Test
    fun personPickerLight() = capture(ThemeMode.LIGHT, "person_picker_light") {
        PersonPickerSheet(people = people, selectedId = null, onPick = {}, onNew = {}, onDismiss = {})
    }

    @Test
    fun personNameDark() = capture(ThemeMode.DARK, "person_new_dark") { PersonNameDialog(onCreate = {}, onDismiss = {}) }

    @Test
    fun personRuleQuestionDark() = capture(ThemeMode.DARK, "person_rule_question_dark") {
        RuleQuestionDialog(
            title = "Sempre que vier de Fulano de Tal?",
            text = personRuleText("Fulano de Tal", "Mãe"),
            onlyLabel = "Só esta",
            onAlways = {},
            onOnly = {},
            onDismiss = {},
        )
    }

    @Test
    fun refundSheetDark() = capture(ThemeMode.DARK, "refund_sheet_dark") { Candidates() }

    @Test
    fun refundSheetLight() = capture(ThemeMode.LIGHT, "refund_sheet_light") { Candidates() }

    @Composable
    private fun Candidates() = RefundSheet(
        candidates = listOf(
            purchase,
            transfer,
            TransactionWithCategory(tx(11, Today.minusDays(3), "LOJA FICTICIA DE ARTIGOS DE DESPORTO", -123_450, Sports.id), Sports),
            dinner,
            TransactionWithCategory(tx(12, Today.minusDays(12), "PINGO DOCE M", -2_350, Groceries.id), Groceries),
        ),
        today = Today,
        onPick = {},
        onDismiss = {},
    )

    @Composable
    private fun Detail(
        item: TransactionWithCategory,
        refund: RefundInfo? = null,
        person: PersonInfo? = null,
        rule: RuleEntity? = null,
        history: List<MonthTotal>? = null,
        thisMonth: Pair<Int, Long>? = null,
    ) = TransactionDetailSheet(
        item = item,
        today = Today,
        onNoteChange = {},
        onCategory = {},
        onReset = {},
        onDismiss = {},
        refund = refund,
        person = person,
        rule = rule,
        merchantHistory = history,
        merchantThisMonth = thisMonth,
    )

    @Composable
    private fun Picker() =
        CategoryPickerSheet(categories = SampleCategories, selectedId = Restaurants.id, onPick = {}, onNew = {}, onDismiss = {})

    private fun capture(mode: ThemeMode, name: String, content: @Composable () -> Unit) {
        compose.setContent {
            WalIntelTheme(mode) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background))
                content()
            }
        }
        compose.waitForIdle()
        captureScreen(name)
    }
}
