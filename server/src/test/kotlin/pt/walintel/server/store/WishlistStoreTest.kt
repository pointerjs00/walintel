package pt.walintel.server.store

import pt.walintel.core.wishlist.*
import java.nio.file.Files
import java.nio.file.Path
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MutableClock(var now: Instant) : Clock() {
    override fun getZone(): ZoneId = ZoneOffset.UTC
    override fun withZone(zone: ZoneId?): Clock = this
    override fun instant(): Instant = now
    fun plus(d: Duration) { now = now.plus(d) }
}

class WishlistStoreTest {
    private val dir: Path = Files.createTempDirectory("walintel-store")
    private val clock = MutableClock(Instant.parse("2026-12-01T10:00:00Z"))
    private val store = WishlistStore(dir.resolve("walintel.db"), clock)

    @AfterTest fun close() { store.close(); dir.toFile().deleteRecursively() }

    private fun info(price: Long?, available: Boolean? = true) =
        ProductInfo("Teclado Exemplo K1", "Marca", null, price, null, "EUR", available, null, null)

    private fun newProduct(): ProductDto {
        val l = store.createList(NewListRequest("Casa", "home", 1))
        return store.createProduct(l.id, "Teclado Exemplo K1", "https://www.loja-exemplo.pt/k1")
    }

    private fun offer(p: ProductDto, url: String, state: OfferState = OfferState.CONFIRMED) =
        assertNotNull(store.upsertOffer(p.id, url, "Loja Exemplo", OfferSource.ORIGIN, state))

    private fun pricePoints(offerId: Long): Int = store.priceTimes(offerId).size

    @Test fun roundTrip() {
        val p = newProduct()
        val o = offer(p, "https://www.loja-exemplo.pt/k1")
        val snap = store.snapshot()
        assertEquals(1, snap.lists.size)
        assertEquals(p.id, snap.products.single().id)
        assertEquals(o, snap.offers.single())
        assertEquals(ProductStatus.WANT, snap.products.single().status)
    }

    @Test fun duplicateCanonicalUrlIsNull() {
        val p = newProduct()
        offer(p, "https://www.loja-exemplo.pt/k1")
        assertNull(store.upsertOffer(p.id, "https://loja-exemplo.pt/k1?utm_source=x", "Loja Exemplo", OfferSource.ORIGIN, OfferState.CONFIRMED))
    }

    @Test fun rejectedUrlIsNotProposedAgain() {
        val p = newProduct()
        val o = offer(p, "https://www.loja-exemplo.pt/k1", OfferState.PROPOSED)
        store.setOfferState(o.id, OfferState.REJECTED)
        assertNull(store.upsertOffer(p.id, "https://www.loja-exemplo.pt/k1#x", "Loja Exemplo", OfferSource.KUANTOKUSTA, OfferState.PROPOSED))
    }

    @Test fun sameDaySamePriceOnePoint() {
        val p = newProduct()
        val o = offer(p, "https://www.loja-exemplo.pt/k1")
        store.recordRead(o.id, info(5000), ReadMode.HTTP, null)
        clock.plus(Duration.ofHours(3))
        store.recordRead(o.id, info(5000), ReadMode.HTTP, null)
        assertEquals(1, store.history(p.id).points.size)
        assertEquals(1, pricePoints(o.id))
        clock.plus(Duration.ofHours(25))
        store.recordRead(o.id, info(5000), ReadMode.HTTP, null)
        assertEquals(2, pricePoints(o.id))
    }

    @Test fun priceChangeKeepsPrevious() {
        val p = newProduct()
        val o = offer(p, "https://www.loja-exemplo.pt/k1")
        store.recordRead(o.id, info(5000), ReadMode.HTTP, null)
        clock.plus(Duration.ofHours(1))
        store.recordRead(o.id, info(4500), ReadMode.HTTP, null)
        val s = store.snapshot().offers.single()
        assertEquals(4500L, s.priceCents)
        assertEquals(5000L, s.previousPriceCents)
        assertEquals(2, pricePoints(o.id))
    }

