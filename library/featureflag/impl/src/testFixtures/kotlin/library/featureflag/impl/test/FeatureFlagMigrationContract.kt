package library.featureflag.impl.test

import com.bookk.core.data.database.createDatabase
import com.bookk.core.test.given
import com.bookk.core.test.runIntegrationTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import library.featureflag.FeatureFlag
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.transactions.suspendTransaction
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.wait.strategy.Wait
import org.testcontainers.utility.DockerImageName

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
abstract class FeatureFlagMigrationContract(
    private val serviceSchema: String,
    private val flags: List<FeatureFlag>,
) {

    private val container = GenericContainer(DockerImageName.parse("mariadb:11.8.3-ubi9"))
        .withEnv("MARIADB_ROOT_PASSWORD", PASSWORD)
        .withExposedPorts(PORT)
        .waitingFor(Wait.forLogMessage(".*ready for connections.*", 2))

    private lateinit var database: Database

    @BeforeAll
    fun migrateServiceSchema() {
        container.start()
        database = createDatabase(
            schemaName = serviceSchema,
            dbUrl = "mariadb://${container.host}",
            dbPort = container.getMappedPort(PORT).toString(),
            dbUsername = "root",
            dbPassword = PASSWORD,
        )
    }

    @AfterAll
    fun stopMariaDb() {
        container.stop()
    }

    @Test
    fun `should add a row for every flag the service knows, turned off`() = runIntegrationTest {
        given()
        val known = flags.associate { it.flagName to false }
        val query = "SELECT name, enabled FROM `$serviceSchema`.feature_flag"

        whenn()
        val migrated = suspendTransaction(db = database) {
            exec(query) { rows -> buildMap { while (rows.next()) put(rows.getString(1), rows.getBoolean(2)) } }
        }

        then()
        assertEquals(known, migrated)
    }

    private companion object {
        const val PASSWORD = "test-password"
        const val PORT = 3306
    }
}
