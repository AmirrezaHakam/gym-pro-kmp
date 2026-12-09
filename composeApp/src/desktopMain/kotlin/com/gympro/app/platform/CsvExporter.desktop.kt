package com.gympro.app.platform

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

actual suspend fun saveCsvReport(filename: String, csvContent: String): Result<String> =
    withContext(Dispatchers.IO) {
        runCatching {
            val safeName = filename.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val userHome = System.getProperty("user.home").orEmpty().ifBlank { "." }
            val downloadsDir = File(userHome, "Downloads")
            val targetDir = if (downloadsDir.isDirectory && downloadsDir.canWrite()) {
                downloadsDir
            } else {
                File(userHome, ".gympro/exports").apply { mkdirs() }
            }
            val normalized = if (csvContent.startsWith("\uFEFF")) csvContent else "\uFEFF$csvContent"
            val targetFile = File(targetDir, safeName)
            targetFile.writeText(normalized, Charsets.UTF_8)
            targetFile.absolutePath
        }
    }