    @Test fun priceChangedAtMovesOnlyWhenThePriceChanges() {
        val p = newProduct()
        val o = offer(p, "https://www.loja-exemplo.pt/k1")
        assertNull(store.snapshot().offers.single().priceChangedAt)
        val first = clock.millis()
        store.recordRead(o.id, info(5000), ReadMode.HTTP, null)
        assertEquals(first, store.snapshot().offers.single().priceChangedAt)

        // A read at the same price refreshes lastSuccessAt but keeps the day the price changed.
        clock.plus(Duration.ofDays(3))
        store.recordRead(o.id, info(5000), ReadMode.HTTP, null)
        val same = store.snapshot().offers.single()
        assertEquals(first, same.priceChangedAt)
        assertEquals(clock.millis(), same.lastSuccessAt)

        clock.plus(Duration.ofHours(1))
        store.recordRead(o.id, info(4500), ReadMode.HTTP, null)
        assertEquals(clock.millis(), store.snapshot().offers.single().priceChangedAt)

        // A failed read changes nothing; a manual price counts as a change only when it differs.
        val changed = clock.millis()
        clock.plus(Duration.ofHours(1))
        store.recordRead(o.id, null, ReadMode.HTTP, "timeout")
        assertEquals(changed, store.snapshot().offers.single().priceChangedAt)
        store.setManualPrice(o.id, 4500)
        assertEquals(changed, store.snapshot().offers.single().priceChangedAt)
        store.setManualPrice(o.id, 4000)
        assertEquals(clock.millis(), store.snapshot().offers.single().priceChangedAt)
    }

    @Test fun errorAfterSuccessKeepsPrice() {
        val p = newProduct()
        val o = offer(p, "https://www.loja-exemplo.pt/k1")
        store.recordRead(o.id, info(5000), ReadMode.HTTP, null)
        val ok = store.snapshot().offers.single()
        clock.plus(Duration.ofHours(6))
        store.recordRead(o.id, null, ReadMode.HTTP, "timeout")
        val s = store.snapshot().offers.single()
        assertEquals(5000L, s.priceCents)
        assertEquals(ok.lastSuccessAt, s.lastSuccessAt)
        assertEquals("timeout", s.lastError)
        assertEquals(clock.millis(), s.lastReadAt)
        assertEquals(listOf(false, true), store.readOutcomes("Loja Exemplo", 10).map { it.ok })
    }

    @Test fun deleteListCascades() {
        val p = newProduct()
        offer(p, "https://www.loja-exemplo.pt/k1")
        store.deleteList(p.listId)
        val s = store.snapshot()
        assertTrue(s.lists.isEmpty() && s.products.isEmpty() && s.offers.isEmpty())
    }

    @Test fun offersDueSkipsInactive() {
        val p = newProduct()
        val a = offer(p, "https://www.loja-exemplo.pt/a")
        offer(p, "https://www.loja-exemplo.pt/b", OfferState.REJECTED)
        assertNotNull(store.upsertOffer(p.id, "https://www.loja-exemplo.pt/c", "Loja Exemplo", OfferSource.MANUAL, OfferState.CONFIRMED))
        val every = Duration.ofHours(6)
        assertEquals(listOf(a.id), store.offersDue(clock.millis(), every).map { it.id })
        store.recordRead(a.id, info(100), ReadMode.HTTP, null)
        assertTrue(store.offersDue(clock.millis(), every).isEmpty())
        clock.plus(Duration.ofHours(7))
        assertEquals(listOf(a.id), store.offersDue(clock.millis(), every).map { it.id })
        store.updateProduct(p.id, UpdateProductRequest(status = ProductStatus.BOUGHT))
        assertTrue(store.offersDue(clock.millis(), every).isEmpty())
        store.updateProduct(p.id, UpdateProductRequest(status = ProductStatus.GAVE_UP))
        assertTrue(store.offersDue(clock.millis(), every).isEmpty())
    }

    @Test fun offersDueSkipsPhoneOffers() {
        val p = newProduct()
        val a = offer(p, "https://www.loja-exemplo.pt/a")
        val b = offer(p, "https://www.loja-exemplo.pt/b")
        store.recordRead(b.id, null, ReadMode.HTTP, "403")
        store.recordRead(b.id, info(100), ReadMode.PHONE, null)
        clock.plus(Duration.ofDays(2))
        assertEquals(listOf(a.id), store.offersDue(clock.millis(), Duration.ofHours(6)).map { it.id })
    }

