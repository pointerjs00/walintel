package pt.walintel.core.testing

import pt.walintel.core.rules.PRIORITY_DEFAULT
import pt.walintel.core.rules.RuleField
import pt.walintel.core.rules.RuleSpec
import pt.walintel.core.rules.defaultCategories
import pt.walintel.core.rules.defaultRules

/** Category id used by [defaultRuleSpecs]: index of the key in the default categories, plus one. */
fun defaultCategoryId(key: String): Long {
    val index = defaultCategories.indexOfFirst { it.key == key }
    require(index >= 0) { "Unknown default category key: $key" }
    return index + 1L
}

/** The built-in rules as [RuleSpec]s with ids 1..n. */
fun defaultRuleSpecs(): List<RuleSpec> = defaultRules.mapIndexed { i, r ->
    RuleSpec(
        id = i + 1L,
        text = r.text,
        field = RuleField.MERCHANT,
        kind = r.kind,
        categoryId = defaultCategoryId(r.categoryKey),
        priority = PRIORITY_DEFAULT,
    )
}
