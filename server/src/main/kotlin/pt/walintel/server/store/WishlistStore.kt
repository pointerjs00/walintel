package pt.walintel.server.store

import pt.walintel.core.wishlist.*
import java.nio.file.Path
import java.sql.Connection
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.Types
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate

/** SQLite via JDBC directo. Uma só ligação; os métodos são sincronizados. Tempos em milissegundos desde a época. */
class WishlistStore(file: Path, private val clock: Clock) : AutoCloseable {
    private val db: Connection = Database.open(file).also {
        // Uma descoberta que ficou RUNNING por causa de um crash nunca mais seria repetida.
        it.createStatement().use { st -> st.executeUpdate("UPDATE product SET discovery = 'FAILED' WHERE discovery = 'RUNNING'") }
    }

    override fun close() = synchronized(this) { db.close() }

    // ---------- helpers ----------

    private fun PreparedStatement.bind(args: Array<out Any?>): PreparedStatement {
        args.forEachIndexed { i, a ->
            val n = i + 1
            when (a) {
                null -> setNull(n, Types.NULL)
                is Boolean -> setInt(n, if (a) 1 else 0)
                is Int -> setLong(n, a.toLong())
                is Long -> setLong(n, a)
                is Enum<*> -> setString(n, a.name)
                else -> setString(n, a.toString())
            }
        }
        return this
    }

    private fun <T> query(sql: String, vararg args: Any?, map: (ResultSet) -> T): List<T> =
        db.prepareStatement(sql).use { ps ->
            ps.bind(args).executeQuery().use { rs ->
                val out = mutableListOf<T>()
                while (rs.next()) out += map(rs)
                out
            }
        }

    private fun exec(sql: String, vararg args: Any?): Int =
        db.prepareStatement(sql).use { it.bind(args).executeUpdate() }

    private fun insert(sql: String, vararg args: Any?): Long {
        exec(sql, *args)
        return db.createStatement().use { st -> st.executeQuery("SELECT last_insert_rowid()").use { rs -> check(rs.next()); rs.getLong(1) } }
    }

    private fun ResultSet.longOrNull(col: String): Long? = getLong(col).takeUnless { wasNull() }
    private fun ResultSet.boolOrNull(col: String): Boolean? = getInt(col).takeIf { !wasNull() }?.let { it != 0 }

    private fun now(): Long = clock.millis()

    private fun listRow(rs: ResultSet) =
        ListDto(rs.getLong("id"), rs.getString("name"), rs.getString("icon"), rs.getInt("color"), rs.getInt("position"))

    private fun productOf(rs: ResultSet) = ProductDto(
        id = rs.getLong("id"),
        listId = rs.getLong("list_id"),
        name = rs.getString("name"),
        brand = rs.getString("brand"),
        ean = rs.getString("ean"),
        mpn = rs.getString("mpn"),
        imageUrl = rs.getString("image_url"),
        notes = rs.getString("notes"),
        priority = rs.getInt("priority"),
        targetPriceCents = rs.longOrNull("target_price_cents"),
        status = ProductStatus.valueOf(rs.getString("status")),
        statusChangedAt = rs.getLong("status_changed_at"),
        createdAt = rs.getLong("created_at"),
        discovery = DiscoveryState.valueOf(rs.getString("discovery")),
    )

    private fun offerOf(rs: ResultSet) = OfferDto(
        id = rs.getLong("id"),
        productId = rs.getLong("product_id"),
        url = rs.getString("url"),
        store = rs.getString("store"),
        priceCents = rs.longOrNull("price_cents"),
        previousPriceCents = rs.longOrNull("previous_price_cents"),
        shippingCents = rs.longOrNull("shipping_cents"),
        currency = rs.getString("currency"),
        available = rs.boolOrNull("available"),
        variant = rs.getString("variant"),
        state = OfferState.valueOf(rs.getString("state")),
        source = OfferSource.valueOf(rs.getString("source")),
        mode = ReadMode.valueOf(rs.getString("mode")),
        lastReadAt = rs.longOrNull("last_read_at"),
        lastSuccessAt = rs.longOrNull("last_success_at"),
        lastError = rs.getString("last_error"),
        priceChangedAt = rs.longOrNull("price_changed_at"),
    )