    @Test fun phoneOfferIsDueForAServerProbeOnceAWeek() {
        val p = newProduct()
        val b = offer(p, "https://www.loja-exemplo.pt/b")
        val every = Duration.ofHours(6)
        store.recordRead(b.id, null, ReadMode.HTTP, "403")
        clock.plus(Duration.ofDays(1))
        store.recordRead(b.id, info(100), ReadMode.PHONE, null)
        // Measured from the last server attempt, not from the phone read.
        clock.plus(Duration.ofDays(5))
        store.recordRead(b.id, info(100), ReadMode.PHONE, null)
        clock.plus(Duration.ofHours(23))
        assertTrue(store.offersDue(clock.millis(), every).isEmpty())
        clock.plus(Duration.ofHours(2))
        assertEquals(listOf(b.id), store.offersDue(clock.millis(), every).map { it.id })
        // A failed probe is a server attempt: the next one waits another week.
        store.recordRead(b.id, null, ReadMode.BROWSER, "403")
        clock.plus(Duration.ofDays(6))
        assertTrue(store.offersDue(clock.millis(), every).isEmpty())
        clock.plus(Duration.ofDays(1))
        assertEquals(listOf(b.id), store.offersDue(clock.millis(), every).map { it.id })
    }

    @Test fun phoneOfferNeverReadByTheServerIsDueForAProbe() {
        val p = newProduct()
        val b = offer(p, "https://www.loja-exemplo.pt/b")
        store.recordRead(b.id, info(100), ReadMode.PHONE, null)
        assertEquals(listOf(b.id), store.offersDue(clock.millis(), Duration.ofHours(6)).map { it.id })
    }

    @Test fun failedServerReadNeverTouchesAPhoneOffer() {
        val p = newProduct()
        val b = offer(p, "https://www.loja-exemplo.pt/b")
        store.recordRead(b.id, info(3499), ReadMode.PHONE, null)
        val before = store.snapshot().offers.single()
        clock.plus(Duration.ofDays(8))
        store.recordRead(b.id, null, ReadMode.HTTP, "403")
        val after = store.snapshot().offers.single()
        assertEquals(before, after)
        assertEquals(ReadMode.PHONE, after.mode)
        assertEquals(3499L, after.priceCents)
        assertNull(after.lastError)
    }

    @Test fun storeHealthIgnoresPhoneReads() {
        val l = store.createList(NewListRequest("Casa", "home", 1))
        val ps = (1..3).map { store.createProduct(l.id, "P$it", "https://x/$it") }
        ps.forEach { pr ->
            val o = offer(pr, "https://www.loja-exemplo.pt/p${pr.id}")
            store.recordRead(o.id, null, ReadMode.HTTP, "falhou")
        }
        val failedAt = clock.millis()
        clock.plus(Duration.ofMinutes(1))
        val phone = offer(ps[0], "https://www.loja-exemplo.pt/telemovel")
        store.recordRead(phone.id, info(100), ReadMode.PHONE, null)
        val h = store.storeHealth(clock.millis()).single()
        assertEquals(3, h.reads7d)
        assertEquals(0, h.ok7d)
        assertEquals(failedAt, h.failingSince)
        assertEquals(3, store.readOutcomes("Loja Exemplo").size)
        assertNull(store.lastGoodReadAt("Loja Exemplo"))
    }

    @Test fun historyUsesOnlyConfirmed() {
        val p = newProduct()
        val a = offer(p, "https://www.loja-exemplo.pt/a")
        val b = offer(p, "https://www.loja-exemplo.pt/b")
        val c = offer(p, "https://www.loja-exemplo.pt/c", OfferState.PROPOSED)
        store.recordRead(a.id, info(5000), ReadMode.HTTP, null)
        store.recordRead(b.id, info(6000), ReadMode.HTTP, null)
        store.recordRead(c.id, info(1000), ReadMode.HTTP, null)
        clock.plus(Duration.ofDays(1))
        store.recordRead(b.id, info(4000), ReadMode.HTTP, null)
        val h = store.history(p.id)
        assertEquals(listOf(5000L, 4000L), h.points.map { it.lowestCents })
        assertEquals(listOf("2026-12-01", "2026-12-02"), h.points.map { it.day })
        assertEquals(4000L, h.min90Cents)
    }

