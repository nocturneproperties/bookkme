package com.bookk.business.data.datasource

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

internal class ClientSuspensionMigrationMariaDbTest {

    companion object {
        private const val PASSWORD = "test-password"
        private const val PORT = 3306
        private const val VERSION_BEFORE = "25"
        private const val VERSION_AFTER = "26"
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
                .locations("db/migration/business")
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

        fun insertClient(id: Int, detailsUpdatedAt: String?) {
            execute(
                "SET FOREIGN_KEY_CHECKS = 0",
                "INSERT INTO client SET id = UNHEX(MD5('$id')), business_id = UNHEX(MD5('business')), " +
                    "name_encrypted = 'name', lastname_encrypted = 'last name', created_at = '$CREATED_AT', " +
                    "last_activity_at = NOW(6), details_updated_at = ${detailsUpdatedAt?.let { "'$it'" }}",
            )
        }

        fun detailsStamps(): List<String> {
            val sql = "SELECT CAST(details_updated_at AS CHAR) FROM client ORDER BY details_updated_at"
            return readAll(sql) { getString(1) }
        }

        fun suspensions(): List<String?> {
            val sql = "SELECT CAST(suspended_at AS CHAR) FROM client ORDER BY details_updated_at"
            return readAll(sql) { getString(1) }
        }

        fun nullableColumns(): List<String> {
            val sql = "SHOW COLUMNS FROM client " +
                "WHERE Field IN ('details_updated_at', 'suspended_at') AND `Null` = 'YES'"
            return readAll(sql) { getString(1) }
        }

        fun touch() {
            execute("UPDATE client SET last_activity_at = NOW(6)")
        }
    }

    @Test
    fun `should stamp unstamped clients with their creation time and suspend nobody`() = runIntegrationTest {
        given()
        val fixture = SutFixture("client_stamped")
        fixture.migrateTo(VERSION_BEFORE)
        fixture.insertClient(id = 1, detailsUpdatedAt = null)
        fixture.insertClient(id = 2, detailsUpdatedAt = CHANGED_AT)

        whenn()
        fixture.migrateTo(VERSION_AFTER)
        fixture.touch()

        then()
        assertEquals(listOf(CREATED_AT, CHANGED_AT), fixture.detailsStamps())
        assertEquals(listOf(null, null), fixture.suspensions())
        assertEquals(listOf("suspended_at"), fixture.nullableColumns())
    }

    @Test
    fun `should keep stamps and suspensions when the script runs a second time`() = runIntegrationTest {
        given()
        val fixture = SutFixture("client_stamped_twice")
        fixture.migrateTo(VERSION_BEFORE)
        fixture.insertClient(id = 1, detailsUpdatedAt = null)
        fixture.insertClient(id = 2, detailsUpdatedAt = CHANGED_AT)
        fixture.migrateTo(VERSION_AFTER)
        fixture.execute("UPDATE client SET suspended_at = '$CHANGED_AT' WHERE id = UNHEX(MD5('2'))")

        whenn()
        fixture.migrateAgain()

        then()
        assertEquals(listOf(CREATED_AT, CHANGED_AT), fixture.detailsStamps())
        assertEquals(listOf(null, CHANGED_AT), fixture.suspensions())
    }
}
