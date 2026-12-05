package pt.walintel.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import androidx.compose.material3.Text
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberNavBackStack
import pt.walintel.ui.home.November
import pt.walintel.ui.home.staticHome
import pt.walintel.ui.navigation.CategoryDetailRoute
import pt.walintel.ui.navigation.HomeRoute
import pt.walintel.ui.navigation.PhoneReadRoute
import pt.walintel.ui.navigation.PhoneSearchRoute
import pt.walintel.ui.transactions.Groceries
import pt.walintel.ui.navigation.WalIntelRoot
import pt.walintel.ui.settings.staticSettingsScreens
import pt.walintel.ui.transactions.selectableTransactions
import pt.walintel.ui.transactions.staticTransactions
import androidx.compose.material3.Button
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import pt.walintel.core.tips.Tip
import pt.walintel.data.TransactionFilter
import pt.walintel.ui.analysis.staticAnalysis
import pt.walintel.ui.analysis.staticAnalysisPage
import pt.walintel.ui.navigation.AnalysisPage
import pt.walintel.ui.navigation.AnalysisPageRoute
import pt.walintel.ui.home.sampleHomeState
import pt.walintel.ui.home.fullHomeState
import pt.walintel.ui.navigation.AnalysisRoute
import pt.walintel.ui.navigation.RecapRoute
import pt.walintel.ui.navigation.TransactionsRoute
import pt.walintel.data.ServerConfig
import pt.walintel.platform.IncomingLink
import pt.walintel.ui.navigation.WishlistListRoute
import pt.walintel.ui.navigation.WishlistProductRoute
import pt.walintel.ui.navigation.WishlistRoute
import pt.walintel.ui.navigation.WishlistServerRoute
import pt.walintel.ui.wishlist.NoServer
import pt.walintel.ui.wishlist.SampleWishlist
import pt.walintel.ui.wishlist.sampleProduct
import pt.walintel.ui.wishlist.staticWishlist
import pt.walintel.ui.wishlist.staticWishlistList
import pt.walintel.ui.wishlist.staticWishlistProduct
import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class NavigationTest {
    private val October = YearMonth.of(2026, 10)

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    /** Início's header shows the month on screen. */
    private val HomeTitle = "Novembro 2026"

    private fun start() = compose.setContent {
        WalIntelRoot(
            home = staticHome(),
            transactions = staticTransactions(),
            analysis = staticAnalysis(),
            settingsScreens = staticSettingsScreens(),
        )
    }

    @Test
    fun startsOnHome() {
        start()
        compose.onNodeWithText(HomeTitle).assertIsDisplayed()
        transactionsTitle().assertDoesNotExist()
    }

    @Test
    fun tappingTransactionsShowsTransactionsScreen() {
        start()
        tab("Movimentos").performClick()
        transactionsTitle().assertIsDisplayed()
        compose.onNodeWithText(HomeTitle).assertDoesNotExist()
    }

    @Test
    fun settingsThenBackReturnsHome() {
        start()
        compose.onNodeWithContentDescription("Definições").performClick()
        compose.onNodeWithText("Definições").assertIsDisplayed()

        pressBack()

        compose.onNodeWithText(HomeTitle).assertIsDisplayed()
        compose.onNodeWithText("Definições").assertDoesNotExist()
    }

    @Test
    fun settingsOpensCategoriesRulesAndImportsAndBackReturnsToSettings() {
        start()
        compose.onNodeWithContentDescription("Definições").performClick()

        for ((row, unique) in listOf("Categorias" to "Despesas", "Regras" to "PINGO DOCE → Supermercado", "Importações" to "extrato_novembro.xlsx")) {
            compose.onNodeWithText(row).performScrollTo().performClick()
            compose.waitForIdle()
            compose.onNodeWithText(unique).assertIsDisplayed()
            compose.onNodeWithText("Aparência").assertDoesNotExist()

            pressBack()

            compose.onNodeWithText("Aparência").assertExists()
            compose.onNodeWithText(unique).assertDoesNotExist()
        }
    }

    @Test
    fun backFromTransactionsReturnsHome() {
        start()
        tab("Movimentos").performClick()
        transactionsTitle().assertIsDisplayed()

        pressBack()

        compose.onNodeWithText(HomeTitle).assertIsDisplayed()
        transactionsTitle().assertDoesNotExist()
        compose.activityRule.scenario.onActivity { assertFalse(it.isFinishing) }
    }

    @Test
    fun tabsDoNotPileUpSoBackOnHomeLeavesTheApp() {
        start()
        tab("Movimentos").performClick()
        tab("Início").performClick()
        compose.onNodeWithText(HomeTitle).assertIsDisplayed()

        pressBack()

        compose.activityRule.scenario.onActivity { assertTrue(it.isFinishing) }
    }

    @Test
    fun backWhileSelectingLeavesTheSelectionFirst() {
        compose.setContent {
            WalIntelRoot(home = staticHome(), transactions = selectableTransactions(), settingsScreens = staticSettingsScreens())
        }
        tab("Movimentos").performClick()
        compose.onNodeWithText("Pingo Doce M").performTouchInput { longClick() }
        compose.onNodeWithText("1 selecionado").assertIsDisplayed()

        pressBack()

        compose.onNodeWithText("1 selecionado").assertDoesNotExist()
        transactionsTitle().assertIsDisplayed()

        pressBack()

        compose.onNodeWithText(HomeTitle).assertIsDisplayed()
    }

    @Test
    fun aCategoryBarOpensTheCategoryDetail() {
        lateinit var backStack: NavBackStack<NavKey>
        compose.setContent {
            backStack = rememberNavBackStack(HomeRoute)
            WalIntelRoot(
                backStack = backStack,
                home = staticHome(),
                transactions = staticTransactions(),
                settingsScreens = staticSettingsScreens(),
                categoryDetail = { route, _, _ -> Text("Detalhe ${route.categoryId}") },
            )
        }

        // Scrolled into view it may sit under the bottom bar, so it is clicked through its action.
        compose.onNodeWithContentDescription("Supermercado, 23,50 €, 32%").performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()

        assertEquals(CategoryDetailRoute(Groceries.id, November), backStack.last())
        compose.onNodeWithText("Detalhe ${Groceries.id}").assertIsDisplayed()
    }

    @Test
    fun aRecentMovementOpensTheMonthsMovementsWithItsDetail() {
        lateinit var backStack: NavBackStack<NavKey>
        compose.setContent {
            backStack = rememberNavBackStack(HomeRoute)
            WalIntelRoot(
                backStack = backStack,
                home = staticHome(fullHomeState()),
                transactions = staticTransactions(),
                settingsScreens = staticSettingsScreens(),
            )
        }

        compose.onNode(hasContentDescription("Pingo Doce", substring = true)).performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()

        assertEquals(TransactionsRoute(TransactionFilter(month = November), openDetail = 1L), backStack.last())
    }

    @Test
    fun theBarHasThreeTabsAndBackFromAnalysisReturnsHome() {
        start()
        tab("Início").assertIsDisplayed()
        tab("Movimentos").assertIsDisplayed()
        tab("Análise").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Últimos 6 meses").assertExists()
        compose.onNodeWithText("Por categoria").assertDoesNotExist()

        pressBack()

        compose.onNodeWithText(HomeTitle).assertIsDisplayed()
        compose.onNodeWithText("Últimos 6 meses").assertDoesNotExist()
        compose.activityRule.scenario.onActivity { assertFalse(it.isFinishing) }
    }

    @Test
    fun aTipThatIsNotAboutACategoryOpensTheTipsPageOverAnalysisOnTheMonthOfHome() {
        lateinit var backStack: NavBackStack<NavKey>
        var analysisMonth: YearMonth? = null
        val tip = Tip.SmallSpendsTip(totalCents = 1_230, annualProjectionCents = 14_760, month = November)
        val state = sampleHomeState().let { s ->
            s.copy(pages = s.pages.mapValues { (_, page) -> page.copy(tip = tip) })
        }
        compose.setContent {
            backStack = rememberNavBackStack(HomeRoute)
            WalIntelRoot(
                backStack = backStack,
                home = { padding, nav ->
                    // Início reports the month on screen, as HomeDestination does.
                    LaunchedEffect(Unit) { nav.onMonthShown(November) }
                    staticHome(state)(padding, nav)
                },
                analysis = { padding, nav ->
                    analysisMonth = nav.month()
                    staticAnalysis()(padding, nav)
                },
                analysisPage = staticAnalysisPage(),
                settingsScreens = staticSettingsScreens(),
            )
        }

        // The tip is a card: tapping it is «Ver».
        compose.onNodeWithText("PEQUENOS GASTOS").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()

        assertEquals(listOf(HomeRoute, AnalysisRoute, AnalysisPageRoute(AnalysisPage.TIPS, November)), backStack.toList())

        pressBack()

        assertEquals(listOf(HomeRoute, AnalysisRoute), backStack.toList())
        assertEquals(November, analysisMonth)
    }

    @Test
    fun aDayOfTheCalendarOpensTheMovementsOnThatDay() {
        lateinit var backStack: NavBackStack<NavKey>
        val day = LocalDate.of(2026, 11, 10)
        compose.setContent {
            backStack = rememberNavBackStack(HomeRoute, AnalysisRoute as NavKey)
            WalIntelRoot(
                backStack = backStack,
                home = staticHome(),
                transactions = staticTransactions(),
                analysis = { _, nav ->
                    Button(onClick = { nav.openTransactions(TransactionFilter(month = November), day) }) { Text("Dia") }
                },
                settingsScreens = staticSettingsScreens(),
            )
        }

        compose.onNodeWithText("Dia").performClick()
        compose.waitForIdle()

        assertEquals(listOf(HomeRoute, TransactionsRoute(TransactionFilter(month = November), focusDay = day)), backStack.toList())
    }

    @Test
    fun aRecapRequestOpensItOnceWithoutTheBarAndBackReturns() {
        lateinit var backStack: NavBackStack<NavKey>
        var request by mutableStateOf<YearMonth?>(null)
        compose.setContent {
            backStack = rememberNavBackStack(HomeRoute)
            WalIntelRoot(
                backStack = backStack,
                home = staticHome(),
                settingsScreens = staticSettingsScreens(),
                recap = { route, _, _ -> Text("Resumo ${route.month}") },
                recapRequest = request,
                onRecapOpened = { request = null },
            )
        }
        tab("Início").assertIsDisplayed()

        request = November
        compose.waitForIdle()
        assertEquals(listOf(HomeRoute, RecapRoute(November)), backStack.toList())
        assertEquals(null, request)
        tab("Início").assertDoesNotExist()

        // Asked again while it is open (the same month or another): still only one.
        request = November
        compose.waitForIdle()
        request = October
        compose.waitForIdle()
        assertEquals(listOf(HomeRoute, RecapRoute(October)), backStack.toList())

        pressBack()
        assertEquals(listOf<NavKey>(HomeRoute), backStack.toList())
        compose.onNodeWithText(HomeTitle).assertIsDisplayed()
    }

    @Test
    fun theRecapOpensTheAnalysisOnItsMonth() {
        lateinit var backStack: NavBackStack<NavKey>
        compose.setContent {
            backStack = rememberNavBackStack(HomeRoute, RecapRoute(October) as NavKey)
            WalIntelRoot(
                backStack = backStack,
                home = staticHome(),
                analysis = { _, nav -> Text("Análise de ${nav.month()}") },
                settingsScreens = staticSettingsScreens(),
                recap = { route, _, nav -> Button(onClick = { nav.openAnalysis(route.month) }) { Text("Ver a análise") } },
            )
        }
        compose.onNodeWithText("Ver a análise").performClick()
        compose.waitForIdle()

        assertEquals(listOf(HomeRoute, AnalysisRoute), backStack.toList())
        compose.onNodeWithText("Análise de 2026-10").assertIsDisplayed()
    }

    @Test
    fun anEntryOfAnalysisPushesItsPageAndBackReturnsToTheOverviewOnTheSameMonth() {
        lateinit var backStack: NavBackStack<NavKey>
        var analysisMonth: YearMonth? = null
        compose.setContent {
            backStack = rememberNavBackStack(HomeRoute, AnalysisRoute as NavKey)
            WalIntelRoot(
                backStack = backStack,
                home = staticHome(),
                analysis = { padding, nav ->
                    analysisMonth = nav.month()
                    staticAnalysis()(padding, nav)
                },
                analysisPage = staticAnalysisPage(),
                settingsScreens = staticSettingsScreens(),
            )
        }

        compose.onNode(hasText("Fixos") and hasClickAction()).performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()

        assertEquals(listOf(HomeRoute, AnalysisRoute, AnalysisPageRoute(AnalysisPage.FIXED, November)), backStack.toList())
        // The page's back arrow shows, and the bar keeps Análise selected.
        compose.onNodeWithContentDescription("Voltar").assertIsDisplayed()
        tab("Análise").assertIsSelected()

        pressBack()

        assertEquals(listOf(HomeRoute, AnalysisRoute), backStack.toList())
        assertEquals(null, analysisMonth)
        compose.onNode(hasText("Fixos") and hasClickAction()).assertExists()
    }

    @Test
    fun acertosOfHomeOpensTheSettlePageOverAnalysisOnThatMonth() {
        lateinit var backStack: NavBackStack<NavKey>
        var analysisMonth: YearMonth? = null
        compose.setContent {
            backStack = rememberNavBackStack(HomeRoute)
            WalIntelRoot(
                backStack = backStack,
                home = { _, nav -> Button(onClick = { nav.openSettle(October) }) { Text("Acertar") } },
                analysis = { padding, nav ->
                    analysisMonth = nav.month()
                    staticAnalysis()(padding, nav)
                },
                analysisPage = staticAnalysisPage(),
                settingsScreens = staticSettingsScreens(),
            )
        }

        compose.onNodeWithText("Acertar").performClick()
        compose.waitForIdle()

        assertEquals(listOf(HomeRoute, AnalysisRoute, AnalysisPageRoute(AnalysisPage.SETTLE, October)), backStack.toList())

        pressBack()

        assertEquals(listOf(HomeRoute, AnalysisRoute), backStack.toList())
        assertEquals(October, analysisMonth)
    }

    @Test
    fun choosingAnotherTabFromAPageNeverStacksPages() {
        lateinit var backStack: NavBackStack<NavKey>
        compose.setContent {
            backStack = rememberNavBackStack(HomeRoute, AnalysisRoute as NavKey, AnalysisPageRoute(AnalysisPage.SPENDING, November) as NavKey)
            WalIntelRoot(
                backStack = backStack,
                home = staticHome(),
                transactions = staticTransactions(),
                analysis = staticAnalysis(),
                analysisPage = staticAnalysisPage(),
                settingsScreens = staticSettingsScreens(),
            )
        }

        tab("Movimentos").performClick()
        compose.waitForIdle()

        assertEquals(listOf(HomeRoute, TransactionsRoute()), backStack.toList())
    }

    @Test
    fun theAnalysisTabOnAPageGoesBackToTheOverview() {
        lateinit var backStack: NavBackStack<NavKey>
        compose.setContent {
            backStack = rememberNavBackStack(HomeRoute, AnalysisRoute as NavKey, AnalysisPageRoute(AnalysisPage.BALANCE, November) as NavKey)
            WalIntelRoot(
                backStack = backStack,
                home = staticHome(),
                analysis = staticAnalysis(),
                analysisPage = staticAnalysisPage(),
                settingsScreens = staticSettingsScreens(),
            )
        }

        tab("Análise").performClick()
        compose.waitForIdle()

        assertEquals(listOf(HomeRoute, AnalysisRoute), backStack.toList())
    }

    /** The Movimentos screen's own title (the bar's tab has the same text, but is selectable). */
    private fun startWishlist(
        vararg route: NavKey,
        link: IncomingLink? = null,
        onLinkHandled: () -> Unit = {},
        state: pt.walintel.ui.wishlist.WishlistUiState = SampleWishlist,
        linkState: androidx.compose.runtime.MutableState<IncomingLink?>? = null,
        onBackStack: (NavBackStack<NavKey>) -> Unit = {},
    ) = compose.setContent {
        val backStack = rememberNavBackStack(HomeRoute, *route)
        onBackStack(backStack)
        WalIntelRoot(
            backStack = backStack,
            home = staticHome(),
            wishlist = staticWishlist(state),
            wishlistList = staticWishlistList(state),
            wishlistProduct = staticWishlistProduct(),
            settingsScreens = staticSettingsScreens(),
            phoneRead = { _, _, _ -> Text("Atualizar preços") },
            incomingLink = linkState?.value ?: link,
            onIncomingLinkHandled = onLinkHandled,
        )
    }

    @Test
    fun theBarHasFourTabsAndWishlistCanBeSelected() {
        startWishlist()
        for (label in listOf("Início", "Movimentos", "Análise", "Wishlist")) tab(label).assertIsDisplayed()
        tab("Wishlist").assertIsNotSelected()
        tab("Wishlist").performClick()
        compose.waitForIdle()
        tab("Wishlist").assertIsSelected()
        tab("Início").assertIsNotSelected()
        compose.onNodeWithText("2 produtos · 189,98 €").assertIsDisplayed()
    }

    @Test
    fun anOpenListOrProductKeepsWishlistSelected() {
        startWishlist(WishlistRoute, WishlistListRoute(1))
        tab("Wishlist").assertIsSelected()
        compose.onNodeWithText("Teclado Exemplo K1").assertIsDisplayed()
    }

    @Test
    fun updatingPricesOpensWithoutTheBarAndClosesBack() {
        lateinit var backStack: NavBackStack<NavKey>
        compose.setContent {
            backStack = rememberNavBackStack(HomeRoute, WishlistRoute, PhoneReadRoute(listOf(4)))
            WalIntelRoot(
                backStack = backStack,
                home = staticHome(),
                wishlist = staticWishlist(SampleWishlist),
                phoneRead = { route, _, onClose ->
                    androidx.compose.material3.TextButton(onClick = onClose) {
                        androidx.compose.material3.Text("Leitura ${route.offerIds}")
                    }
                },
                settingsScreens = staticSettingsScreens(),
            )
        }
        compose.waitForIdle()
        compose.onNodeWithText("Wishlist").assertDoesNotExist()
        compose.onNodeWithText("Leitura [4]").performClick()
        compose.waitForIdle()
        assertEquals(listOf(HomeRoute, WishlistRoute), backStack.toList())
    }

    @Test
    fun searchingOnThePhoneOpensFromTheProductWithoutTheBarAndClosesBack() {
        lateinit var backStack: NavBackStack<NavKey>
        compose.setContent {
            backStack = rememberNavBackStack(HomeRoute, WishlistRoute, WishlistProductRoute(1))
            WalIntelRoot(
                backStack = backStack,
                home = staticHome(),
                wishlist = staticWishlist(SampleWishlist),
                wishlistProduct = staticWishlistProduct(sampleProduct().copy(searchStores = listOf("FNAC"))),
                phoneSearch = { route, _, onClose, _, _ ->
                    androidx.compose.material3.TextButton(onClick = onClose) {
                        androidx.compose.material3.Text("Pesquisa ${route.productId}")
                    }
                },
                settingsScreens = staticSettingsScreens(),
            )
        }
        compose.waitForIdle()
        compose.onNodeWithText("Procurar no telemóvel").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(PhoneSearchRoute(1), backStack.last())
        compose.onNodeWithText("Wishlist").assertDoesNotExist()
        compose.onNodeWithText("Pesquisa 1").performClick()
        compose.waitForIdle()
        assertEquals(listOf(HomeRoute, WishlistRoute, WishlistProductRoute(1)), backStack.toList())
    }

    @Test
    fun anOpenProductKeepsWishlistSelected() {
        startWishlist(WishlistRoute, WishlistProductRoute(1))
        tab("Wishlist").assertIsSelected()
        tab("Início").assertIsNotSelected()
    }

    @Test
    fun theWishlistTabGoesBackToTheListsFromAListAndTheListOpensFromACard() {
        lateinit var backStack: NavBackStack<NavKey>
        startWishlist(WishlistRoute) { backStack = it }
        compose.onNodeWithText("Computador").performClick()
        compose.waitForIdle()
        assertEquals(WishlistListRoute(1), backStack.last())
        compose.onNodeWithText("Teclado Exemplo K1").performClick()
        compose.waitForIdle()
        assertEquals(WishlistProductRoute(1), backStack.last())

        tab("Wishlist").performClick()
        compose.waitForIdle()
        assertEquals(listOf(HomeRoute, WishlistRoute), backStack.toList())
    }

    @Test
    fun withoutAServerTheButtonOpensTheServerSettings() {
        lateinit var backStack: NavBackStack<NavKey>
        startWishlist(WishlistRoute, state = NoServer) { backStack = it }
        compose.onNodeWithText("Definições do servidor").performClick()
        compose.waitForIdle()
        assertEquals(WishlistServerRoute(), backStack.last())
    }

    @Test
    fun aSharedLinkOpensTheWishlistWithTheAddSheetOnIt() {
        lateinit var backStack: NavBackStack<NavKey>
        var handled = 0
        startWishlist(link = IncomingLink.SharedUrl("https://loja-exemplo.pt/p/1"), onLinkHandled = { handled++ }) { backStack = it }
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Adicionar produto")).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(listOf(HomeRoute, WishlistRoute), backStack.toList())
        assertEquals(1, handled)
        tab("Wishlist").assertIsSelected()
    }

    /** «Partilhar → WalIntel» while «Procurar noutras lojas» is on top: the link goes to that screen. */
    @Test
    fun aSharedLinkWhileSearchingGoesToTheSearchNotToTheAddSheet() {
        lateinit var backStack: NavBackStack<NavKey>
        var handled = 0
        val received = mutableListOf<Pair<Long, String>>()
        val link = mutableStateOf<IncomingLink?>(IncomingLink.SharedUrl("https://www.worten.pt/p/teclado-exemplo-k1"))
        compose.setContent {
            backStack = rememberNavBackStack(HomeRoute, WishlistRoute, WishlistProductRoute(7), PhoneSearchRoute(7))
            WalIntelRoot(
                backStack = backStack,
                home = staticHome(),
                wishlist = staticWishlist(SampleWishlist),
                wishlistProduct = staticWishlistProduct(),
                phoneSearch = { route, _, _, sharedUrl, onSharedUrlHandled ->
                    androidx.compose.runtime.LaunchedEffect(sharedUrl) {
                        if (sharedUrl != null) {
                            received += route.productId to sharedUrl
                            onSharedUrlHandled()
                        }
                    }
                    Text("Pesquisa ${route.productId}")
                },
                settingsScreens = staticSettingsScreens(),
                incomingLink = link.value,
                onIncomingLinkHandled = { handled++; link.value = null },
            )
        }
        compose.waitForIdle()
        assertEquals(listOf(7L to "https://www.worten.pt/p/teclado-exemplo-k1"), received)
        assertEquals(1, handled)
        assertEquals(listOf(HomeRoute, WishlistRoute, WishlistProductRoute(7), PhoneSearchRoute(7)), backStack.toList())
        compose.onNodeWithText("Adicionar produto").assertDoesNotExist()
        compose.onNodeWithText("Pesquisa 7").assertIsDisplayed()

        // The search closed: a link shared afterwards opens the add sheet as before.
        compose.runOnIdle { backStack.removeLastOrNull() }
        link.value = IncomingLink.SharedUrl("https://loja-exemplo.pt/p/1")
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Adicionar produto")).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(listOf(HomeRoute, WishlistRoute), backStack.toList())
        assertEquals(1, received.size)
    }

    @Test
    fun aSharedLinkWithoutAServerOpensTheSetupStateInstead() {
        startWishlist(link = IncomingLink.SharedUrl("https://loja-exemplo.pt/p/1"), state = NoServer)
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Configura o servidor da wishlist")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Adicionar produto").assertDoesNotExist()
    }

    @Test
    fun aPairingLinkOpensTheServerSettingsFilledIn() {
        lateinit var backStack: NavBackStack<NavKey>
        var handled = 0
        startWishlist(
            link = IncomingLink.Pairing(ServerConfig("https://pi.exemplo.ts.net", "abc123")),
            onLinkHandled = { handled++ },
        ) { backStack = it }
        compose.waitForIdle()
        assertEquals(WishlistServerRoute("https://pi.exemplo.ts.net", "abc123"), backStack.last())
        assertEquals(1, handled)
    }

    @Test
    fun aNotificationOpensItsProductOverTheWishlistTab() {
        lateinit var backStack: NavBackStack<NavKey>
        startWishlist(link = IncomingLink.Product(5)) { backStack = it }
        compose.waitForIdle()
        assertEquals(listOf(HomeRoute, WishlistRoute, WishlistProductRoute(5)), backStack.toList())
        tab("Wishlist").assertIsSelected()
    }

    /** The widget or the reminder tapped again while «Atualizar preços» is open: still only one. */
    @Test
    fun aPhoneReadLinkOpensTheUpdateScreenOnce() {
        lateinit var backStack: NavBackStack<NavKey>
        val link = mutableStateOf<IncomingLink?>(IncomingLink.PhoneRead)
        startWishlist(linkState = link, onLinkHandled = { link.value = null }) { backStack = it }
        compose.waitForIdle()
        assertEquals(listOf(HomeRoute, PhoneReadRoute()), backStack.toList())
        compose.onNodeWithText("Atualizar preços").assertIsDisplayed()

        link.value = IncomingLink.PhoneRead
        compose.waitForIdle()
        assertEquals(listOf(HomeRoute, PhoneReadRoute()), backStack.toList())
        assertEquals(null, link.value)
    }

    @Test
    fun anInvalidPairingLinkSaysSo() {
        lateinit var backStack: NavBackStack<NavKey>
        var handled = 0
        // Like MainActivity: handling the link clears it, which changes the effect's key.
        var link by mutableStateOf<IncomingLink?>(IncomingLink.InvalidPairing)
        compose.setContent {
            val stack = rememberNavBackStack(HomeRoute)
            backStack = stack
            WalIntelRoot(
                backStack = stack,
                home = staticHome(),
                wishlist = staticWishlist(SampleWishlist),
                wishlistList = staticWishlistList(SampleWishlist),
                wishlistProduct = staticWishlistProduct(),
                settingsScreens = staticSettingsScreens(),
                incomingLink = link,
                onIncomingLinkHandled = { handled++; link = null },
            )
        }
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Ligação inválida")).fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
        compose.onNodeWithText("Ligação inválida").assertIsDisplayed()
        assertEquals(1, handled)
        assertTrue(backStack.none { it is WishlistServerRoute })
    }

    @Test
    fun theFailingStoreNotificationOpensTheServerSettings() {
        lateinit var backStack: NavBackStack<NavKey>
        startWishlist(link = IncomingLink.OpenServer) { backStack = it }
        compose.waitForIdle()
        assertEquals(WishlistServerRoute(), backStack.last())
    }

    private fun transactionsTitle() = compose.onNode(hasText("Movimentos") and !isSelectable())

    /** A tab of the bottom bar: its label is in the item, which is selectable. */
    private fun tab(label: String) = compose.onNode(hasText(label) and isSelectable())

    @Test
    fun theBarShowsEveryLabelAndMarksTheActiveTab() {
        start()
        tab("Início").assertIsDisplayed().assertIsSelected()
        tab("Movimentos").assertIsDisplayed().assertIsNotSelected()
        tab("Análise").assertIsDisplayed()

        tab("Movimentos").performClick()
        compose.waitForIdle()

        tab("Movimentos").assertIsDisplayed().assertIsSelected()
        tab("Início").assertIsDisplayed().assertIsNotSelected()
        tab("Análise").assertIsDisplayed().assertIsNotSelected()
    }

    @Test
    fun analysisHasNoSettingsButton() {
        start()
        tab("Análise").performClick()
        compose.waitForIdle()

        compose.onNodeWithText("Últimos 6 meses").assertExists()
        compose.onNodeWithContentDescription("Definições").assertDoesNotExist()
    }

    private fun pressBack() {
        compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }
}
