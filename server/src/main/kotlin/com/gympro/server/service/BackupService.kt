package com.gympro.server.service

import com.gympro.domain.dto.BackupResponse
import com.gympro.domain.model.AuditSeverity
import com.gympro.server.db.DatabaseHandle
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.slf4j.LoggerFactory
import java.io.File
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.UUID

class BackupService(
    private val dbHandle: DatabaseHandle,
    private val backupDirPath: String,
    private val maxRetentionCount: Int = 14,
) {
    private val logger = LoggerFactory.getLogger(BackupService::class.java)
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
        val filename = "gym-pro-backup-$stamp-$uniqueSuffix.db"
        val targetFile = File(dir, filename)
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

        val sizeBytes = targetFile.length()
        pruneOldBackups(dir)

        if (staffId != null) {
            transaction(dbHandle.database) {
                AuditService.appendInTx(
                    staffId = staffId,
                    actionType = "BACKUP_CREATED",
                    severity = AuditSeverity.INFO,
                    entityType = "SYSTEM",
                    entityId = filename,
                    description = "تهیه نسخه پشتیبان آنلاین ($filename - $sizeBytes بایت)",
                    metadataJson = """{"filename":"$filename","sizeBytes":$sizeBytes}""",
                    timestampMs = nowMs,
                )
            }
        }

        logger.info("Created SQLite online backup {} ({} bytes)", targetFile.absolutePath, sizeBytes)
        return BackupResponse(
            filename = filename,
            sizeBytes = sizeBytes,
            createdAtMs = nowMs,
        )
    }

    private fun pruneOldBackups(dir: File) {
        val backups = dir.listFiles { file ->
            file.isFile && file.name.startsWith("gym-pro-backup-") && file.name.endsWith(".db")
        }?.sortedByDescending { it.lastModified() } ?: return

        if (backups.size > maxRetentionCount) {
            backups.drop(maxRetentionCount).forEach { old ->
                if (old.delete()) {
                    logger.info("Pruned old backup {}", old.name)
                }
            }
        }
    }
}