    private fun eventOf(rs: ResultSet) = EventDto(
        id = rs.getLong("id"),
        at = rs.getLong("at"),
        type = EventType.valueOf(rs.getString("type")),
        productId = rs.longOrNull("product_id"),
        offerId = rs.longOrNull("offer_id"),
        store = rs.getString("store"),
        priceCents = rs.longOrNull("price_cents"),
    )

    private fun getList(id: Long) =
        query("SELECT * FROM list WHERE id = ?", id) { listRow(it) }.firstOrNull() ?: throw NoSuchElementException("lista $id")

    private fun getProduct(id: Long) =
        query("SELECT * FROM product WHERE id = ?", id) { productOf(it) }.firstOrNull() ?: throw NoSuchElementException("produto $id")

    private fun getOffer(id: Long) =
        query("SELECT * FROM offer WHERE id = ?", id) { offerOf(it) }.firstOrNull() ?: throw NoSuchElementException("oferta $id")

    // ---------- listas ----------

    @Synchronized
    fun snapshot(): WishlistDto = WishlistDto(
        query("SELECT * FROM list ORDER BY position, id") { listRow(it) },
        query("SELECT * FROM product ORDER BY id") { productOf(it) },
        query("SELECT * FROM offer ORDER BY id") { offerOf(it) },
    )

    @Synchronized
    fun createList(req: NewListRequest): ListDto {
        val pos = query("SELECT COALESCE(MAX(position), -1) + 1 AS p FROM list") { it.getInt("p") }.first()
        val id = insert("INSERT INTO list(name, icon, color, position) VALUES (?,?,?,?)", req.name, req.icon, req.color, pos)
        return getList(id)
    }

    @Synchronized
    fun updateList(id: Long, req: UpdateListRequest): ListDto {
        val cur = getList(id)
        exec(
            "UPDATE list SET name = ?, icon = ?, color = ?, position = ? WHERE id = ?",
            req.name ?: cur.name, req.icon ?: cur.icon, req.color ?: cur.color, req.position ?: cur.position, id,
        )
        return getList(id)
    }

    @Synchronized
    fun deleteList(id: Long) { exec("DELETE FROM list WHERE id = ?", id) }

    // ---------- produtos ----------

    @Synchronized
    fun createProduct(listId: Long, name: String, sourceUrl: String): ProductDto {
        getList(listId)
        val t = now()
        val id = insert(
            "INSERT INTO product(list_id, name, status, status_changed_at, created_at, discovery, source_url) VALUES (?,?,?,?,?,?,?)",
            listId, name, ProductStatus.WANT, t, t, DiscoveryState.RUNNING, sourceUrl,
        )
        return getProduct(id)
    }

    /** O URL que o utilizador colou ao criar o produto (para o serviço ler). */
    @Synchronized
    fun sourceUrl(productId: Long): String? =
        query("SELECT source_url FROM product WHERE id = ?", productId) { it.getString(1) }.firstOrNull()

    @Synchronized
    fun updateProduct(id: Long, req: UpdateProductRequest): ProductDto {
        val cur = getProduct(id)
        val status = req.status ?: cur.status
        val changedAt = if (status != cur.status) now() else cur.statusChangedAt
        val target = if (req.clearTarget) null else req.targetPriceCents ?: cur.targetPriceCents
        req.listId?.let { getList(it) }
        exec(
            "UPDATE product SET name = ?, list_id = ?, notes = ?, priority = ?, target_price_cents = ?, status = ?, status_changed_at = ? WHERE id = ?",
            req.name ?: cur.name, req.listId ?: cur.listId, req.notes ?: cur.notes, req.priority ?: cur.priority,
            target, status, changedAt, id,
        )
        return getProduct(id)
    }

    @Synchronized
    fun deleteProduct(id: Long) { exec("DELETE FROM product WHERE id = ?", id) }

    @Synchronized
    fun setDiscovery(id: Long, state: DiscoveryState) {
        if (state == DiscoveryState.RUNNING) {
            exec("UPDATE product SET discovery = ? WHERE id = ?", state, id)
        } else {
            exec("UPDATE product SET discovery = ?, last_discovery_at = ? WHERE id = ?", state, now(), id)
        }
    }

