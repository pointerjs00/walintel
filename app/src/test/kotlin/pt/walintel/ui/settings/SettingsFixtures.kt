package pt.walintel.ui.settings

import androidx.compose.runtime.Composable
import pt.walintel.core.rules.CategoryType
import pt.walintel.core.rules.PRIORITY_DEFAULT
import pt.walintel.core.rules.PRIORITY_LEARNED
import pt.walintel.core.rules.RuleField
import pt.walintel.core.rules.RuleOrigin
import pt.walintel.core.rules.defaultCategories
import pt.walintel.core.statement.TransactionKind
import pt.walintel.data.CategoryUsage
import pt.walintel.data.db.CategoryEntity
import pt.walintel.data.db.RuleEntity
import pt.walintel.ui.categories.CategoriesScreen
import pt.walintel.ui.categories.CategoriesUiState
import pt.walintel.ui.categories.CategoryGroup
import pt.walintel.ui.categories.PendingDelete
import pt.walintel.ui.navigation.CategoriesRoute
import pt.walintel.ui.navigation.ImportsRoute
import pt.walintel.ui.navigation.RulesRoute
import pt.walintel.ui.navigation.SettingsScreens
import pt.walintel.ui.navigation.WishlistServerRoute
import pt.walintel.ui.recap.RecapSwitchRow
import pt.walintel.ui.rules.RuleRow
import pt.walintel.ui.rules.RulesScreen
import pt.walintel.ui.rules.RulesUiState
import pt.walintel.ui.theme.ThemeMode
import java.time.LocalDate

// Synthetic data only.

/** The default categories as stored, with ids 1..n in their default order. */
internal val DefaultCategoryEntities: List<CategoryEntity> = defaultCategories.mapIndexed { i, c ->
    CategoryEntity(
        id = i + 1L,
        name = c.name,
        icon = c.icon,
        colorIndex = c.colorIndex,
        type = c.type,
        sortOrder = i,
        isBetting = c.isBetting,
    )
}

internal fun categoriesState(
    categories: List<CategoryEntity> = DefaultCategoryEntities,
    pendingDelete: PendingDelete? = null,
) = CategoriesUiState(
    groups = CategoryType.entries.map { t -> CategoryGroup(t, categories.filter { it.type == t }) },
    pendingDelete = pendingDelete,
    loaded = true,
)

internal fun pendingDeleteOf(name: String, transactions: Int, rules: Int) =
    PendingDelete(DefaultCategoryEntities.first { it.name == name }, CategoryUsage(transactions, rules))

private fun category(name: String) = DefaultCategoryEntities.first { it.name == name }

private fun rule(
    id: Long,
    text: String,
    category: String,
    origin: RuleOrigin,
    field: RuleField = RuleField.MERCHANT,
    kind: TransactionKind? = null,
) =
    RuleEntity(
        id = id,
        text = text,
        field = field,
        kind = kind,
        categoryId = category(category).id,
        priority = if (origin == RuleOrigin.DEFAULT) PRIORITY_DEFAULT else PRIORITY_LEARNED,
        origin = origin,
        createdAt = 0,
    )

internal val SampleRuleRows: List<RuleRow> = listOf(
    RuleRow(rule(101, "PASTELARIA AVENIDA", "Refeições", RuleOrigin.LEARNED), category("Refeições"), 7),
    RuleRow(rule(102, "FULANO DE TAL", "Transferências próprias", RuleOrigin.MANUAL, RuleField.COUNTERPARTY), category("Transferências próprias"), 3),
    RuleRow(rule(103, "PINGO DOCE", "Supermercado", RuleOrigin.DEFAULT), category("Supermercado"), 12),
    RuleRow(rule(104, "CONTINENTE", "Supermercado", RuleOrigin.DEFAULT), category("Supermercado"), 1),
    RuleRow(rule(105, "NETFLIX", "Subscrições", RuleOrigin.DEFAULT), category("Subscrições"), 0),
    // The seeded kind-only rules (empty text) and a rule with both text and kind.
    RuleRow(rule(106, "", "Ordenado", RuleOrigin.DEFAULT, kind = TransactionKind.SALARY), category("Ordenado"), 2),
    RuleRow(rule(107, "", "Dinheiro levantado", RuleOrigin.DEFAULT, kind = TransactionKind.WITHDRAWAL), category("Dinheiro levantado"), 4),
    RuleRow(rule(108, "UBER", "Transportes", RuleOrigin.MANUAL, kind = TransactionKind.PURCHASE), category("Transportes"), 5),
)

