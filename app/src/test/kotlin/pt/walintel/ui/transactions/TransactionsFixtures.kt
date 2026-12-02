package pt.walintel.ui.transactions

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import pt.walintel.core.rules.CategoryType
import pt.walintel.core.statement.TransactionKind
import pt.walintel.data.db.CategoryEntity
import pt.walintel.data.db.TransactionEntity
import pt.walintel.data.db.TransactionWithCategory
import pt.walintel.data.testTransaction
import pt.walintel.ui.navigation.TransactionsRoute
import java.time.Clock
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset

// Synthetic data only: invented merchants and people.

internal val Today: LocalDate = LocalDate.of(2026, 11, 29)

internal val FixedClock: Clock = Clock.fixed(Today.atTime(12, 0).toInstant(ZoneOffset.UTC), ZoneOffset.UTC)

internal fun category(id: Long, name: String, icon: String, colorIndex: Int, type: CategoryType = CategoryType.EXPENSE) =
    CategoryEntity(id = id, name = name, icon = icon, colorIndex = colorIndex, type = type, sortOrder = id.toInt())

internal val Groceries = category(1, "Supermercado", "shopping_cart", 2)
internal val Restaurants = category(2, "Restaurantes", "restaurant", 5)
internal val Salary = category(3, "Ordenado", "payments", 0, CategoryType.INCOME)
internal val Sports = category(4, "Desporto", "sports_soccer", 8)

internal fun tx(
    id: Long,
    day: LocalDate,
    merchant: String,
    amountCents: Long,
    categoryId: Long? = null,
    kind: TransactionKind = TransactionKind.PURCHASE,
    counterparty: String? = null,
    description: String = "COMPRA $merchant",
    orderInDay: Int = 0,
): TransactionEntity = testTransaction(
    description = description,
    amountCents = amountCents,
    bookingDate = day,
    orderInDay = orderInDay,
    merchant = merchant,
    counterparty = counterparty,
    categoryId = categoryId,
).copy(id = id, kind = kind)

/** Three days of movements, newest first (the order the repository returns). */
internal fun sampleItems(): List<TransactionWithCategory> {
    val categories = listOf(Groceries, Restaurants, Salary, Sports).associateBy { it.id }
    return listOf(
        tx(1, Today, "PINGO DOCE M", -2_350, Groceries.id, orderInDay = 2),
        tx(2, Today, "CAFE CENTRAL", -180, orderInDay = 1),
        tx(
            3, Today.minusDays(1), "FULANO DE TAL", 5_000,
            kind = TransactionKind.TRANSFER_IN,
            counterparty = "Fulano de Tal",
            description = "IPS/RXX-Fulano de Tal",
            orderInDay = 1,
        ),
        tx(4, Today.minusDays(1), "TASCA DO BAIRRO", -1_240, Restaurants.id),
        tx(
            5, Today.minusDays(3), "EMPRESA FICTICIA LDA", 145_000, Salary.id,
            kind = TransactionKind.SALARY,
            counterparty = "EMPRESA FICTICIA LDA",
            description = "ORDENADO EMPRESA FICTICIA LDA",
            orderInDay = 1,
        ),
        tx(
            6, Today.minusDays(3), "CLUBE VILA", -3_500, Sports.id,
            kind = TransactionKind.DIRECT_DEBIT,
            counterparty = "CLUBE VILA",
            description = "DD-PT12345-CLUBE VILA",
        ),
    ).map { TransactionWithCategory(it, it.categoryId?.let(categories::get)) }
}

internal val SampleCategories = listOf(Groceries, Restaurants, Salary, Sports)

/** The movements screen showing [state], with no view model (so no Hilt), for shell tests. */
internal fun staticTransactions(
    selection: Set<Long> = emptySet(),
    state: (TransactionsRoute) -> TransactionsUiState = { TransactionsUiState(filter = it.filter, today = Today, loaded = true) },
): @Composable (TransactionsRoute, PaddingValues) -> Unit = { route, padding ->
    TransactionsScreen(
        state = state(route),
        contentPadding = padding,
        onQueryChange = {},
        onToggleUncategorized = {},
        onCategory = {},
        onMonth = {},
        onDirection = {},
        onClearFilters = {},
        onImport = {},
        onOpen = {},
        selection = selection,
    )
}

/** The movements screen with the sample list and a selection kept here, for shell tests of back. */
internal fun selectableTransactions(): @Composable (TransactionsRoute, PaddingValues) -> Unit = { route, padding ->
    var selection by remember { mutableStateOf(emptySet<Long>()) }
    TransactionsScreen(
        state = TransactionsUiState(
            groups = groupByDay(sampleItems()),
            filter = route.filter,
            months = listOf(YearMonth.of(2026, 11)),
            categories = SampleCategories,
            today = Today,
            loaded = true,
        ),
        contentPadding = padding,
        onQueryChange = {},
        onToggleUncategorized = {},
        onCategory = {},
        onMonth = {},
        onDirection = {},
        onClearFilters = {},
        onImport = {},
        onOpen = {},
        selection = selection,
        onStartSelection = { selection = selection + it },
        onToggleSelection = { selection = if (it in selection) selection - it else selection + it },
        onClearSelection = { selection = emptySet() },
    )
}
