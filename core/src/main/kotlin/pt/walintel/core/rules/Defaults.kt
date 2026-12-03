package pt.walintel.core.rules

import pt.walintel.core.statement.TransactionKind

data class DefaultCategory(
    val key: String,
    val name: String,
    val icon: String,
    val colorIndex: Int,
    val type: CategoryType,
    val isBetting: Boolean = false,
)

private data class Seed(
    val key: String,
    val name: String,
    val icon: String,
    val type: CategoryType,
    val isBetting: Boolean = false,
)

private val seeds = listOf(
    Seed("groceries", "Supermercado", "shopping_cart", CategoryType.EXPENSE),
    Seed("meals", "Refeições", "restaurant", CategoryType.EXPENSE),
    Seed("clothing", "Roupa e ténis", "checkroom", CategoryType.EXPENSE),
    Seed("transport", "Transportes", "directions_car", CategoryType.EXPENSE),
    Seed("subscriptions", "Subscrições", "autorenew", CategoryType.EXPENSE),
    Seed("betting", "Apostas", "casino", CategoryType.EXPENSE, isBetting = true),
    Seed("football", "Futebol", "sports_soccer", CategoryType.EXPENSE),
    Seed("games_tech", "Jogos e tecnologia", "sports_esports", CategoryType.EXPENSE),
    Seed("leisure", "Lazer e saídas", "local_activity", CategoryType.EXPENSE),
    Seed("health", "Saúde", "medication", CategoryType.EXPENSE),
    Seed("home_bills", "Casa e contas", "home", CategoryType.EXPENSE),
    Seed("travel", "Viagens", "flight", CategoryType.EXPENSE),
    Seed("gifts", "Prendas", "redeem", CategoryType.EXPENSE),
    Seed("cash", "Dinheiro levantado", "local_atm", CategoryType.EXPENSE),
    Seed("bank_fees", "Banco e comissões", "account_balance", CategoryType.EXPENSE),
    Seed("other", "Outros", "category", CategoryType.EXPENSE),
    Seed("salary", "Ordenado", "work", CategoryType.INCOME),
    Seed("other_income", "Outras entradas", "savings", CategoryType.INCOME),
    Seed(MEAL_ALLOWANCE_KEY, "Subsídio de refeição", "restaurant", CategoryType.INCOME),
    Seed("own_transfers", "Transferências próprias", "sync_alt", CategoryType.NEUTRAL),
)

/** The category of the meal card loads that no rule catches (see the importer). */
const val MEAL_ALLOWANCE_KEY = "meal_allowance"

val defaultCategories: List<DefaultCategory> = seeds.mapIndexed { i, s ->
    DefaultCategory(s.key, s.name, s.icon, i % 12, s.type, s.isBetting)
}

/**
 * Default categories that came after the first release: the seeder also adds each one, once, to
 * installs seeded before it existed.
 */
val laterDefaultCategoryKeys: List<String> = listOf(MEAL_ALLOWANCE_KEY)

data class DefaultRule(
    val text: String,
    val categoryKey: String,
    val kind: TransactionKind? = null,
)

private fun rulesFor(key: String, vararg texts: String) = texts.map { DefaultRule(it, key) }

val defaultRules: List<DefaultRule> =
    rulesFor(
        "groceries", "CONTINENTE", "PINGO DOCE", "LIDL", "ALDI", "MINIPRECO", "INTERMARCHE",
        "AUCHAN", "MERCADONA", "LECLERC", "SPAR", "MEU SUPER",
    ) + rulesFor(
        "meals", "UBER EATS", "GLOVO", "BOLT FOOD", "MCDONALDS", "BURGER KING", "TELEPIZZA",
        "PIZZA HUT", "KFC", "PIZZARIA", "RESTAURANTE", "TABERNA", "CHURRASQUEIRA", "SUSHI",
        "PORTUGALIA",
    ) + rulesFor(
        "transport", "UBER TRIP", "UBER RIDES", "BOLT", "CP COMBOIOS", "METRO", "CARRIS",
        "FERTAGUS", "GALP", "REPSOL", "PRIO", "CEPSA", "VIA VERDE", "BRISA", "EMEL",
    ) + rulesFor(
        "clothing", "ZARA", "PULL", "BERSHKA", "STRADIVARIUS", "MASSIMO DUTTI", "H&M", "PRIMARK",
        "ADIDAS", "NIKE", "FOOT LOCKER", "FOOTDISTR", "SPORT ZONE", "SNIPES", "JD SPORTS",
        "DECATHLON", "TIFOSSI",
    ) + rulesFor(
        "subscriptions", "NETFLIX", "SPOTIFY", "DAZN", "HBO", "DISNEY", "PRIME VIDEO",
        "APPLE.COM", "YOUTUBE", "CLAUDE", "OPENAI",
    ) + rulesFor(
        "betting", "BETCLIC", "BETANO", "PLACARD", "SOLVERDE", "ESC ONLINE", "LEBULL", "BETWAY",
        "BWIN", "NOSSAAPOSTA",
    ) + rulesFor(
        "football", "BILHETIC", "BENFICA", "SPORTING", "ESTADIO",
    ) + rulesFor(
        "games_tech", "PCDIGA", "PCCOMPONENTES", "WORTEN", "FNAC", "MEDIA MARKT", "RADIO POPULA",
        "GLOBALDATA", "KAIZEN", "INSTANT GAM", "STEAM", "PLAYSTATION", "NINTENDO", "MICROSOFT",
        "BLIZZARD", "KINGUIN", "EPIC GAMES", "TEK4LIF",
    ) + rulesFor(
        "leisure", "CINEMA", "CINE", "UCI", "TICKETLINE", "BLUETICKET",
    ) + rulesFor(
        "health", "FARMACIA", "WELLS", "CLINICA", "HOSPITAL",
    ) + rulesFor(
        "home_bills", "IKEA", "LEROY MERLIN", "VODAFONE", "EDP", "ENDESA", "GOLDENERGY", "EPAL",
    ) + rulesFor(
        "travel", "RYANAIR", "EASYJET", "VUELING", "BOOKING", "AIRBNB", "HOTEL", "NH COLLECTIO",
    ) + listOf(
        DefaultRule("", "salary", TransactionKind.SALARY),
        DefaultRule("", "cash", TransactionKind.WITHDRAWAL),
        DefaultRule("", "bank_fees", TransactionKind.FEE),
    )
