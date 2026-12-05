package pt.walintel.server.store

import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.time.Clock
import java.time.LocalDate

class Backups(private val dataDir: Path, private val clock: Clock) {
    private val dir: Path get() = dataDir.resolve("backups")

    /** Copia diária (VACUUM INTO) para backups/walintel-AAAA-MM-DD.db; guarda as 7 mais recentes. */
    fun runDaily(db: WishlistStore) {
        Files.createDirectories(dir)
        Files.list(dir).use { s -> s.filter { it.fileName.toString().endsWith(".tmp") }.toList() }
            .forEach { Files.deleteIfExists(it) }
        val target = dir.resolve("walintel-${LocalDate.now(clock)}.db")
        if (!Files.exists(target)) {
            val tmp = dir.resolve(target.fileName.toString() + ".tmp")
            try {
                db.backupTo(tmp)
                try {
                    Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE)
                } catch (_: AtomicMoveNotSupportedException) {
                    Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING)
                }
            } finally {
                Files.deleteIfExists(tmp)
            }
        }
        val all = Files.list(dir).use { s ->
            s.filter { it.fileName.toString().matches(Regex("walintel-\\d{4}-\\d{2}-\\d{2}\\.db")) }
                .sorted().toList()
        }
        all.dropLast(7).forEach { Files.deleteIfExists(it) }
    }
}