internal val SampleImports: List<ImportRow> = listOf(
    ImportRow(2, "extrato_novembro.xlsx", LocalDate.of(2026, 12, 1), added = 48, duplicates = 12),
    ImportRow(1, "extrato_outubro.xlsx", LocalDate.of(2026, 11, 2), added = 1, duplicates = 0),
)

/** «Servidor da wishlist» with a saved server, 7 days of reads and one store failing since 3 Dec. */
internal fun connectedServerState() = WishlistServerUiState(
    url = "https://walintel.exemplo.ts.net",
    token = "codigo-de-teste",
    configured = true,
    status = ServerStatus.Connected("0.6.0"),
    health = listOf(
        StoreHealthRow("PCDiga", ok = 41, reads = 42, failingSince = null),
        StoreHealthRow("Loja Exemplo", ok = 12, reads = 28, failingSince = LocalDate.of(2026, 12, 3)),
    ),
)

/** Definições and its screens with fixed states, for tests without Hilt. */
internal fun staticSettingsScreens(
    settings: SettingsUiState = SettingsUiState(themeMode = ThemeMode.DARK, importCount = SampleImports.size),
    categories: CategoriesUiState = categoriesState(),
    rules: RulesUiState = RulesUiState(SampleRuleRows, DefaultCategoryEntities, loaded = true),
    imports: ImportsUiState = ImportsUiState(SampleImports, loaded = true),
    wishlistServer: WishlistServerUiState = connectedServerState(),
    onThemeMode: (ThemeMode) -> Unit = {},
    onCheckUpdates: () -> Unit = {},
    recapSwitch: @Composable () -> Unit = { RecapSwitchRow(checked = true, onCheckedChange = {}) },
    appLockSwitch: @Composable () -> Unit = {
        AppLockSwitchRow(checked = true, available = true, onTurnOn = {}, onRequestTurnOff = {})
    },
) = SettingsScreens(
    settings = { padding, onBack, open ->
        SettingsScreen(
            state = settings,
            contentPadding = padding,
            versionName = "0.1.0",
            onBack = onBack,
            onThemeMode = onThemeMode,
            onOpenCategories = { open(CategoriesRoute) },
            onOpenRules = { open(RulesRoute()) },
            onOpenImports = { open(ImportsRoute) },
            onOpenWishlistServer = { open(WishlistServerRoute()) },
            onCheckUpdates = onCheckUpdates,
            recapSwitch = recapSwitch,
            appLockSwitch = appLockSwitch,
        )
    },
    categories = { padding, onBack ->
        CategoriesScreen(
            categories, padding, onBack,
            onSave = {}, onReorder = {}, onRequestDelete = {}, onCancelDelete = {}, onConfirmDelete = {},
            onSetBudget = { _, _ -> }, onRemoveBudget = {},
        )
    },
    rules = { padding, editRuleId, onBack ->
        RulesScreen(rules, padding, onBack, onSave = {}, onDelete = {}, editRuleId = editRuleId)
    },
    imports = { padding, onBack -> ImportsScreen(imports, padding, onBack) },
    wishlistServer = { padding, _, _, onBack ->
        WishlistServerScreen(wishlistServer, padding, onBack, onUrl = {}, onToken = {}, onTest = {}, onDisconnect = {})
    },
)
