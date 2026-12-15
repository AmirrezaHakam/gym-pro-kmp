package com.gympro.server

import com.gympro.domain.dto.AuthResponse
import com.gympro.domain.dto.BackupResponse
import com.gympro.domain.dto.BackupVerifyResponse
import com.gympro.domain.dto.LoginRequest
import com.gympro.server.config.ServerConfig
import com.gympro.server.db.AuditLogsTable
import com.gympro.server.db.DatabaseFactory
import com.gympro.server.db.DatabaseHandle
import com.gympro.server.db.tryLockDatabase
import com.gympro.server.service.BackupService
import com.gympro.server.service.SeedService
import com.gympro.server.service.snapshotJdbcUrl
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.testApplication
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.nio.file.Files
import java.nio.file.Path
import java.sql.DriverManager
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class BackupRestoreCliTest {
    private val key = "test-backup-restore-passphrase-2026!"

    @Test
    fun `encrypted restore preserves the target on wrong key and restores rows with the original key`() =
        inTempDir { dir ->
            val source = dir.resolve("source.db")
            val target = dir.resolve("live with spaces.db")
            val backup = createBackup(source, dir, key)
            createGymProDb(target, "new")
            val wal = target.resolveSibling("${target.fileName}-wal")
            val shm = target.resolveSibling("${target.fileName}-shm")
            Files.writeString(wal, "old WAL")
            Files.writeString(shm, "old SHM")
            val oldBytes = Files.readAllBytes(target)
            val expectedRows = memberAndShiftRows(source)

            assertEquals(3, restore(backup, target, key = "wrong-key"))
            assertContentEquals(oldBytes, Files.readAllBytes(target))
            assertEquals("old WAL", Files.readString(wal))
            assertEquals("old SHM", Files.readString(shm))
            assertFalse(Files.exists(target.resolveSibling("${target.fileName}.restore.tmp")))
            assertTrue(safetyCopies(dir).isEmpty())

            assertEquals(0, restore(backup, target, key))
            assertEquals(expectedRows, memberAndShiftRows(target))
            val safety = safetyCopies(dir).single()
            assertTrue(Regex("""live with spaces\.db\.pre-restore-\d{8}-\d{6}\.bak""").matches(safety.fileName.toString()))
            assertContentEquals(oldBytes, Files.readAllBytes(safety))
            assertEquals("old WAL", Files.readString(safety.resolveSibling("${safety.fileName}-wal")))
            assertEquals("old SHM", Files.readString(safety.resolveSibling("${safety.fileName}-shm")))
            assertFalse(Files.exists(wal))
            assertFalse(Files.exists(shm))
            assertFalse(Files.exists(target.resolveSibling("${target.fileName}.restore.tmp")))
        }

    @Test
    fun `tampered ciphertext and unrelated SQLite files cannot replace the target`() =
        inTempDir { dir ->
            val backup = createBackup(dir.resolve("source.db"), dir, key)
            val bytes = Files.readAllBytes(backup)
            bytes[bytes.lastIndex] = (bytes.last().toInt() xor 1).toByte()
            Files.write(backup, bytes)
            val target = dir.resolve("live.db")
            createGymProDb(target, "new")
            val original = Files.readAllBytes(target)

            // Also exercise detection by header when the encrypted file lacks the .enc extension.
            val renamed = Files.move(backup, dir.resolve("tampered.db"))
            assertEquals(3, restore(renamed, target, key))
            val unrelated = dir.resolve("unrelated.db")
            DriverManager.getConnection("jdbc:sqlite:$unrelated").use { connection ->
                connection.createStatement().use { it.execute("CREATE TABLE unrelated (id INTEGER PRIMARY KEY)") }
            }
            assertEquals(3, restore(unrelated, target))
            assertContentEquals(original, Files.readAllBytes(target))
            assertTrue(safetyCopies(dir).isEmpty())
            assertFalse(Files.exists(target.resolveSibling("live.db.restore.tmp")))
        }

    @Test
    fun `force cannot overwrite a locked database and plaintext restores after unlock`() =
        inTempDir { dir ->
            val source = dir.resolve("source.db")
            val backup = createBackup(source, dir, key = null)
            val target = dir.resolve("live.db")
            createGymProDb(target, "new")
            val original = Files.readAllBytes(target)
            assertNotNull(tryLockDatabase(target)).use {
                assertEquals(4, restore(backup, target))
                assertContentEquals(original, Files.readAllBytes(target))
                assertTrue(safetyCopies(dir).isEmpty())
            }
            assertEquals(0, restore(backup, target))
            assertEquals(memberAndShiftRows(source), memberAndShiftRows(target))
        }

    @Test
    fun `owner and manager verify latest encrypted backup while receptionist is forbidden`() =
        inTempDir { dir ->
            testApplication {
                var db: DatabaseHandle? = null
                application {
                    db = gymProModule(
                        ServerConfig(
                            env = "development",
                            dbUrl = "jdbc:sqlite:${dir.resolve("server.db")}",
                            backupDir = dir.resolve("backups").toString(),
                            backupEncryptionKey = key,
                            demoSeedEnabled = true,
                            enableBackupScheduler = false,
                        ),
                    )
                }
                val client = createClient { install(ContentNegotiation) { json() } }
                val owner = client.login("owner", "Owner@1234")
                val manager = client.login("manager", "Manager@1234")
                val receptionist = client.login("reception", "Recep@1234")

                val missing = client.post(VERIFY_PATH) {
                    header(HttpHeaders.Authorization, "Bearer $owner")
                }.also { assertEquals(HttpStatusCode.OK, it.status) }.body<BackupVerifyResponse>()
                assertFalse(missing.valid)
                assertEquals("هیچ فایل پشتیبانی برای بررسی یافت نشد.", missing.messageFa)

                val backup = client.post("/api/v1/admin/backup") {
                    header(HttpHeaders.Authorization, "Bearer $owner")
                    header("Idempotency-Key", "backup-verify-test")
                }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<BackupResponse>()
                for (token in listOf(owner, manager)) {
                    val result = client.post(VERIFY_PATH) {
                        header(HttpHeaders.Authorization, "Bearer $token")
                    }.also { assertEquals(HttpStatusCode.OK, it.status) }.body<BackupVerifyResponse>()
                    assertTrue(result.valid, result.messageFa)
                    assertTrue(result.encrypted)
                    assertEquals(backup.filename, result.filename)
                    assertEquals(backup.sizeBytes, result.sizeBytes)
                    assertEquals("ok", result.integrityCheck)
                    assertTrue(result.auditChainValid)
                    assertTrue(result.verifiedAtMs >= backup.createdAtMs)
                }

                val forbidden = client.post(VERIFY_PATH) {
                    header(HttpHeaders.Authorization, "Bearer $receptionist")
                }
                assertEquals(HttpStatusCode.Forbidden, forbidden.status)
                assertEquals(3, transaction(checkNotNull(db).database) {
                    AuditLogsTable.selectAll().where { AuditLogsTable.actionType eq "BACKUP_VERIFIED" }.count().toInt()
                })
            }
        }

    private fun createBackup(source: Path, dir: Path, key: String?): Path {
        createGymProDb(source, "original")
        return DatabaseFactory.init("jdbc:sqlite:$source").use { db ->
            val backup = BackupService(db, dir.toString(), encryptionKey = key, allowPlaintextBackup = key == null)
                .createOnlineBackup(staffId = null)
            dir.resolve(backup.filename)
        }
    }

    private fun createGymProDb(path: Path, label: String) {
        DatabaseFactory.init("jdbc:sqlite:$path").use { db ->
            SeedService.seedIfEmpty(db.database, ServerConfig(
                env = "development",
                seedEnabled = true,
                demoSeedEnabled = false,
                seedOwnerPassword = "OwnerPassword123",
            ))
            db.dataSource.connection.use { connection ->
                connection.createStatement().use { statement ->
                    statement.executeUpdate(
                        """
                        INSERT INTO members (id, member_code, full_name, mobile, created_at_ms, updated_at_ms)
                        VALUES ('member-$label', 'M-01', 'Member $label', '09120000000', 100, 100)
                        """.trimIndent(),
                    )
                    statement.executeUpdate(
                        """
                        INSERT INTO shifts (id, title, opened_by_staff_id, status, opened_at_ms, opening_cash_toman)
                        SELECT 'shift-$label', 'Shift $label', id, 'OPEN', 200, 12500 FROM staff_users WHERE role = 'OWNER'
                        """.trimIndent(),
                    )
                }
                connection.commit()
            }
        }
    }

    private fun memberAndShiftRows(path: Path): List<List<String?>> =
        DriverManager.getConnection(snapshotJdbcUrl(path)).use { connection ->
            connection.createStatement().use { statement ->
                listOf("members", "shifts").map { table ->
                    statement.executeQuery("SELECT * FROM $table").use { rows ->
                        assertTrue(rows.next())
                        (1..rows.metaData.columnCount).map(rows::getString).also { assertFalse(rows.next()) }
                    }
                }
            }
        }

    private fun restore(backup: Path, target: Path, key: String? = null): Int = BackupRestoreCli.run(
        listOf("--backup", backup.toString(), "--target", target.toString(), "--force") +
            if (key == null) emptyList() else listOf("--key", key),
    )

    private fun safetyCopies(dir: Path): List<Path> = Files.list(dir).use { paths ->
        paths.filter { ".pre-restore-" in it.fileName.toString() && it.fileName.toString().endsWith(".bak") }.toList()
    }

    private fun inTempDir(block: (Path) -> Unit) {
        val dir = Files.createTempDirectory("gympro-restore-test-")
        try {
            block(dir)
        } finally {
            dir.toFile().deleteRecursively()
        }
    }

    private suspend fun HttpClient.login(username: String, password: String): String =
        post("/api/v1/auth/login") {
            contentType(ContentType.Application.Json)
            setBody(LoginRequest(username, password, "restore-$username", "Restore test"))
        }.also { assertEquals(HttpStatusCode.OK, it.status) }.body<AuthResponse>().accessToken

    private companion object {
        const val VERIFY_PATH = "/api/v1/admin/backup/verify-latest"
    }
}
