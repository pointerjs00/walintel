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

    @Test
    fun theWishlistRoutesRoundTrip() {
        val list = WishlistListRoute(4)
        assertEquals(list, Json.decodeFromString(WishlistListRoute.serializer(), Json.encodeToString(WishlistListRoute.serializer(), list)))
        val product = WishlistProductRoute(9)
        assertEquals(product, Json.decodeFromString(WishlistProductRoute.serializer(), Json.encodeToString(WishlistProductRoute.serializer(), product)))
        val server = WishlistServerRoute("https://pi.exemplo.ts.net", "abc")
        assertEquals(server, Json.decodeFromString(WishlistServerRoute.serializer(), Json.encodeToString(WishlistServerRoute.serializer(), server)))
    }
}