    @Synchronized
    fun setProductInfo(id: Long, info: ProductInfo) {
        val cur = getProduct(id)
        fun blank(s: String?) = s.isNullOrBlank()
        exec(
            "UPDATE product SET name = ?, brand = ?, ean = ?, mpn = ?, image_url = ? WHERE id = ?",
            if (blank(cur.name) && !blank(info.name)) info.name else cur.name,
            if (blank(cur.brand) && !blank(info.brand)) info.brand else cur.brand,
            if (blank(cur.ean) && !blank(info.gtin)) info.gtin else cur.ean,
            if (blank(cur.mpn) && !blank(info.mpn)) info.mpn else cur.mpn,
            if (blank(cur.imageUrl) && !blank(info.imageUrl)) info.imageUrl else cur.imageUrl,
            id,
        )
    }

    /** Troca o nome provisório pelo lido da loja, só se o nome ainda for exactamente [expected]. */
    @Synchronized
    fun renameIfEquals(id: Long, expected: String, newName: String) {
        exec("UPDATE product SET name = ? WHERE id = ? AND name = ?", newName, id, expected)
    }

    @Synchronized
    fun productsForRediscovery(now: Long, every: Duration): List<ProductDto> =
        query(
            "SELECT * FROM product WHERE status = 'WANT' AND discovery != 'RUNNING' " +
                "AND (last_discovery_at IS NULL OR last_discovery_at <= ?) ORDER BY id",
            now - every.toMillis(),
        ) { productOf(it) }

    // ---------- ofertas ----------

    @Synchronized
    fun upsertOffer(productId: Long, url: String, store: String, source: OfferSource, state: OfferState): OfferDto? {
        getProduct(productId)
        val canonical = canonicalOfferUrl(url)
        val exists = query("SELECT 1 FROM offer WHERE product_id = ? AND canonical_url = ?", productId, canonical) { 1 }
        if (exists.isNotEmpty()) return null
        val mode = if (source == OfferSource.MANUAL) ReadMode.MANUAL else ReadMode.HTTP
        val id = insert(
            "INSERT INTO offer(product_id, url, canonical_url, store, currency, state, source, mode, confirmed_at) VALUES (?,?,?,?,?,?,?,?,?)",
            productId, url, canonical, store, "EUR", state, source, mode, if (state == OfferState.CONFIRMED) now() else null,
        )
        return getOffer(id)
    }

    @Synchronized
    fun setOfferState(id: Long, state: OfferState) {
        if (state == OfferState.CONFIRMED) {
            exec("UPDATE offer SET state = ?, confirmed_at = ? WHERE id = ?", state, now(), id)
        } else {
            exec("UPDATE offer SET state = ? WHERE id = ?", state, id)
        }
    }

    /** Quando a oferta passou a CONFIRMED pela última vez (null se nunca). */
    @Synchronized
    fun offerConfirmedAt(id: Long): Long? =
        query("SELECT confirmed_at FROM offer WHERE id = ?", id) { it.longOrNull("confirmed_at") }.firstOrNull()

    @Synchronized
    fun recordRead(offerId: Long, info: ProductInfo?, mode: ReadMode, error: String?) {
        val offer = getOffer(offerId)
        val t = now()
        val price = info?.priceCents
        val ok = error == null && price != null
        if (ok) {
            val changed = price != offer.priceCents
            exec(
                "UPDATE offer SET price_cents = ?, previous_price_cents = ?, currency = ?, available = ?, mode = ?, " +
                    "last_read_at = ?, last_success_at = ?, last_error = NULL, price_changed_at = ? WHERE id = ?",
                price, if (changed) offer.priceCents ?: offer.previousPriceCents else offer.previousPriceCents,
                info.currency ?: offer.currency, info.available, mode, t, t, if (changed) t else offer.priceChangedAt, offerId,
            )
            val lastAt = query("SELECT MAX(at) AS m FROM price WHERE offer_id = ?", offerId) { it.longOrNull("m") }.firstOrNull()
            if (changed || lastAt == null || t - lastAt >= DAY_MS) {
                exec("INSERT INTO price(offer_id, at, price_cents) VALUES (?,?,?)", offerId, t, price)
            }
        } else {
            // Uma oferta PHONE mantém o preço e fica sem erro: a falha do servidor (uma sonda semanal,
            // ou uma leitura que se cruzou com uma leitura no telemóvel) só fica no read_log.
            exec(
                "UPDATE offer SET last_read_at = ?, last_error = ? WHERE id = ? AND mode != 'PHONE'",
                t, error ?: "Sem preço", offerId,
            )
        }
        exec(
            "INSERT INTO read_log(offer_id, product_id, store, at, ok, mode, error) VALUES (?,?,?,?,?,?,?)",
            offerId, offer.productId, offer.store, t, ok, mode, if (ok) null else error ?: "Sem preço",
        )
    }

