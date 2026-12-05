package pt.walintel.server.store

import java.nio.file.Files
import java.nio.file.Path
import java.sql.Connection
import java.sql.DriverManager

internal object Database {
    const val SCHEMA_VERSION = 1

    fun open(file: Path): Connection {
        file.toAbsolutePath().parent?.let { Files.createDirectories(it) }
        val c = DriverManager.getConnection("jdbc:sqlite:${file.toAbsolutePath()}")
        c.createStatement().use {
            it.execute("PRAGMA foreign_keys = ON")
            it.execute("PRAGMA journal_mode = WAL")
        }
        val version = c.createStatement().use { st ->
            st.executeQuery("PRAGMA user_version").use { rs -> if (rs.next()) rs.getInt(1) else 0 }
        }
        if (version > SCHEMA_VERSION) {
            c.close()
            throw IllegalStateException("base de dados de uma versão mais recente do servidor (user_version=$version)")
        }
        if (version < 1) {
            // Tudo numa transação (o user_version também é transacional): ou fica completo ou nada.
            c.autoCommit = false
            try {
                c.createStatement().use { st ->
                    SCHEMA.forEach { st.execute(it) }
                    st.execute("PRAGMA user_version = $SCHEMA_VERSION")
                }
                c.commit()
            } catch (e: Exception) {
                runCatching { c.rollback() }
                c.close()
                throw e
            }
            c.autoCommit = true
        }
        return c
    }

    private val SCHEMA = listOf(
        """CREATE TABLE list (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            name TEXT NOT NULL,
            icon TEXT NOT NULL,
            color INTEGER NOT NULL,
            position INTEGER NOT NULL
        )""",
        """CREATE TABLE product (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            list_id INTEGER NOT NULL REFERENCES list(id) ON DELETE CASCADE,
            name TEXT NOT NULL,
            brand TEXT,
            ean TEXT,
            mpn TEXT,
            image_url TEXT,
            notes TEXT,
            priority INTEGER NOT NULL DEFAULT 0,
            target_price_cents INTEGER,
            status TEXT NOT NULL DEFAULT 'WANT',
            status_changed_at INTEGER NOT NULL,
            created_at INTEGER NOT NULL,
            discovery TEXT NOT NULL DEFAULT 'DONE',
            source_url TEXT,
            last_discovery_at INTEGER
        )""",
        "CREATE INDEX product_list ON product(list_id)",
        """CREATE TABLE offer (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            product_id INTEGER NOT NULL REFERENCES product(id) ON DELETE CASCADE,
            url TEXT NOT NULL,
            canonical_url TEXT NOT NULL,
            store TEXT NOT NULL,
            price_cents INTEGER,
            previous_price_cents INTEGER,
            shipping_cents INTEGER,
            currency TEXT NOT NULL DEFAULT 'EUR',
            available INTEGER,
            variant TEXT,
            state TEXT NOT NULL,
            source TEXT NOT NULL,
            mode TEXT NOT NULL,
            last_read_at INTEGER,
            last_success_at INTEGER,
            last_error TEXT,
            price_changed_at INTEGER,
            confirmed_at INTEGER,
            UNIQUE(product_id, canonical_url)
        )""",
        """CREATE TABLE price (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            offer_id INTEGER NOT NULL REFERENCES offer(id) ON DELETE CASCADE,
            at INTEGER NOT NULL,
            price_cents INTEGER NOT NULL
        )""",
        "CREATE INDEX price_offer ON price(offer_id, at)",
        """CREATE TABLE read_log (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            offer_id INTEGER,
            product_id INTEGER NOT NULL,
            store TEXT NOT NULL,
            at INTEGER NOT NULL,
            ok INTEGER NOT NULL,
            mode TEXT NOT NULL,
            error TEXT
        )""",
        "CREATE INDEX read_log_store ON read_log(store, at)",
        """CREATE TABLE event (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            at INTEGER NOT NULL,
            type TEXT NOT NULL,
            product_id INTEGER,
            offer_id INTEGER,
            store TEXT,
            price_cents INTEGER
        )""",
        """CREATE TABLE watch (
            product_id INTEGER PRIMARY KEY REFERENCES product(id) ON DELETE CASCADE,
            reference_cents INTEGER,
            any_available INTEGER,
            below_target_notified INTEGER NOT NULL DEFAULT 0,
            saved_at INTEGER
        )""",
    )
}
