package com.bookk.auth.data.datasource

import com.bookk.core.test.given
import com.bookk.core.test.runIntegrationTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.wait.strategy.Wait
import org.testcontainers.utility.DockerImageName
import java.sql.Connection
import java.sql.DriverManager
import java.sql.Timestamp
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlin.time.toKotlinInstant

internal class OpenRecoveryMigrationMariaDbTest {

    companion object {
        private const val PASSWORD = "test-password"
        private const val PORT = 3306
        private const val VERSION_BEFORE_RECOVERY = "6"
        private const val VERSION_WITH_RECOVERY = "7"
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
                .locations("db/migration/authorization")
                .target(version)
                .load()
                .migrate()
        }

        fun <T> connected(block: Connection.() -> T): T {
            return DriverManager.getConnection(url, "root", PASSWORD).use(block)
        }

        fun insertAccount(name: String, demo: Boolean = false, withPasskey: Boolean = true) {
            val demoExpiresAt = if (demo) "NOW(6) + INTERVAL 14 DAY" else "NULL"
            execute(
                "INSERT INTO authentication (id, user_id, uuid, created_at, updated_at, demo_expires_at) " +
                    "VALUES (UNHEX(MD5('$name')), UNHEX(MD5('user $name')), UNHEX(MD5('handle $name')), " +
                    "NOW(6), NOW(6), $demoExpiresAt)",
            )
            if (withPasskey) insertPasskey(name)
        }

        private fun insertPasskey(name: String) {
            execute(
                "INSERT INTO passkey_credentials SET id = UNHEX(MD5('passkey $name')), " +
                    "auth_id = UNHEX(MD5('$name')), name = 'key', cred_descriptor_id = UNHEX(MD5('$name')), " +
                    "cred_descriptor_type = 'public-key', cred_descriptor_transports = '', public_key = 'key', " +
                    "signature_count = 0, discoverable = TRUE, backup_eligible = FALSE, backed_up = FALSE, " +
                    "attestation_object = '', client_data = '{}', created_at = NOW(6), updated_at = NOW(6), " +
                    "last_used_at = NOW(6)",
            )
        }

        fun execute(sql: String) {
            connected { createStatement().use { it.execute(sql) } }
        }

        fun recoveryAllowedUntil(name: String): Instant? {
            return readTimestamp(
                "SELECT recovery_allowed_until FROM authentication WHERE id = UNHEX(MD5('$name'))",
            )?.toInstant()?.toKotlinInstant()
        }

        fun recoveryNotice(name: String): String = connected {
            createStatement().use { statement ->
                val sql = "SELECT recovery_notice FROM authentication WHERE id = UNHEX(MD5('$name'))"
                statement.executeQuery(sql).run {
                    next()
                    getString(1)
                }
            }
        }

        fun recoveryTimeLeft(name: String): Duration? {
            val databaseTime = requireNotNull(readTimestamp("SELECT NOW(6)")).toInstant().toKotlinInstant()
            return recoveryAllowedUntil(name)?.minus(databaseTime)
        }

        private fun readTimestamp(sql: String): Timestamp? = connected {
            createStatement().use { statement ->
                statement.executeQuery(sql).run {
                    next()
                    getTimestamp(1)
                }
            }
        }
    }

    @Test
    fun `should open recovery for 7 days on existing accounts that sign in with a passkey`() = runIntegrationTest {
        given()
        val fixture = SutFixture("recovery_opened")
        fixture.migrateTo(VERSION_BEFORE_RECOVERY)
        fixture.insertAccount("regular")
        fixture.insertAccount("demo", demo = true)
        fixture.insertAccount("telegram", withPasskey = false)

        whenn()
        fixture.migrateTo(VERSION_WITH_RECOVERY)

        then()
        val timeLeft = requireNotNull(fixture.recoveryTimeLeft("regular"))
        assertTrue(timeLeft in 7.days - 5.minutes..7.days) { "$timeLeft" }
        assertNull(fixture.recoveryAllowedUntil("demo"))
        assertNull(fixture.recoveryAllowedUntil("telegram"))
        assertEquals(
            listOf("WAITING", "NONE", "NONE"),
            listOf("regular", "demo", "telegram").map { fixture.recoveryNotice(it) },
        )
    }

    @Test
    fun `should not open recovery again for someone who already used it when the script runs a second time`() =
        runIntegrationTest {
            given()
            val fixture = SutFixture("recovery_used")
            fixture.migrateTo(VERSION_BEFORE_RECOVERY)
            fixture.insertAccount("recovered")
            fixture.migrateTo(VERSION_WITH_RECOVERY)
            fixture.execute("UPDATE authentication SET recovery_allowed_until = NULL, recovery_notice = 'DONE'")
            fixture.execute("DELETE FROM flyway_schema_history WHERE version = '$VERSION_WITH_RECOVERY'")

            whenn()
            fixture.migrateTo(VERSION_WITH_RECOVERY)

            then()
            assertNull(fixture.recoveryAllowedUntil("recovered"))
            assertEquals("DONE", fixture.recoveryNotice("recovered"))
        }

    @Test
    fun `should keep the recovery end when the script runs a second time`() = runIntegrationTest {
        given()
        val fixture = SutFixture("recovery_opened_twice")
        fixture.migrateTo(VERSION_BEFORE_RECOVERY)
        fixture.insertAccount("regular")
        fixture.migrateTo(VERSION_WITH_RECOVERY)
        val openedUntil = fixture.recoveryAllowedUntil("regular")
        fixture.execute("DELETE FROM flyway_schema_history WHERE version = '$VERSION_WITH_RECOVERY'")

        whenn()
        fixture.migrateTo(VERSION_WITH_RECOVERY)

        then()
        assertEquals(openedUntil, fixture.recoveryAllowedUntil("regular"))
    }
}