    @Synchronized
    fun setManualPrice(offerId: Long, cents: Long) {
        val offer = getOffer(offerId)
        val t = now()
        exec(
            "UPDATE offer SET price_cents = ?, previous_price_cents = ?, mode = ?, available = 1, " +
                "last_read_at = ?, last_success_at = ?, last_error = NULL, price_changed_at = ? WHERE id = ?",
            cents, if (cents != offer.priceCents) offer.priceCents ?: offer.previousPriceCents else offer.previousPriceCents,
            ReadMode.MANUAL, t, t, if (cents != offer.priceCents) t else offer.priceChangedAt, offerId,
        )
        exec("INSERT INTO price(offer_id, at, price_cents) VALUES (?,?,?)", offerId, t, cents)
    }

    /**
     * Ofertas a ler pelo servidor: as automáticas lidas há mais de [every]; as PHONE só como sonda,
     * quando a última tentativa do servidor (leitura não PHONE no read_log) tem mais de
     * [PHONE_PROBE_EVERY], ou nunca houve.
     */
    @Synchronized
    fun offersDue(now: Long, every: Duration): List<OfferDto> {
        val lastServerTry = "(SELECT MAX(r.at) FROM read_log r WHERE r.offer_id = o.id AND r.mode != 'PHONE')"
        return query(
            "SELECT o.* FROM offer o JOIN product p ON p.id = o.product_id " +
                "WHERE p.status = 'WANT' AND o.state != 'REJECTED' AND o.mode != 'MANUAL' AND o.source != 'MANUAL' AND (" +
                "(o.mode != 'PHONE' AND (o.last_read_at IS NULL OR o.last_read_at <= ?)) OR " +
                "(o.mode = 'PHONE' AND ($lastServerTry IS NULL OR $lastServerTry <= ?))" +
                ") ORDER BY o.last_read_at IS NOT NULL, o.last_read_at, o.id",
            now - every.toMillis(), now - PHONE_PROBE_EVERY.toMillis(),
        ) { offerOf(it) }
    }

    /** Só para testes e diagnóstico: instantes dos pontos de preço de uma oferta. */
    @Synchronized
    internal fun priceTimes(offerId: Long): List<Long> =
        query("SELECT at FROM price WHERE offer_id = ? ORDER BY at", offerId) { it.getLong(1) }

    // ---------- histórico ----------

    @Synchronized
    fun history(productId: Long): HistoryDto {
        val zone = clock.zone
        val today = LocalDate.now(clock)
        val start = today.minusDays(364)
        val offers = query("SELECT * FROM offer WHERE product_id = ? AND state = 'CONFIRMED'", productId) { offerOf(it) }
        // por oferta: pontos (dia, preço efectivo) por ordem
        val series = offers.map { o ->
            val ship = o.shippingCents ?: 0L
            query("SELECT at, price_cents FROM price WHERE offer_id = ? ORDER BY at, id", o.id) {
                Instant.ofEpochMilli(it.getLong(1)).atZone(zone).toLocalDate() to it.getLong(2) + ship
            }
        }.filter { it.isNotEmpty() }
        if (series.isEmpty()) return HistoryDto(emptyList(), null)
        val firstDay = series.minOf { it.first().first }
        val from = if (firstDay.isAfter(start)) firstDay else start
        val idx = IntArray(series.size) { -1 } // índice do último ponto com dia <= dia actual
        val points = mutableListOf<PricePointDto>()
        var d = series.minOf { it.first().first }
        while (!d.isAfter(today)) {
            var best: Long? = null
            series.forEachIndexed { i, s ->
                while (idx[i] + 1 < s.size && !s[idx[i] + 1].first.isAfter(d)) idx[i]++
                if (idx[i] >= 0) {
                    val p = s[idx[i]].second
                    if (best == null || p < best!!) best = p
                }
            }
            if (!d.isBefore(from) && best != null) points += PricePointDto(d.toString(), best!!)
            d = d.plusDays(1)
        }
        val from90 = today.minusDays(89).toString()
        val min90 = points.filter { it.day >= from90 }.minOfOrNull { it.lowestCents }
        return HistoryDto(points, min90)
    }

