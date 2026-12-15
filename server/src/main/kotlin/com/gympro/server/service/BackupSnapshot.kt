package com.gympro.server.service

import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.sql.DriverManager

internal fun isEncryptedBackup(path: Path): Boolean =
    path.fileName.toString().endsWith(".db.enc", ignoreCase = true) ||
        Files.newInputStream(path).use { it.readNBytes(4).contentEquals("GMPB".encodeToByteArray()) }

internal fun stageBackup(source: Path, target: Path, encrypted: Boolean, key: String?) {
    if (encrypted) {
        BackupCrypto.decryptFile(source.toFile(), target.toFile(), requireNotNull(key))
    } else {
        Files.newInputStream(source).use { input ->
            Files.newOutputStream(target).use { input.copyTo(it) }
        }
    }
}

// Staged snapshots are standalone files. Immutable access prevents SQLite from consulting
// or creating WAL/SHM sidecars while inspecting a snapshot.
internal fun snapshotJdbcUrl(path: Path): String =
    "jdbc:sqlite:${path.toUri().toASCIIString()}?mode=ro&immutable=1"

internal fun checkBackupSnapshot(jdbcUrl: String): String =
    DriverManager.getConnection(jdbcUrl).use { connection ->
        connection.createStatement().use { statement ->
            val integrity = statement.executeQuery("PRAGMA integrity_check;").use { rows ->
                if (rows.next() && rows.getString(1) == "ok" && !rows.next()) "ok" else "failed"
            }
            if (integrity != "ok") return integrity
            val isGymPro = statement.executeQuery(
                """
                SELECT COUNT(*) FROM sqlite_master WHERE type = 'table'
                AND name IN ('flyway_schema_history', 'members', 'shifts', 'audit_logs')
                """.trimIndent(),
            ).use { it.next() && it.getInt(1) == 4 }
            if (!isGymPro) throw IOException("The snapshot does not contain the GymPro schema.")
            integrity
        }
    }
