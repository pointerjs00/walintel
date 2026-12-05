package pt.walintel.server.store

import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermissions
import java.security.SecureRandom
import java.util.Base64

object Token {
    private const val FILE = "token"

    /** Só leitura (caminho dos pedidos): nunca cria nada. Ficheiro em falta ou vazio = null. */
    fun read(dataDir: Path): String? {
        val f = dataDir.resolve(FILE)
        return try {
            Files.readString(f).trim().takeIf { it.isNotEmpty() }
        } catch (_: java.io.IOException) {
            null
        }
    }

    /** Arranque: lê o código existente ou cria um. */
    fun loadOrCreate(dataDir: Path): String = read(dataDir) ?: rotate(dataDir)

    /** Escreve um ficheiro temporário na mesma pasta e troca-o atomicamente: o ficheiro nunca aparece vazio. */
    fun rotate(dataDir: Path): String {
        Files.createDirectories(dataDir)
        val bytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        val target = dataDir.resolve(FILE)
        val tmp = dataDir.resolve("$FILE.tmp")
        Files.deleteIfExists(tmp)
        try {
            Files.createFile(tmp, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")))
        } catch (_: UnsupportedOperationException) {
            Files.createFile(tmp)
        }
        try {
            Files.writeString(tmp, token)
            // No Windows a troca pode falhar um instante se alguém estiver a ler o ficheiro: tenta de novo.
            var attempt = 0
            while (true) {
                try {
                    try {
                        Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                    } catch (_: AtomicMoveNotSupportedException) {
                        Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING)
                    }
                    break
                } catch (e: java.nio.file.AccessDeniedException) {
                    if (++attempt >= 50) throw e
                    Thread.sleep(10)
                }
            }
        } finally {
            Files.deleteIfExists(tmp)
        }
        return token
    }
}