    @Test fun eventsSince() {
        val p = newProduct()
        repeat(5) { store.addEvent(EventType.PRICE_DROP, p.id, null, "Loja Exemplo", 100L) }
        assertEquals(listOf(4L, 5L), store.events(3, 500).map { it.id })
        assertEquals(5, store.events(null).size)
    }

    @Test fun productInfoOnlyFillsEmpty() {
        val p = newProduct()
        store.setProductInfo(p.id, ProductInfo("Outro nome", "Marca", "http://i/x.jpg", null, null, null, null, "1234567890123", "K1"))
        store.setProductInfo(p.id, ProductInfo("Terceiro", "Outra", null, null, null, null, null, null, null))
        val s = store.snapshot().products.single()
        assertEquals("Teclado Exemplo K1", s.name)
        assertEquals("Marca", s.brand)
        assertEquals("1234567890123", s.ean)
    }

    @Test fun statusChangeUpdatesTimestampAndTarget() {
        val p = newProduct()
        clock.plus(Duration.ofDays(1))
        val u = store.updateProduct(p.id, UpdateProductRequest(status = ProductStatus.BOUGHT, targetPriceCents = 4000))
        assertEquals(clock.millis(), u.statusChangedAt)
        assertEquals(4000L, u.targetPriceCents)
        assertNull(store.updateProduct(p.id, UpdateProductRequest(clearTarget = true)).targetPriceCents)
    }

    @Test fun watchRoundTripAndHealth() {
        val p = newProduct()
        assertEquals(PriceWatch(null, null, false), store.watch(p.id))
        store.saveWatch(p.id, PriceWatch(5000, true, true))
        assertEquals(PriceWatch(5000, true, true), store.watch(p.id))
        val ps = (1..3).map { store.createProduct(p.listId, "P$it", "https://x/$it") }
        ps.forEach { pr ->
            val o = offer(pr, "https://www.loja-exemplo.pt/p${pr.id}")
            store.recordRead(o.id, null, ReadMode.HTTP, "falhou")
        }
        val h = store.storeHealth(clock.millis()).single()
        assertEquals(3, h.reads7d)
        assertEquals(0, h.ok7d)
        assertEquals(clock.millis(), h.failingSince)
    }

    @Test fun rediscoveryDue() {
        val p = newProduct()
        val every = Duration.ofDays(7)
        assertEquals(DiscoveryState.RUNNING, p.discovery)
        assertTrue(store.productsForRediscovery(clock.millis(), every).isEmpty())
        store.setDiscovery(p.id, DiscoveryState.DONE)
        assertTrue(store.productsForRediscovery(clock.millis(), every).isEmpty())
        clock.plus(Duration.ofDays(8))
        assertEquals(1, store.productsForRediscovery(clock.millis(), every).size)
    }

    @Test fun reopenResetsRunningDiscoveryToFailed() {
        val p = newProduct()
        store.close()
        val again = WishlistStore(dir.resolve("walintel.db"), clock)
        try {
            assertEquals(DiscoveryState.FAILED, again.snapshot().products.single().discovery)
            assertEquals(listOf(p.id), again.productsForRediscovery(clock.millis(), Duration.ofDays(7)).map { it.id })
        } finally {
            again.close()
        }
    }

    @Test fun reopenExistingDatabaseKeepsData() {
        newProduct()
        store.close()
        val again = WishlistStore(dir.resolve("walintel.db"), clock)
        try {
            assertEquals(1, again.snapshot().products.size)
        } finally {
            again.close()
        }
    }

    @Test fun newerSchemaVersionIsRefused() {
        val f = dir.resolve("novo.db")
        java.sql.DriverManager.getConnection("jdbc:sqlite:$f").use { c ->
            c.createStatement().use { it.execute("PRAGMA user_version = 2") }
        }
        val e = kotlin.test.assertFailsWith<IllegalStateException> { WishlistStore(f, clock) }
        assertTrue(e.message!!.contains("base de dados de uma versão mais recente do servidor"))
    }
}
