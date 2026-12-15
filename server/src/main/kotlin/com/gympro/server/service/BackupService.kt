package com.gympro.server.service

import com.gympro.domain.dto.BackupResponse
import com.gympro.domain.dto.BackupVerifyResponse
import com.gympro.domain.model.AuditSeverity
import com.gympro.server.db.DatabaseHandle
import com.gympro.server.plugins.AppException
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.transactions.TransactionManager
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.slf4j.LoggerFactory
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.UUID
import javax.crypto.AEADBadTagException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

data class LatestBackupInfo(
    val lastBackupAtMs: Long?,
    val lastBackupEncrypted: Boolean,
)

class BackupService(
    private val dbHandle: DatabaseHandle,
    private val backupDirPath: String,
    private val encryptionKey: String? = null,
    backupRetentionDays: Int = 30,
    private val offsiteDirPath: String? = null,
    private val allowPlaintextBackup: Boolean = false,
) {
    private val logger = LoggerFactory.getLogger(BackupService::class.java)
    private val retentionDays: Int = backupRetentionDays.coerceAtLeast(1)
    private val fileFormatter = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")
        .withZone(ZoneOffset.UTC)

    internal fun scheduleIn(scope: CoroutineScope, interval: Duration) {
        scope.launch {
            delay(30.seconds)
            while (isActive) {
                try {
                    createOnlineBackup(staffId = null)
                } catch (ex: CancellationException) {
                    throw ex
                } catch (ex: Exception) {
                    logger.warn("Scheduled backup failed", ex)
                }
                delay(interval)
            }
        }
    }

    @Synchronized
    fun createOnlineBackup(staffId: String?): BackupResponse {
        val activeEncryptionKey = encryptionKey?.trim()?.takeIf { it.isNotEmpty() }
        if (activeEncryptionKey == null && !allowPlaintextBackup) {
            throw AppException(
                HttpStatusCode.InternalServerError,
                "BACKUP_KEY_REQUIRED",
                "کلید رمزنگاری نسخه پشتیبان تنظیم نشده است.",
            )
        }

        val dir = File(backupDirPath)
        if (!dir.exists()) {
            dir.mkdirs()
        }

        val nowMs = System.currentTimeMillis()
        val stamp = fileFormatter.format(Instant.ofEpochMilli(nowMs))
        val uniqueSuffix = UUID.randomUUID().toString().take(6)
        val baseName = "gym-pro-backup-$stamp-$uniqueSuffix"

        val finalFile: File
        val isEncrypted: Boolean

        if (activeEncryptionKey != null) {
            val tempPlainFile = Files.createTempFile(dir.toPath(), ".sqlite-snapshot-", ".tmp").toFile()
            val encryptedFile = File(dir, "$baseName.db.enc")
            try {
                vacuumDatabaseInto(tempPlainFile)
                BackupCrypto.encryptFile(tempPlainFile, encryptedFile, activeEncryptionKey)
            } finally {
                BackupCrypto.secureDelete(tempPlainFile)
            }
            finalFile = encryptedFile
            isEncrypted = true
        } else {
            finalFile = File(dir, "$baseName.db")
            vacuumDatabaseInto(finalFile)
            isEncrypted = false
        }

        val filename = finalFile.name
        val sizeBytes = finalFile.length()

        offsiteDirPath?.trim()?.takeIf { it.isNotEmpty() }?.let { offsitePath ->
            copyToOffsiteSafely(finalFile, File(offsitePath))
        }

        pruneOldBackups(dir, nowMs)
        offsiteDirPath?.trim()?.takeIf { it.isNotEmpty() }?.let { offsitePath ->
            runCatching {
                val offsiteDir = File(offsitePath)
                if (offsiteDir.isDirectory) {
                    pruneOldBackups(offsiteDir, nowMs)
                }
            }.onFailure { ex ->
                logger.warn("Off-site backup pruning skipped for {}: {}", offsitePath, ex.message)
            }
        }

        if (staffId != null) {
            transaction(dbHandle.database) {
                AuditService.appendInTx(
                    staffId = staffId,
                    actionType = "BACKUP_CREATED",
                    severity = AuditSeverity.INFO,
                    entityType = "SYSTEM",
                    entityId = filename,
                    description = "تهیه نسخه پشتیبان آنلاین ($filename - $sizeBytes بایت)",
                    metadataJson = """{"filename":"$filename","sizeBytes":$sizeBytes,"encrypted":$isEncrypted}""",
                    timestampMs = nowMs,
                )
            }
        }

        logger.info(
            "Created SQLite online backup {} ({} bytes, encrypted={})",
            finalFile.absolutePath,
            sizeBytes,
            isEncrypted,
        )
        return BackupResponse(
            filename = filename,
            sizeBytes = sizeBytes,
            createdAtMs = nowMs,
            encrypted = isEncrypted,
        )
    }

    fun latestBackupInfo(): LatestBackupInfo {
        val newest = findLatestBackup()
            ?: return LatestBackupInfo(lastBackupAtMs = null, lastBackupEncrypted = false)
        return LatestBackupInfo(
            lastBackupAtMs = newest.lastModified(),
            lastBackupEncrypted = newest.name.endsWith(".db.enc"),
        )
    }

    @Synchronized
    fun verifyLatestBackup(actorStaffId: String): BackupVerifyResponse {
        val backup = findLatestBackup()
        val result = (backup?.let(::verifySnapshot) ?: BackupVerifyResponse(
            valid = false,
            messageFa = "هیچ فایل پشتیبانی برای بررسی یافت نشد.",
        )).copy(verifiedAtMs = System.currentTimeMillis())

        transaction(dbHandle.database) {
            AuditService.appendInTx(
                staffId = actorStaffId,
                actionType = "BACKUP_VERIFIED",
                severity = if (result.valid) AuditSeverity.INFO else AuditSeverity.WARNING,
                entityType = "SYSTEM",
                entityId = result.filename.ifEmpty { "backup" },
                description = result.messageFa,
                metadataJson = """{"valid":${result.valid},"encrypted":${result.encrypted}}""",
                timestampMs = result.verifiedAtMs,
            )
        }
        return result
    }

    private fun verifySnapshot(backup: File): BackupVerifyResponse {
        var result = BackupVerifyResponse(
            valid = false,
            filename = backup.name,
            encrypted = backup.name.endsWith(".db.enc"),
            sizeBytes = backup.length(),
            messageFa = "بررسی فایل پشتیبان انجام نشد.",
        )
        return try {
            val source = backup.toPath()
            val encrypted = isEncryptedBackup(source)
            result = result.copy(encrypted = encrypted)
            val key = encryptionKey?.trim()?.takeIf { it.isNotEmpty() }
            if (encrypted && key == null) {
                return result.copy(messageFa = "کلید رمزنگاری برای بررسی این نسخه پشتیبان تنظیم نشده است.")
            }

            val staging = Files.createTempFile("gympro-verify-", ".sqlite")
            try {
                stageBackup(source, staging, encrypted, key)
                val jdbcUrl = snapshotJdbcUrl(staging)
                result = result.copy(integrityCheck = checkBackupSnapshot(jdbcUrl))
                if (result.integrityCheck != "ok") {
                    return result.copy(messageFa = "بررسی یکپارچگی SQLite ناموفق بود.")
                }

                val snapshot = Database.connect(jdbcUrl, driver = "org.sqlite.JDBC")
                val chain = try {
                    AuditService.verifyChain(snapshot)
                } finally {
                    TransactionManager.closeAndUnregister(snapshot)
                }
                result.copy(
                    valid = chain.valid,
                    auditChainValid = chain.valid,
                    messageFa = if (chain.valid) "یکپارچگی نسخه پشتیبان و زنجیره حسابرسی تأیید شد."
                    else "زنجیره حسابرسی نسخه پشتیبان نامعتبر است.",
                )
            } finally {
                BackupCrypto.secureDelete(staging.toFile())
            }
        } catch (_: AEADBadTagException) {
            result.copy(messageFa = "کلید رمزنگاری نادرست است یا فایل پشتیبان آسیب دیده است.")
        } catch (ex: Exception) {
            logger.warn("Could not verify backup {}", backup.name, ex)
            result.copy(messageFa = "خواندن یا بررسی فایل پشتیبان ناموفق بود.")
        }
    }

    private fun findLatestBackup(): File? = listBackupFiles(File(backupDirPath)).maxByOrNull { it.lastModified() }

    private fun vacuumDatabaseInto(targetFile: File) {
        val normalizedPath = targetFile.toPath()
            .toAbsolutePath()
            .toString()
            .replace("\\", "/")
            .replace("'", "''")

        dbHandle.dataSource.connection.use { conn ->
            val prevAutoCommit = conn.autoCommit
            try {
                conn.autoCommit = true
                conn.createStatement().use { stmt ->
                    stmt.execute("PRAGMA wal_checkpoint(PASSIVE);")
                    stmt.execute("VACUUM INTO '$normalizedPath'")
                }
            } finally {
                runCatching { conn.autoCommit = prevAutoCommit }
            }
        }
    }

    private fun copyToOffsiteSafely(sourceFile: File, offsiteDir: File) {
        try {
            if (!offsiteDir.exists() && !offsiteDir.mkdirs()) {
                logger.warn("Off-site backup directory could not be created: {}", offsiteDir.absolutePath)
                return
            }
            if (!offsiteDir.isDirectory) {
                logger.warn("Off-site backup target is not a directory: {}", offsiteDir.absolutePath)
                return
            }

            val partTarget = File(offsiteDir, "${sourceFile.name}.part")
            val finalTarget = File(offsiteDir, sourceFile.name)
            try {
                Files.copy(sourceFile.toPath(), partTarget.toPath(), StandardCopyOption.REPLACE_EXISTING)
                Files.move(
                    partTarget.toPath(),
                    finalTarget.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING,
                )
                logger.info("Copied backup {} to off-site location {}", sourceFile.name, finalTarget.absolutePath)
            } finally {
                Files.deleteIfExists(partTarget.toPath())
            }
        } catch (ex: Exception) {
            logger.warn(
                "Off-site backup copy failed for {} -> {} (primary backup unaffected): {}",
                sourceFile.name,
                offsiteDir.absolutePath,
                ex.message,
            )
        }
    }

    private fun pruneOldBackups(dir: File, nowMs: Long) {
        val maxAgeMs = retentionDays.toLong() * 24L * 60L * 60L * 1000L
        val cutoffMs = nowMs - maxAgeMs
        listBackupFiles(dir).forEach { file ->
            if (file.lastModified() < cutoffMs) {
                if (file.delete()) {
                    logger.info("Pruned expired backup {} (older than {} days)", file.name, retentionDays)
                }
            }
        }
    }

    private fun listBackupFiles(dir: File): List<File> =
        dir.listFiles { file ->
            file.isFile &&
                file.name.startsWith("gym-pro-backup-") &&
                (file.name.endsWith(".db") || file.name.endsWith(".db.enc"))
        }?.toList().orEmpty()
}
