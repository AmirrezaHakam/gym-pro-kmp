package com.gympro.server.db

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import org.flywaydb.core.Flyway
import org.jetbrains.exposed.v1.jdbc.Database
import java.io.File
import java.sql.DriverManager

class DatabaseHandle(
    val dataSource: HikariDataSource,
    val database: Database,
) : AutoCloseable {
    override fun close() {
        dataSource.close()
    }
}

object DatabaseFactory {
    fun init(dbUrl: String): DatabaseHandle {
        if (dbUrl.startsWith("jdbc:sqlite:") && !dbUrl.contains(":memory:")) {
            val filePath = dbUrl.removePrefix("jdbc:sqlite:").substringBefore("?")
            val parent = File(filePath).parentFile
            if (parent != null && !parent.exists()) {
                parent.mkdirs()
            }
            // PRAGMA journal_mode = WAL cannot run inside a SQLite transaction,
            // so apply it on an autoCommit=true connection before starting HikariPool.
            DriverManager.getConnection(dbUrl).use { conn ->
                conn.createStatement().use { stmt ->
                    stmt.execute("PRAGMA journal_mode = WAL;")
                    stmt.execute("PRAGMA synchronous = NORMAL;")
                    stmt.execute("PRAGMA foreign_keys = ON;")
                    stmt.execute("PRAGMA busy_timeout = 5000;")
                }
            }
        }

        val hikariConfig = HikariConfig().apply {
            jdbcUrl = dbUrl
            driverClassName = "org.sqlite.JDBC"
            maximumPoolSize = 1
            minimumIdle = 1
            isAutoCommit = false
            connectionInitSql = "PRAGMA foreign_keys = ON; PRAGMA busy_timeout = 5000;"
        }

        val dataSource = HikariDataSource(hikariConfig)

        Flyway.configure()
            .dataSource(dataSource)
            .locations("classpath:db/migration")
            .load()
            .migrate()

        val database = Database.connect(dataSource)
        return DatabaseHandle(dataSource = dataSource, database = database)
    }
}
