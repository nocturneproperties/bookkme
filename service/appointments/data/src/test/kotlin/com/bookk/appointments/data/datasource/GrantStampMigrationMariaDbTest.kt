package com.bookk.appointments.data.datasource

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

internal class GrantStampMigrationMariaDbTest {

    companion object {
        private const val PASSWORD = "test-password"
        private const val PORT = 3306
        private const val VERSION_BEFORE = "19"
        private const val VERSION_AFTER = "20"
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
                .locations("db/migration/appointments")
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

        fun insertGrant(id: Int, updatedAt: String?) {
            execute(
                "SET FOREIGN_KEY_CHECKS = 0",
                "INSERT INTO appointment_permission_grants SET id = UNHEX(MD5('$id')), createdAt = '$CREATED_AT', " +
                    "updatedAt = ${updatedAt?.let { "'$it'" }}, userId = UNHEX(MD5('user $id')), " +
                    "business_id = UNHEX(MD5('business')), can_view = TRUE, can_update = FALSE, can_delete = FALSE, " +
                    "suspended = FALSE",
            )
        }

        fun sourceStamps(): List<String?> {
            val sql = "SELECT CAST(source_updated_at AS CHAR) FROM appointment_permission_grants ORDER BY 1"
            return readAll(sql) { getString(1) }
        }

        fun touchGrants() {
            execute("UPDATE appointment_permission_grants SET updatedAt = NOW(6)")
        }
    }

    @Test
    fun `should stamp stored grants with their last change, however often it runs`() = runIntegrationTest {
        given()
        val fixture = SutFixture("grant_stamped")
        fixture.migrateTo(VERSION_BEFORE)
        fixture.insertGrant(id = 1, updatedAt = null)
        fixture.insertGrant(id = 2, updatedAt = CHANGED_AT)

        whenn()
        fixture.migrateTo(VERSION_AFTER)
        fixture.touchGrants()
        fixture.migrateAgain()

        then()
        assertEquals(listOf(CREATED_AT, CHANGED_AT), fixture.sourceStamps())
    }
}
