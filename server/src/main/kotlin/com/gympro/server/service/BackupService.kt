package com.gympro.server.service

import com.gympro.domain.dto.BackupResponse
import com.gympro.domain.model.AuditSeverity
import com.gympro.server.db.DatabaseHandle
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.slf4j.LoggerFactory
import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.UUID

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
) {
    private val logger = LoggerFactory.getLogger(BackupService::class.java)
    private val retentionDays: Int = backupRetentionDays.coerceAtLeast(1)
    private val fileFormatter = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")
        .withZone(ZoneOffset.UTC)

    @Synchronized
    fun createOnlineBackup(staffId: String?): BackupResponse {
        val dir = File(backupDirPath)
        if (!dir.exists()) {
            dir.mkdirs()
        }

        val nowMs = System.currentTimeMillis()
        val stamp = fileFormatter.format(Instant.ofEpochMilli(nowMs))
        val uniqueSuffix = UUID.randomUUID().toString().take(6)
        val baseName = "gym-pro-backup-$stamp-$uniqueSuffix"

        val activeEncryptionKey = encryptionKey?.trim()?.takeIf { it.isNotEmpty() }
        val finalFile: File
        val isEncrypted: Boolean

        if (activeEncryptionKey != null) {
            val tempPlainFile = File(dir, "$baseName.tmp.db")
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
        val dir = File(backupDirPath)
        if (!dir.isDirectory) {
            return LatestBackupInfo(lastBackupAtMs = null, lastBackupEncrypted = false)
        }
        val newest = listBackupFiles(dir).maxByOrNull { it.lastModified() }
            ?: return LatestBackupInfo(lastBackupAtMs = null, lastBackupEncrypted = false)
        return LatestBackupInfo(
            lastBackupAtMs = newest.lastModified(),
            lastBackupEncrypted = newest.name.endsWith(".db.enc"),
        )
    }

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
                try {
                    Files.move(
                        partTarget.toPath(),
                        finalTarget.toPath(),
                        StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING,
                    )
                } catch (_: AtomicMoveNotSupportedException) {
                    Files.move(
                        partTarget.toPath(),
                        finalTarget.toPath(),
                        StandardCopyOption.REPLACE_EXISTING,
                    )
                }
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
