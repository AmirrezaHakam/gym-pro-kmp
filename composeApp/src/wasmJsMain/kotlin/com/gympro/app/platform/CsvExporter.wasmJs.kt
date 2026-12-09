@file:OptIn(ExperimentalWasmJsInterop::class)

package com.gympro.app.platform

private fun triggerBrowserCsvDownload(filename: String, content: String): Unit = js(
    """((name, text) => {
        const blob = new Blob([text], { type: 'text/csv;charset=utf-8;' });
        const url = URL.createObjectURL(blob);
        const a = document.createElement('a');
        a.href = url;
        a.download = name;
        document.body.appendChild(a);
        a.click();
        document.body.removeChild(a);
        setTimeout(() => URL.revokeObjectURL(url), 1000);
    })(filename, content)"""
)

actual suspend fun saveCsvReport(filename: String, csvContent: String): Result<String> = runCatching {
    val safeName = filename.replace(Regex("[^a-zA-Z0-9._-]"), "_")
    val normalized = if (csvContent.startsWith("\uFEFF")) csvContent else "\uFEFF$csvContent"
    triggerBrowserCsvDownload(safeName, normalized)
    safeName
}
