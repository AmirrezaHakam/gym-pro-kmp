package com.gympro.server.db

import java.io.Closeable
import java.net.URI
import java.nio.channels.FileChannel
import java.nio.channels.OverlappingFileLockException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption

internal fun sqliteFilePath(dbUrl: String): Path? {
    if (!dbUrl.startsWith("jdbc:sqlite:")) return null
    if (dbUrl.substringAfter('?').split('&').any { it.equals("mode=memory", ignoreCase = true) }) return null
    val location = dbUrl.removePrefix("jdbc:sqlite:").substringBefore('?')
    if (location.isBlank() || location == ":memory:" || location == "file::memory:") return null
    if (!location.startsWith("file:")) return Path.of(location)
    val uri = URI.create(location)
    return if (uri.isOpaque) Path.of(uri.schemeSpecificPart) else Path.of(uri)
}

internal fun canonicalDatabasePath(path: Path): Path {
    val absolute = path.toAbsolutePath().normalize()
    Files.createDirectories(absolute.parent)
    return if (Files.exists(absolute)) absolute.toRealPath()
    else absolute.parent.toRealPath().resolve(absolute.fileName)
}

/** The server and offline restore hold the same lock for as long as they own the DB. */
internal fun tryLockDatabase(path: Path): Closeable? {
    val target = canonicalDatabasePath(path)
    // Keep the lock file in place so processes always lock the same file.
    val lockFile = target.resolveSibling("${target.fileName}.gympro.lock")
    val channel = FileChannel.open(lockFile, StandardOpenOption.CREATE, StandardOpenOption.WRITE)
    var acquired = false
    try {
        val lock = channel.tryLock() ?: return null
        acquired = true
        return Closeable { channel.use { lock.release() } }
    } catch (_: OverlappingFileLockException) {
        return null
    } finally {
        if (!acquired) channel.close()
    }
}
