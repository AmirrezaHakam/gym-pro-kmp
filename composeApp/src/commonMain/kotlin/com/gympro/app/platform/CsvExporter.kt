package com.gympro.app.platform

expect suspend fun saveCsvReport(filename: String, csvContent: String): Result<String>
