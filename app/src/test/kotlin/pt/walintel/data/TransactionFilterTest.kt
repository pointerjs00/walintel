package pt.walintel.data

import kotlinx.serialization.json.Json
import org.junit.Test
import pt.walintel.core.statement.TransactionKind
import java.time.YearMonth
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TransactionFilterTest {
    @Test
    fun roundTripsWithMonthAsText() {
        val filter = TransactionFilter(
            text = "pingo",
            categoryId = 7,
            uncategorizedOnly = true,
            month = YearMonth.of(2026, 11),
            direction = Direction.OUT,
            excludeKinds = setOf(TransactionKind.SALARY),
            unlinkedOnly = true,
        )
        val json = Json.encodeToString(TransactionFilter.serializer(), filter)
        assertTrue("\"2026-11\"" in json, json)
        assertEquals(filter, Json.decodeFromString(TransactionFilter.serializer(), json))
    }

    @Test
    fun defaultsRoundTrip() {
        val json = Json.encodeToString(TransactionFilter.serializer(), TransactionFilter())
        assertEquals(TransactionFilter(), Json.decodeFromString(TransactionFilter.serializer(), json))
    }

    @Test
    fun aFilterSavedBeforeTheKindsAndLinksStillReads() {
        // As 0.2.0 saved it in a route.
        val json = """{"uncategorizedOnly":true,"month":"2026-11","direction":"IN"}"""
        assertEquals(
            TransactionFilter(uncategorizedOnly = true, month = YearMonth.of(2026, 11), direction = Direction.IN),
            Json.decodeFromString(TransactionFilter.serializer(), json),
        )
    }
}
