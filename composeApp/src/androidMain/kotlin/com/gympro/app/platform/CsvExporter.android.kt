package com.gympro.app.platform

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koin.core.context.GlobalContext
import java.io.File

actual suspend fun saveCsvReport(filename: String, csvContent: String): Result<String> =
    withContext(Dispatchers.IO) {
        runCatching {
            val safeName = filename.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val context = GlobalContext.getOrNull()?.getOrNull<Context>()
                ?: error("Android context is unavailable")
            val targetDir = context.getExternalFilesDir("exports")
                ?: File(context.filesDir, "exports")
            targetDir.mkdirs()
            val normalized = if (csvContent.startsWith("\uFEFF")) csvContent else "\uFEFF$csvContent"
            val targetFile = File(targetDir, safeName)
            targetFile.writeText(normalized, Charsets.UTF_8)
            targetFile.absolutePath
        }
    }
