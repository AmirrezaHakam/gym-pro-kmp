package com.gympro.server

import com.gympro.server.db.canonicalDatabasePath
import com.gympro.server.db.sqliteFilePath
import com.gympro.server.db.tryLockDatabase
import com.gympro.server.service.BackupCrypto
import com.gympro.server.service.checkBackupSnapshot
import com.gympro.server.service.isEncryptedBackup
import com.gympro.server.service.snapshotJdbcUrl
import com.gympro.server.service.stageBackup
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.sql.SQLException
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import javax.crypto.AEADBadTagException

object BackupRestoreCli {
    private const val USAGE = "Usage: restore --backup <path> [--target <path>] [--key <passphrase>] [--force]"
    private const val BAD_BACKUP = "Wrong backup encryption key or corrupted backup file"
    private const val LOCKED = "Could not replace the target database. Stop the GymPro server first and check file permissions."
    private val stampFormat = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneOffset.UTC)

    fun run(args: List<String>): Int = try {
        val options = parse(args)
        val target = options.target?.let { Path.of(it) } ?: defaultTarget()
        restore(
            backup = Path.of(options.backup),
            target = target,
            passphrase = options.key ?: System.getenv("GYM_BACKUP_ENCRYPTION_KEY")?.trim(),
            force = options.force,
        )
    } catch (ex: IllegalArgumentException) {
        fail(2, "${ex.message}\n$USAGE")
    } catch (_: IOException) {
        fail(4, LOCKED)
    }

    private fun restore(backup: Path, target: Path, passphrase: String?, force: Boolean): Int {
        if (!Files.isRegularFile(backup)) return fail(2, "Backup file does not exist or is not a regular file: $backup")
        val encrypted = try {
            isEncryptedBackup(backup)
        } catch (_: IOException) {
            return fail(3, BAD_BACKUP)
        }
        if (encrypted && passphrase.isNullOrBlank()) {
            return fail(2, "An encrypted backup requires --key or GYM_BACKUP_ENCRYPTION_KEY.")
        }

        val destination = canonicalDatabasePath(target)
        if (Files.exists(destination) && !Files.isRegularFile(destination)) {
            return fail(2, "The target must be a regular database file: $destination")
        }
        val wal = sibling(destination, "-wal")
        val shm = sibling(destination, "-shm")
        if (listOf(destination, wal, shm).any { Files.exists(it) && Files.isSameFile(backup, it) }) {
            return fail(2, "The backup and restore target must be different files.")
        }

        val lock = tryLockDatabase(destination) ?: return fail(4, LOCKED)
        lock.use {
            val staging = sibling(destination, ".restore.tmp")
            Files.createFile(staging)
            try {
                try {
                    stageBackup(backup, staging, encrypted, passphrase)
                    if (checkBackupSnapshot(snapshotJdbcUrl(staging)) != "ok") {
                        return fail(3, "SQLite integrity_check failed. The target database was not changed.")
                    }
                } catch (_: AEADBadTagException) {
                    return fail(3, BAD_BACKUP)
                } catch (_: SQLException) {
                    return fail(3, "$BAD_BACKUP. SQLite could not read the backup.")
                } catch (ex: IOException) {
                    return fail(3, "$BAD_BACKUP. ${ex.message.orEmpty()}")
                }

                if (!force) {
                    println("Stop GymPro before restoring. This will replace the target database: $destination")
                    println("ابتدا سرور GymPro را متوقف کنید. پایگاه دادهٔ مقصد جایگزین خواهد شد.")
                    print("Type YES to continue / برای ادامه YES را وارد کنید: ")
                    System.out.flush()
                    if (readlnOrNull()?.trim() != "YES") return fail(1, "Restore cancelled.")
                }

                val safety = replaceDatabase(staging, destination, listOf(wal, shm))
                println("Restore completed. SQLite integrity_check: ok. Target: $destination")
                safety?.let { println("Pre-restore safety backup: $it") }
                return 0
            } finally {
                BackupCrypto.secureDelete(staging.toFile())
            }
        }
    }

    private fun replaceDatabase(staging: Path, target: Path, sidecars: List<Path>): Path? {
        val safety = if (Files.exists(target) || sidecars.any { Files.exists(it) }) safetyPath(target) else null
        val copies = linkedMapOf<Path, Path>()
        if (safety != null) {
            try {
                for (file in listOf(target) + sidecars) {
                    if (!Files.exists(file)) continue
                    val copy = sibling(safety, file.fileName.toString().removePrefix(target.fileName.toString()))
                    copies[file] = copy
                    Files.copy(file, copy)
                }
            } catch (ex: IOException) {
                copies.values.forEach { runCatching { Files.deleteIfExists(it) } }
                throw ex
            }
        }

        val removed = mutableListOf<Path>()
        try {
            for (file in sidecars) {
                if (Files.deleteIfExists(file)) removed.add(file)
            }
            try {
                Files.move(staging, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(staging, target, StandardCopyOption.REPLACE_EXISTING)
            }
        } catch (ex: IOException) {
            val rollback = if (target in copies && Files.notExists(target)) listOf(target) + removed else removed
            for (file in rollback) {
                try {
                    Files.copy(copies.getValue(file), file)
                } catch (_: IOException) {
                    System.err.println("Could not put $file back. Its safety copy is ${copies.getValue(file)}.")
                }
            }
            throw ex
        }
        return safety
    }

    private fun safetyPath(target: Path): Path {
        var stamp = Instant.now()
        while (true) {
            val candidate = sibling(target, ".pre-restore-${stampFormat.format(stamp)}.bak")
            if (listOf("", "-wal", "-shm").none { Files.exists(sibling(candidate, it)) }) return candidate
            stamp = stamp.plusSeconds(1)
        }
    }

    private fun sibling(path: Path, suffix: String): Path = path.resolveSibling("${path.fileName}$suffix")

    private fun defaultTarget(): Path {
        val url = System.getenv("GYM_DB_URL")?.takeIf { it.isNotBlank() } ?: "jdbc:sqlite:./data/gym-pro.db"
        return requireNotNull(sqliteFilePath(url)) { "GYM_DB_URL must name a SQLite file or --target must be supplied." }
    }

    private fun fail(code: Int, message: String): Int {
        System.err.println(message)
        return code
    }

    private data class Options(val backup: String, val target: String?, val key: String?, val force: Boolean)

    private fun parse(args: List<String>): Options {
        val values = mutableMapOf<String, String>()
        var force = false
        var index = 0
        while (index < args.size) {
            val flag = args[index++]
            if (flag == "--force") {
                require(!force) { "Duplicate --force." }
                force = true
                continue
            }
            require(flag in setOf("--backup", "--target", "--key")) { "Unknown restore option." }
            require(flag !in values) { "Duplicate $flag." }
            val value = args.getOrNull(index++)
            require(!value.isNullOrBlank() && (flag == "--key" || !value.startsWith("--"))) { "$flag requires a value." }
            values[flag] = value
        }
        return Options(requireNotNull(values["--backup"]) { "--backup is required." }, values["--target"], values["--key"], force)
    }
}
