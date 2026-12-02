package pt.walintel.core.rules

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import pt.walintel.core.statement.ParsedDescription
import pt.walintel.core.statement.TransactionKind
import pt.walintel.core.statement.parseDescription
import pt.walintel.core.text.normalize

class RulesTest {
    private fun cat(description: String, amount: Long, rules: List<RuleSpec>): Long? {
        val parsed = parseDescription(description, amount)
        return categoryFor(parsed, normalize(description), rules)
    }

    private fun rule(
        id: Long,
        text: String,
        categoryId: Long,
        priority: Int = PRIORITY_DEFAULT,
        field: RuleField = RuleField.MERCHANT,
        kind: TransactionKind? = null,
    ) = RuleSpec(id, text, field, kind, categoryId, priority)

    @Test
    fun longerTextWinsAtSamePriority() {
        val rules = listOf(rule(1, "UBER", 1), rule(2, "UBER EATS", 2))
        assertEquals(2L, cat("COMPRA UBER EATS 1/1", -500, rules))
        assertEquals(1L, cat("COMPRA UBER TRIP 1/1", -500, rules))
    }

    @Test
    fun priorityComesBeforeLength() {
        val rules = listOf(rule(1, "UBER", 1, priority = PRIORITY_LEARNED), rule(2, "UBER EATS", 2))
        assertEquals(1L, cat("COMPRA UBER EATS 1/1", -500, rules))
    }

    @Test
    fun idBreaksFullTies() {
        val rules = listOf(rule(5, "LIDL", 9), rule(3, "LIDL", 8))
        assertEquals(8L, cat("COMPRA LIDL 1/1", -500, rules))
    }

    @Test
    fun emptyTextOnlyMatchesWithKind() {
        val rules = listOf(rule(1, "", 7, kind = TransactionKind.SALARY))
        assertEquals(7L, cat("ORDENADOS -X", 100000, rules))
        assertNull(cat("COMPRA LIDL 1/1", -500, rules))
        assertNull(cat("COMPRA LIDL 1/1", -500, listOf(rule(2, "", 7))))
    }

    @Test
    fun kindMustMatchWhenSet() {
        val rules = listOf(rule(1, "LIDL", 7, kind = TransactionKind.REFUND))
        assertNull(cat("COMPRA LIDL 1/1", -500, rules))
    }

    @Test
    fun counterpartyField() {
        val rules = listOf(rule(1, "BETCLIC", 4, field = RuleField.COUNTERPARTY))
        assertEquals(4L, cat("IPS/R1-Betclic", -1000, rules))
    }

    @Test
    fun descriptionField() {
        val rules = listOf(rule(1, "LIDL", 4, field = RuleField.DESCRIPTION))
        assertEquals(4L, cat("COMPRA LIDL 1/1", -1000, rules))
    }

    @Test
    fun noMatchGivesNull() {
        assertNull(cat("COMPRA LIDL 1/1", -500, listOf(rule(1, "ZARA", 1))))
        assertNull(cat("COMPRA LIDL 1/1", -500, emptyList()))
    }

    @Test
    fun suggestions() {
        assertEquals(
            RuleSuggestion("UBER TRIP", RuleField.MERCHANT),
            suggestRule(parseDescription("COMPRA UBER    TRIP 1/1", -500)),
        )
        assertEquals(
            RuleSuggestion("FULANO", RuleField.COUNTERPARTY),
            suggestRule(parseDescription("IPS/R1-FULANO", -500)),
        )
        assertNull(suggestRule(parseDescription("ORDENADOS -X", 100000)))
    }

    @Test
    fun noSuggestionForSalaryWithdrawalAndFee() {
        for (kind in listOf(TransactionKind.SALARY, TransactionKind.WITHDRAWAL, TransactionKind.FEE)) {
            assertNull(suggestRule(ParsedDescription(kind, "X", null, null)))
        }
    }

    @Test
    fun matchesOnlyAtWordStart() {
        fun m(merchantDesc: String, text: String) =
            cat("COMPRA $merchantDesc 1/1", -500, listOf(rule(1, text, 1))) == 1L
        assertEquals(false, m("MEDICINE", "CINE"))
        assertEquals(false, m("LUCIA", "UCI"))
        assertEquals(false, m("ARALDITE", "ALDI"))
        assertEquals(true, m("MBWAY TEATRO", "TEATRO"))
        assertEquals(true, m("UCI CINEMAS", "UCI"))
        assertEquals(true, m("RADIO POPULAR", "RADIO POPULA"))
        assertEquals(true, m("APPLE.COM/BILL", "APPLE.COM"))
        assertEquals(true, m("PINGO DOCE M", "PINGO DOCE"))
    }

    @Test
    fun acceptsPreSortedRules() {
        val rules = listOf(rule(1, "UBER", 1), rule(2, "UBER EATS", 2)).sortedForMatching()
        assertEquals(2L, cat("COMPRA UBER EATS 1/1", -500, rules))
    }

    @Test
    fun suggestionsForOtherKinds() {
        assertEquals(
            RuleSuggestion("LIDL", RuleField.MERCHANT),
            suggestRule(parseDescription("DEV LIDL 1/1", 500)),
        )
        for (k in listOf(TransactionKind.DIRECT_DEBIT, TransactionKind.OTHER)) {
            assertEquals(RuleSuggestion("X", RuleField.MERCHANT), suggestRule(ParsedDescription(k, "X", null, null)))
        }
        assertEquals(TransactionKind.REFUND, parseDescription("DEV LIDL 1/1", 500).kind)
        assertNull(suggestRule(ParsedDescription(TransactionKind.TRANSFER_OUT, "X", null, null)))
        assertNull(suggestRule(ParsedDescription(TransactionKind.TRANSFER_IN, "X", null, null)))
    }
}

class RuleSuggestionMatchesTest {
    private fun matches(s: RuleSuggestion, description: String, amount: Long = -500): Boolean =
        s.matches(parseDescription(description, amount), normalize(description))

    @Test
    fun merchantMatchesAtWordStartOnly() {
        assertTrue(matches(RuleSuggestion("CINE", RuleField.MERCHANT), "COMPRA CINE CITY 1/1"))
        assertTrue(matches(RuleSuggestion("CINE", RuleField.MERCHANT), "COMPRA UCI-CINE 1/1"))
        assertFalse(matches(RuleSuggestion("CINE", RuleField.MERCHANT), "COMPRA MEDICINE 1/1"))
    }

    @Test
    fun counterpartyAndDescriptionFields() {
        val counterparty = RuleSuggestion("FULANO DE TAL", RuleField.COUNTERPARTY)
        assertTrue(matches(counterparty, "IPS/R1000000001-Fulano de Tal", 5_000))
        assertFalse(matches(counterparty, "COMPRA FULANO DE TAL 1/1"))
        assertTrue(matches(RuleSuggestion("LOJA", RuleField.DESCRIPTION), "COMPRA LOJA X 1/1"))
    }

    @Test
    fun emptyTextNeverMatches() {
        assertFalse(matches(RuleSuggestion("", RuleField.MERCHANT), "COMPRA LOJA X 1/1"))
    }
}
