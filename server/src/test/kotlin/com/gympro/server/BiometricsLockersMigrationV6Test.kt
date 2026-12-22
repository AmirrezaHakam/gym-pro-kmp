package com.gympro.server

import com.gympro.server.db.DatabaseFactory
import java.nio.file.Files
import java.sql.Connection
import java.sql.SQLException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BiometricsLockersMigrationV6Test {

    private fun withMigratedDb(block: (Connection) -> Unit) {
        val dir = Files.createTempDirectory("gym-pro-v6-migration-")
        val dbFile = dir.resolve("test.db").toAbsolutePath()
        val handle = DatabaseFactory.init("jdbc:sqlite:$dbFile")
        try {
            handle.dataSource.connection.use { conn ->
                conn.autoCommit = true
                conn.createStatement().use { it.execute("PRAGMA foreign_keys = ON;") }
                block(conn)
            }
        } finally {
            handle.close()
        }
    }

    private fun Connection.exec(sql: String) {
        createStatement().use { it.executeUpdate(sql) }
    }

    private fun Connection.queryNullableString(sql: String): String? =
        createStatement().use { st ->
            st.executeQuery(sql).use { rs ->
                if (rs.next()) rs.getString(1) else null
            }
        }

    private fun schemaObjectNames(conn: Connection, type: String): Set<String> =
        conn.createStatement().use { st ->
            st.executeQuery("SELECT name FROM sqlite_master WHERE type = '$type'").use { rs ->
                buildSet {
                    while (rs.next()) add(rs.getString(1))
                }
            }
        }

    private fun columnNames(conn: Connection, table: String): Set<String> =
        conn.createStatement().use { st ->
            st.executeQuery("PRAGMA table_info($table)").use { rs ->
                buildSet {
                    while (rs.next()) add(rs.getString("name"))
                }
            }
        }

    private fun assertConstraintViolation(conn: Connection, token: String, sql: String) {
        val error = assertFailsWith<SQLException> { conn.exec(sql) }
        val message = error.message ?: ""
        assertTrue(
            message.contains(token, ignoreCase = true),
            "Expected SQLite '$token' constraint failure for [$sql], but got: $message",
        )
    }

    private fun Connection.insertMember(id: String) {
        exec(
            "INSERT INTO members (id, member_code, full_name, mobile, created_at_ms, updated_at_ms) " +
                "VALUES ('$id', 'CODE-$id', 'Member $id', 'MOBILE-$id', 1, 1)",
        )
    }

    @Test
    fun `fresh database migrates cleanly from V1 through V6`() = withMigratedDb { conn ->
        val versions = mutableListOf<Pair<String, Int>>()
        conn.createStatement().use { st ->
            st.executeQuery(
                "SELECT version, success FROM flyway_schema_history " +
                    "WHERE version IS NOT NULL ORDER BY installed_rank",
            ).use { rs ->
                while (rs.next()) versions += rs.getString("version") to rs.getInt("success")
            }
        }
        assertEquals(listOf("1", "2", "3", "4", "5", "6"), versions.map { it.first })
        assertTrue(versions.all { it.second == 1 }, "All Flyway migrations must succeed: $versions")

        val tables = schemaObjectNames(conn, "table")
        assertTrue(
            tables.containsAll(
                listOf("lockers", "locker_assignments", "biometric_credentials", "biometric_consents"),
            ),
            "Missing V6 tables, found: $tables",
        )

        val lockerColumns = columnNames(conn, "lockers")
        assertTrue(
            lockerColumns.containsAll(listOf("locker_number", "gender", "current_member_id", "assigned_at")),
            "Missing evolved lockers columns, found: $lockerColumns",
        )

        val checkInColumns = columnNames(conn, "check_ins")
        assertTrue(
            checkInColumns.containsAll(listOf("checked_out_at_ms", "entry_method", "exit_method", "device_id")),
            "Missing check_ins access columns, found: $checkInColumns",
        )

        val indexes = schemaObjectNames(conn, "index")
        assertTrue(
            indexes.containsAll(
                listOf(
                    "idx_lockers_status_gender_zone",
                    "idx_locker_assignments_locker",
                    "idx_locker_assignments_member",
                    "idx_biometric_credentials_member",
                ),
            ),
            "Missing V6 indexes, found: $indexes",
        )
    }

    @Test
    fun `lockers unique, default, not-null, check, and foreign-key constraints are enforced`() = withMigratedDb { conn ->
        conn.insertMember("m1")

        conn.exec(
            "INSERT INTO lockers (id, locker_number, status, updated_at_ms) " +
                "VALUES ('l1', 'A-01', 'AVAILABLE', 1000)",
        )
        assertEquals("ANY", conn.queryNullableString("SELECT gender FROM lockers WHERE id = 'l1'"))
        assertNull(conn.queryNullableString("SELECT current_member_id FROM lockers WHERE id = 'l1'"))
        assertNull(conn.queryNullableString("SELECT assigned_at FROM lockers WHERE id = 'l1'"))

        assertConstraintViolation(
            conn,
            "UNIQUE",
            "INSERT INTO lockers (id, locker_number, status, updated_at_ms) " +
                "VALUES ('l2', 'A-01', 'AVAILABLE', 1000)",
        )
        assertConstraintViolation(
            conn,
            "NOT NULL",
            "INSERT INTO lockers (id, locker_number, status, updated_at_ms) " +
                "VALUES ('l3', NULL, 'AVAILABLE', 1000)",
        )
        assertConstraintViolation(
            conn,
            "CHECK",
            "INSERT INTO lockers (id, locker_number, status, updated_at_ms, gender) " +
                "VALUES ('l4', 'C-03', 'AVAILABLE', 1000, 'OTHER')",
        )
        assertConstraintViolation(
            conn,
            "CHECK",
            "INSERT INTO lockers (id, locker_number, status, updated_at_ms) " +
                "VALUES ('l5', 'D-04', 'BROKEN', 1000)",
        )
        assertConstraintViolation(
            conn,
            "FOREIGN KEY",
            "INSERT INTO lockers (id, locker_number, status, updated_at_ms, current_member_id) " +
                "VALUES ('l6', 'E-05', 'AVAILABLE', 1000, 'missing-member')",
        )

        conn.exec(
            "INSERT INTO lockers (id, locker_number, status, updated_at_ms, gender, current_member_id, assigned_at) " +
                "VALUES ('l7', 'F-06', 'AVAILABLE', 1000, 'FEMALE', 'm1', '1700000000000')",
        )
        assertEquals("FEMALE", conn.queryNullableString("SELECT gender FROM lockers WHERE id = 'l7'"))
        assertEquals("m1", conn.queryNullableString("SELECT current_member_id FROM lockers WHERE id = 'l7'"))
        assertEquals("1700000000000", conn.queryNullableString("SELECT assigned_at FROM lockers WHERE id = 'l7'"))
    }

    @Test
    fun `locker assignments, biometric credentials, and consents enforce constraints`() = withMigratedDb { conn ->
        conn.insertMember("m1")
        conn.exec(
            "INSERT INTO lockers (id, locker_number, status, updated_at_ms) " +
                "VALUES ('l1', 'A-01', 'AVAILABLE', 1000)",
        )

        conn.exec(
            "INSERT INTO locker_assignments (id, locker_id, member_id, attendance_id, assigned_at, released_at, release_reason) " +
                "VALUES ('la1', 'l1', 'm1', NULL, '1700000000000', NULL, NULL)",
        )
        conn.exec(
            "INSERT INTO locker_assignments (id, locker_id, member_id, attendance_id, assigned_at, released_at, release_reason) " +
                "VALUES ('la2', 'l1', 'm1', 'ci-1', '1700000000000', '1700000001000', 'CHECKOUT')",
        )
        assertConstraintViolation(
            conn,
            "FOREIGN KEY",
            "INSERT INTO locker_assignments (id, locker_id, member_id, assigned_at) " +
                "VALUES ('la3', 'missing-locker', 'm1', '1')",
        )
        assertConstraintViolation(
            conn,
            "FOREIGN KEY",
            "INSERT INTO locker_assignments (id, locker_id, member_id, assigned_at) " +
                "VALUES ('la4', 'l1', 'missing-member', '1')",
        )
        assertConstraintViolation(
            conn,
            "NOT NULL",
            "INSERT INTO locker_assignments (id, locker_id, member_id, assigned_at) " +
                "VALUES ('la5', 'l1', 'm1', NULL)",
        )
        assertConstraintViolation(
            conn,
            "CHECK",
            "INSERT INTO locker_assignments (id, locker_id, member_id, assigned_at, release_reason) " +
                "VALUES ('la6', 'l1', 'm1', '1', 'LOST')",
        )

        conn.exec(
            "INSERT INTO biometric_credentials " +
                "(id, member_id, type, provider, template_encrypted, quality_score, created_at, revoked_at) " +
                "VALUES ('bc1', 'm1', 'FACE', 'ONNX_FACE', 'v1:aes-gcm:encrypted-face', 0.92, '1700000000000', NULL)",
        )
        assertEquals(
            "0.92",
            conn.queryNullableString("SELECT CAST(quality_score AS TEXT) FROM biometric_credentials WHERE id = 'bc1'"),
        )
        assertConstraintViolation(
            conn,
            "FOREIGN KEY",
            "INSERT INTO biometric_credentials " +
                "(id, member_id, type, provider, template_encrypted, created_at) " +
                "VALUES ('bc2', 'missing-member', 'FACE', 'ONNX_FACE', 'enc', '1')",
        )
        assertConstraintViolation(
            conn,
            "NOT NULL",
            "INSERT INTO biometric_credentials (id, member_id, type, provider, created_at) " +
                "VALUES ('bc3', 'm1', 'FACE', 'ONNX_FACE', '1')",
        )
        assertConstraintViolation(
            conn,
            "CHECK",
            "INSERT INTO biometric_credentials (id, member_id, type, provider, template_encrypted, created_at) " +
                "VALUES ('bc4', 'm1', 'FACE', 'ONNX_FACE', '', '1')",
        )
        assertConstraintViolation(
            conn,
            "CHECK",
            "INSERT INTO biometric_credentials (id, member_id, type, provider, template_encrypted, created_at) " +
                "VALUES ('bc5', 'm1', 'VOICE', 'ONNX_FACE', 'enc', '1')",
        )
        assertConstraintViolation(
            conn,
            "CHECK",
            "INSERT INTO biometric_credentials (id, member_id, type, provider, template_encrypted, created_at) " +
                "VALUES ('bc6', 'm1', 'FACE', 'UNKNOWN_PROVIDER', 'enc', '1')",
        )

        conn.exec(
            "INSERT INTO biometric_consents (id, member_id, consent_given, signed_at, revoked_at) " +
                "VALUES ('bco1', 'm1', 1, '1700000000000', NULL)",
        )
        conn.exec(
            "INSERT INTO biometric_consents (id, member_id, consent_given, signed_at, revoked_at) " +
                "VALUES ('bco2', 'm1', 0, '1700000000000', '1700000001000')",
        )
        assertConstraintViolation(
            conn,
            "FOREIGN KEY",
            "INSERT INTO biometric_consents (id, member_id, consent_given, signed_at) " +
                "VALUES ('bco3', 'missing-member', 1, '1')",
        )
        assertConstraintViolation(
            conn,
            "NOT NULL",
            "INSERT INTO biometric_consents (id, member_id, consent_given, signed_at) " +
                "VALUES ('bco4', 'm1', NULL, '1')",
        )
        assertConstraintViolation(
            conn,
            "CHECK",
            "INSERT INTO biometric_consents (id, member_id, consent_given, signed_at) " +
                "VALUES ('bco5', 'm1', 2, '1')",
        )
    }

    @Test
    fun `check_ins access columns are nullable and check methods against the allowed set`() = withMigratedDb { conn ->
        conn.insertMember("m1")
        conn.exec(
            "INSERT INTO staff_users (id, full_name, username, mobile, role, password_hash, created_at_ms, updated_at_ms) " +
                "VALUES ('s1', 'Owner', 'owner-test', '09120000001', 'OWNER', 'hash', 1, 1)",
        )
        conn.exec(
            "INSERT INTO shifts (id, title, opened_by_staff_id, status, opened_at_ms, opening_cash_toman) " +
                "VALUES ('sh1', 'Morning', 's1', 'OPEN', 1, 0)",
        )
        conn.exec(
            "INSERT INTO membership_plans (id, title, plan_type, duration_days, price_toman, created_at_ms, updated_at_ms) " +
                "VALUES ('p1', 'Monthly', 'UNLIMITED_TIME', 30, 1000000, 1, 1)",
        )
        conn.exec(
            "INSERT INTO subscriptions " +
                "(id, member_id, plan_id, plan_title_snapshot, plan_type, status, starts_at_ms, " +
                "original_ends_at_ms, effective_ends_at_ms, created_by_staff_id, created_at_ms, updated_at_ms) " +
                "VALUES ('sub1', 'm1', 'p1', 'Monthly', 'UNLIMITED_TIME', 'ACTIVE', 1, 100, 100, 's1', 1, 1)",
        )

        conn.exec(
            "INSERT INTO check_ins " +
                "(id, member_id, subscription_id, shift_id, staff_id, idempotency_key, status, checked_in_at_ms, " +
                "entry_method, exit_method, device_id) " +
                "VALUES ('ci1', 'm1', 'sub1', 'sh1', 's1', 'idem-1', 'CHECKED_IN', 1000, 'FACE', NULL, 'turnstile-1')",
        )
        assertEquals(
            "FACE|turnstile-1|",
            conn.queryNullableString(
                "SELECT entry_method || '|' || device_id || '|' || COALESCE(exit_method, '') " +
                    "FROM check_ins WHERE id = 'ci1'",
            ),
        )

        conn.exec(
            "INSERT INTO check_ins " +
                "(id, member_id, subscription_id, shift_id, staff_id, idempotency_key, status, checked_in_at_ms) " +
                "VALUES ('ci2', 'm1', 'sub1', 'sh1', 's1', 'idem-2', 'CHECKED_IN', 1000)",
        )
        assertNull(conn.queryNullableString("SELECT entry_method FROM check_ins WHERE id = 'ci2'"))

        assertConstraintViolation(
            conn,
            "CHECK",
            "INSERT INTO check_ins " +
                "(id, member_id, subscription_id, shift_id, staff_id, idempotency_key, status, checked_in_at_ms, entry_method) " +
                "VALUES ('ci3', 'm1', 'sub1', 'sh1', 's1', 'idem-3', 'CHECKED_IN', 1000, 'NFC')",
        )
        assertConstraintViolation(
            conn,
            "CHECK",
            "INSERT INTO check_ins " +
                "(id, member_id, subscription_id, shift_id, staff_id, idempotency_key, status, checked_in_at_ms, exit_method) " +
                "VALUES ('ci4', 'm1', 'sub1', 'sh1', 's1', 'idem-4', 'CHECKED_IN', 1000, 'SMS')",
        )
    }
}
