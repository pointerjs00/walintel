package pt.walintel.ui.navigation

import kotlinx.serialization.json.Json
import org.junit.Test
import pt.walintel.core.statement.Account
import pt.walintel.data.TransactionFilter
import kotlin.test.assertEquals

/** The routes as they are saved and read back (the back stack survives the process). */
class RoutesTest {
    @Test
    fun aRouteWithTheCardAndAPersonRoundTrips() {
        val route = TransactionsRoute(TransactionFilter(account = Account.MEAL_CARD, personId = 3))
        val json = Json.encodeToString(TransactionsRoute.serializer(), route)
        assertEquals(route, Json.decodeFromString(TransactionsRoute.serializer(), json))
    }
}
