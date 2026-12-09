package com.gympro.server.service

import com.gympro.domain.dto.SystemHealthDto
import com.gympro.server.config.ServerConfig
import com.gympro.server.db.DatabaseHandle
import com.gympro.server.ws.LiveMetricsBroadcaster
import java.io.File
import java.io.RandomAccessFile
import java.nio.charset.StandardCharsets

class SystemHealthService(
    private val config: ServerConfig,
    private val dbHandle: DatabaseHandle,
    private val backupService: BackupService,
    private val broadcaster: LiveMetricsBroadcaster,
    private val startedAtMs: Long = System.currentTimeMillis(),
) {
    fun getHealth(nowMs: Long = System.currentTimeMillis()): SystemHealthDto {
        val dbOk = runCatching {
            dbHandle.dataSource.connection.use { conn ->
                conn.createStatement().use { stmt ->
                    stmt.executeQuery("SELECT 1").use { rs ->
                        rs.next() && rs.getInt(1) == 1
                    }
                }
            }
        }.getOrDefault(false)

        val (dbSizeBytes, dbDiskFreeBytes) = resolveDbMetrics()
        val backupDiskFreeBytes = resolveFreeBytes(File(config.backupDir))
        val lowDiskWarning =
            dbDiskFreeBytes < LOW_DISK_WARNING_BYTES ||
                backupDiskFreeBytes < LOW_DISK_WARNING_BYTES

        val latest = backupService.latestBackupInfo()
        val backupStatus = when {
            latest.lastBackupAtMs == null -> "MISSING"
            nowMs - latest.lastBackupAtMs > BACKUP_STALE_MS -> "STALE"
            else -> "OK"
        }

        val systemInfo = SystemInfoService.getSystemInfo(config)
        val uptimeSeconds = ((nowMs - startedAtMs) / 1000L).coerceAtLeast(0L)

        return SystemHealthDto(
            version = systemInfo.version,
            uptimeSeconds = uptimeSeconds,
            dbStatus = if (dbOk) "ok" else "error",
            dbSizeBytes = dbSizeBytes,
            dbDiskFreeBytes = dbDiskFreeBytes,
            backupDiskFreeBytes = backupDiskFreeBytes,
            lowDiskWarning = lowDiskWarning,
            lastBackupAtMs = latest.lastBackupAtMs,
            lastBackupEncrypted = latest.lastBackupEncrypted,
            backupStatus = backupStatus,
            activeWebSocketClients = broadcaster.activeClientCount(),
        )
    }

    fun readRecentLogs(requestedLines: Int): String {
        val lineLimit = requestedLines.coerceIn(1, 500)
        val logFile = File(config.logDir, "gympro-server.log")
        if (!logFile.isFile) {
            return ""
        }
        val tailLines = readTailLines(logFile, lineLimit)
        return tailLines.joinToString("\n") { sanitizeLogLine(it) }
    }

    private fun resolveDbMetrics(): Pair<Long, Long> {
        val url = config.dbUrl
        if (!url.startsWith("jdbc:sqlite:") || url.contains(":memory:")) {
            return 0L to resolveFreeBytes(File("."))
        }
        val filePath = url.removePrefix("jdbc:sqlite:").substringBefore("?")
        val dbFile = File(filePath)
        val sizeBytes = dbFile.takeIf { it.isFile }?.length() ?: 0L
        val freeBytes = resolveFreeBytes(dbFile)
        return sizeBytes to freeBytes
    }

    private fun resolveFreeBytes(path: File): Long {
        var current: File? = path.absoluteFile
        while (current != null && !current.exists()) {
            current = current.parentFile
        }
        return current?.usableSpace ?: 0L
    }

    private fun readTailLines(file: File, maxLines: Int): List<String> {
        RandomAccessFile(file, "r").use { raf ->
            val fileLength = raf.length()
            if (fileLength <= 0L) return emptyList()

            var pointer = fileLength - 1
            var lineBreaks = 0
            val bytesReversed = ArrayList<Byte>(minOf(fileLength, 64_000L).toInt())

            while (pointer >= 0L) {
                raf.seek(pointer)
                val b = raf.readByte()
                if (b == '\n'.code.toByte()) {
                    if (pointer < fileLength - 1) {
                        lineBreaks++
                        if (lineBreaks >= maxLines) {
                            break
                        }
                    }
                }
                bytesReversed.add(b)
                pointer--
            }

            val ordered = ByteArray(bytesReversed.size)
            for (i in bytesReversed.indices) {
                ordered[i] = bytesReversed[bytesReversed.size - 1 - i]
            }
            val text = String(ordered, StandardCharsets.UTF_8)
            return text.lines()
                .let { lines -> if (lines.isNotEmpty() && lines.last().isEmpty()) lines.dropLast(1) else lines }
                .takeLast(maxLines)
        }
    }

    private fun sanitizeLogLine(line: String): String =
        line
            .replace(BEARER_REGEX, "Bearer ***REDACTED***")
            .replace(TOKEN_QUERY_REGEX, "$1***REDACTED***")

    companion object {
        const val LOW_DISK_WARNING_BYTES = 500L * 1024L * 1024L
        const val BACKUP_STALE_MS = 26L * 60L * 60L * 1000L

        private val BEARER_REGEX = Regex("""(?i)\bBearer\s+[A-Za-z0-9\-._~+/]+=*""")
        private val TOKEN_QUERY_REGEX = Regex("""(?i)([?&](?:token|accessToken|refreshToken|password)=)[^&\s]+""")
    }
}
