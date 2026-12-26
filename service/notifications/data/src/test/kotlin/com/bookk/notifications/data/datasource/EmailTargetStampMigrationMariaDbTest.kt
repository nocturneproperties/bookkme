package com.bookk.notifications.data.datasource

import com.bookk.core.test.given
import com.bookk.core.test.runIntegrationTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.wait.strategy.Wait
import org.testcontainers.utility.DockerImageName
import java.sql.DriverManager
import java.sql.ResultSet
import java.sql.Statement

internal class EmailTargetStampMigrationMariaDbTest {

    companion object {
        private const val PASSWORD = "test-password"
        private const val PORT = 3306
        private const val VERSION_BEFORE = "9"
        private const val VERSION_AFTER = "10"
        private const val CHANGED_AT = "2026-12-20 10:00:00.123456"
        private const val CREATED_AT = "2026-11-01 08:30:00.654321"
        private val container = GenericContainer(DockerImageName.parse("mariadb:11.8.3-ubi9"))
            .withEnv("MARIADB_ROOT_PASSWORD", PASSWORD)
            .withExposedPorts(PORT)
            .waitingFor(Wait.forLogMessage(".*ready for connections.*", 2))

        @JvmStatic
        @BeforeAll
        fun startMariaDb() {
            container.start()
        }
    }

    private class SutFixture(private val schema: String) {
        private val url = "jdbc:mariadb://${container.host}:${container.getMappedPort(PORT)}/$schema" +
            "?createDatabaseIfNotExist=true&sslMode=verify-full"

        fun migrateTo(version: String) {
            Flyway.configure()
                .dataSource(url, "root", PASSWORD)
                .createSchemas(true)
                .defaultSchema(schema)
                .locations("db/migration/notifications")
                .target(version)
                .load()
                .migrate()
        }

        fun migrateAgain() {
            execute("DELETE FROM flyway_schema_history WHERE version = '$VERSION_AFTER'")
            migrateTo(VERSION_AFTER)
        }

        fun execute(vararg statements: String) {
            connected { statements.forEach { execute(it) } }
        }

        fun <T> readAll(sql: String, read: ResultSet.() -> T): List<T> = connected {
            executeQuery(sql).use { rows ->
                buildList { while (rows.next()) add(rows.read()) }
            }
        }

        private fun <T> connected(block: Statement.() -> T): T {
            return DriverManager.getConnection(url, "root", PASSWORD).use { connection ->
                connection.createStatement().use(block)
            }
        }

        fun insertTarget(id: Int, sourceUpdatedAt: String?) {
            execute(
                "INSERT INTO notification_email_targets SET id = UNHEX(MD5('$id')), createdAt = '$CREATED_AT', " +
                    "user_id = UNHEX(MD5('user $id')), email_encrypted = 'email', " +
                    "source_updated_at = ${sourceUpdatedAt?.let { "'$it'" }}",
            )
        }

        fun sourceStamps(): List<String> {
            val sql = "SELECT CAST(source_updated_at AS CHAR) FROM notification_email_targets " +
                "ORDER BY source_updated_at"
            return readAll(sql) { getString(1) }
        }

        fun isStampNullable(): Boolean {
            val sql = "SHOW COLUMNS FROM notification_email_targets WHERE Field = 'source_updated_at'"
            return readAll(sql) { getString("Null") }.single() == "YES"
        }

        fun touch() {
            execute("UPDATE notification_email_targets SET updatedAt = NOW(6)")
        }
    }

    @Test
    fun `should stamp unstamped email targets with their creation time, however often it runs`() = runIntegrationTest {
        given()
        val fixture = SutFixture("target_stamped")
        fixture.migrateTo(VERSION_BEFORE)
        fixture.insertTarget(id = 1, sourceUpdatedAt = null)
        fixture.insertTarget(id = 2, sourceUpdatedAt = CHANGED_AT)

        whenn()
        fixture.migrateTo(VERSION_AFTER)
        fixture.touch()
        fixture.migrateAgain()

        then()
        assertEquals(listOf(CREATED_AT, CHANGED_AT), fixture.sourceStamps())
        assertEquals(false, fixture.isStampNullable())
    }
}
