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

internal class SourceStampMigrationMariaDbTest {

    companion object {
        private const val PASSWORD = "test-password"
        private const val PORT = 3306
        private const val VERSION_BEFORE = "10"
        private const val VERSION_AFTER = "11"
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

        fun insertDevice(id: Int, updatedAt: String?) {
            execute(
                "INSERT INTO device SET id = UNHEX(MD5('$id')), createdAt = '$CREATED_AT', " +
                    "updatedAt = ${updatedAt?.let { "'$it'" }}, auth_id = UNHEX(MD5('auth $id')), " +
                    "device_uuid = UNHEX(MD5('device $id')), user_id = UNHEX(MD5('user $id')), language = 0",
            )
        }

        fun insertTelegramTarget() {
            execute(
                "INSERT INTO notification_telegram_targets SET id = UNHEX(MD5('1')), createdAt = '$CREATED_AT', " +
                    "user_id = UNHEX(MD5('user 1')), telegram_tag_encrypted = 'tag'",
            )
        }

        fun sourceStamps(table: String): List<String?> {
            return readAll("SELECT CAST(source_updated_at AS CHAR) FROM $table ORDER BY 1") { getString(1) }
        }

        fun touchDevices() {
            execute("UPDATE device SET updatedAt = NOW(6)")
        }
    }

    @Test
    fun `should stamp stored devices and telegram targets with their last change, however often it runs`() =
        runIntegrationTest {
            given()
            val fixture = SutFixture("source_stamped")
            fixture.migrateTo(VERSION_BEFORE)
            fixture.insertDevice(id = 1, updatedAt = null)
            fixture.insertDevice(id = 2, updatedAt = CHANGED_AT)
            fixture.insertTelegramTarget()

            whenn()
            fixture.migrateTo(VERSION_AFTER)
            fixture.touchDevices()
            fixture.migrateAgain()

            then()
            assertEquals(listOf(CREATED_AT, CHANGED_AT), fixture.sourceStamps("device"))
            assertEquals(listOf(CREATED_AT), fixture.sourceStamps("notification_telegram_targets"))
        }
}