    // ---------- leituras, saúde ----------

    // A saúde das lojas é a do servidor: as leituras no telemóvel (mode PHONE) não contam.

    @Synchronized
    fun readOutcomes(store: String, limit: Int = 200): List<ReadOutcome> =
        query(
            "SELECT store, product_id, at, ok FROM read_log WHERE store = ? AND mode != 'PHONE' ORDER BY at DESC, id DESC LIMIT ?",
            store, limit,
        ) {
            ReadOutcome(it.getString(1), it.getLong(2), it.getLong(3), it.getInt(4) != 0)
        }

    /** Instante da última leitura bem sucedida da loja, ou null. */
    @Synchronized
    fun lastGoodReadAt(store: String): Long? =
        query("SELECT MAX(at) AS m FROM read_log WHERE store = ? AND ok = 1 AND mode != 'PHONE'", store) { it.longOrNull("m") }.firstOrNull()

    /** Instante do último evento deste tipo (para esta loja), ou null. */
    @Synchronized
    fun lastEventAt(type: EventType, store: String): Long? =
        query("SELECT MAX(at) AS m FROM event WHERE type = ? AND store = ?", type, store) { it.longOrNull("m") }.firstOrNull()

    @Synchronized
    fun storeHealth(now: Long): List<StoreHealthDto> {
        val since = now - Duration.ofDays(7).toMillis()
        val rows = query(
            "SELECT store, COUNT(*) AS n, SUM(ok) AS good FROM read_log WHERE at >= ? AND mode != 'PHONE' GROUP BY store ORDER BY store", since,
        ) { Triple(it.getString("store"), it.getInt("n"), it.getInt("good")) }
        return rows.map { (s, n, good) -> StoreHealthDto(s, n, good, failingSince(readOutcomes(s))) }
    }

    // ---------- watch e eventos ----------

    @Synchronized
    fun watch(productId: Long): PriceWatch =
        query("SELECT * FROM watch WHERE product_id = ?", productId) {
            PriceWatch(it.longOrNull("reference_cents"), it.boolOrNull("any_available"), it.getInt("below_target_notified") != 0)
        }.firstOrNull() ?: PriceWatch(null, null, false)

    /** Quando o watch do produto foi gravado pela última vez (null se nunca). */
    @Synchronized
    fun watchSavedAt(productId: Long): Long? =
        query("SELECT saved_at FROM watch WHERE product_id = ?", productId) { it.longOrNull("saved_at") }.firstOrNull()

    /** Grava o watch e o instante em que foi gravado. */
    @Synchronized
    fun saveWatch(productId: Long, w: PriceWatch) {
        exec(
            "INSERT INTO watch(product_id, reference_cents, any_available, below_target_notified, saved_at) VALUES (?,?,?,?,?) " +
                "ON CONFLICT(product_id) DO UPDATE SET reference_cents = excluded.reference_cents, " +
                "any_available = excluded.any_available, below_target_notified = excluded.below_target_notified, " +
                "saved_at = excluded.saved_at",
            productId, w.referenceCents, w.anyAvailable, w.belowTargetNotified, now(),
        )
    }

    @Synchronized
    fun addEvent(type: EventType, productId: Long?, offerId: Long?, store: String?, priceCents: Long?): EventDto {
        val id = insert(
            "INSERT INTO event(at, type, product_id, offer_id, store, price_cents) VALUES (?,?,?,?,?,?)",
            now(), type, productId, offerId, store, priceCents,
        )
        return query("SELECT * FROM event WHERE id = ?", id) { eventOf(it) }.first()
    }

    @Synchronized
    fun events(since: Long?, limit: Int = 500): List<EventDto> =
        query("SELECT * FROM event WHERE id > ? ORDER BY id LIMIT ?", since ?: 0L, limit) { eventOf(it) }

    // ---------- cópias ----------

    /** VACUUM INTO para [target] (que não pode existir). */
    @Synchronized
    fun backupTo(target: Path) {
        val escaped = target.toAbsolutePath().toString().replace("'", "''")
        db.createStatement().use { it.execute("VACUUM INTO '$escaped'") }
    }

    private companion object {
        const val DAY_MS = 24L * 60 * 60 * 1000

        /** De quanto em quanto tempo o servidor volta a tentar ler uma oferta PHONE. */
        val PHONE_PROBE_EVERY: Duration = Duration.ofDays(7)
    }
}
