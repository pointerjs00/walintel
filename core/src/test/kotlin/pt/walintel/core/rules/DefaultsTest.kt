package pt.walintel.core.rules

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import pt.walintel.core.statement.TransactionKind
import pt.walintel.core.statement.parseDescription
import pt.walintel.core.text.normalize

class DefaultsTest {
    @Test
    fun keysAreUnique() {
        assertEquals(defaultCategories.size, defaultCategories.map { it.key }.toSet().size)
    }

    @Test
    fun rulesPointToExistingKeys() {
        val keys = defaultCategories.map { it.key }.toSet()
        assertTrue(defaultRules.all { it.categoryKey in keys })
    }

    @Test
    fun ruleTextsAreNormalized() {
        for (r in defaultRules) assertEquals(normalize(r.text), r.text, r.text)
    }

    @Test
    fun categoriesFollowDesign() {
        val e = CategoryType.EXPENSE
        val expected = listOf(
            Triple("Supermercado", "shopping_cart", e), Triple("Refeições", "restaurant", e),
            Triple("Roupa e ténis", "checkroom", e), Triple("Transportes", "directions_car", e),
            Triple("Subscrições", "autorenew", e), Triple("Apostas", "casino", e),
            Triple("Futebol", "sports_soccer", e), Triple("Jogos e tecnologia", "sports_esports", e),
            Triple("Lazer e saídas", "local_activity", e), Triple("Saúde", "medication", e),
            Triple("Casa e contas", "home", e), Triple("Viagens", "flight", e),
            Triple("Prendas", "redeem", e), Triple("Dinheiro levantado", "local_atm", e),
            Triple("Banco e comissões", "account_balance", e), Triple("Outros", "category", e),
            Triple("Ordenado", "work", CategoryType.INCOME),
            Triple("Outras entradas", "savings", CategoryType.INCOME),
            Triple("Subsídio de refeição", "restaurant", CategoryType.INCOME),
            Triple("Transferências próprias", "sync_alt", CategoryType.NEUTRAL),
        )
        assertEquals(expected, defaultCategories.map { Triple(it.name, it.icon, it.type) })
        assertEquals(listOf("Apostas"), defaultCategories.filter { it.isBetting }.map { it.name })
        defaultCategories.forEachIndexed { i, c -> assertEquals(i % 12, c.colorIndex) }
    }

    @Test
    fun mealAllowanceIsADefaultAddedLater() {
        assertEquals("Subsídio de refeição", defaultCategories.single { it.key == MEAL_ALLOWANCE_KEY }.name)
        assertEquals(listOf(MEAL_ALLOWANCE_KEY), laterDefaultCategoryKeys)
        assertTrue(defaultRules.none { it.categoryKey in laterDefaultCategoryKeys })
    }

    private fun realRules(): List<RuleSpec> {
        val ids = defaultCategories.mapIndexed { i, c -> c.key to (i + 1L) }.toMap()
        return defaultRules.mapIndexed { i, r ->
            RuleSpec(i + 1L, r.text, RuleField.MERCHANT, r.kind, ids.getValue(r.categoryKey), PRIORITY_DEFAULT)
        }.sortedForMatching()
    }

    private fun keyOf(description: String, amount: Long): String? {
        val id = categoryFor(parseDescription(description, amount), normalize(description), realRules())
        return defaultCategories.getOrNull(((id ?: return null) - 1).toInt())?.key
    }

    @Test
    fun realDefaultRulesCategorize() {
        assertEquals("meals", keyOf("COMPRA UBER    EATS 1/1", -500))
        assertEquals("transport", keyOf("COMPRA UBER    TRIP 1/1", -500))
        assertEquals("salary", keyOf("ORDENADOS -X", 100000))
        assertEquals("betting", keyOf("IPS/R1-Betclic", 1000))
        assertEquals("cash", keyOf("LEVANT ATM", -2000))
    }

    @Test
    fun typeRulesHaveEmptyText() {
        val byKind = defaultRules.filter { it.kind != null }
        assertEquals(
            setOf(TransactionKind.SALARY, TransactionKind.WITHDRAWAL, TransactionKind.FEE),
            byKind.map { it.kind }.toSet(),
        )
        assertTrue(byKind.all { it.text.isEmpty() })
    }
}
