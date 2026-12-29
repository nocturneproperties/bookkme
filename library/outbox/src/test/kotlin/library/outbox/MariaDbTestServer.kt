package library.outbox

import com.bookk.core.data.database.createDatabase
import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.SchemaUtils
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.wait.strategy.Wait
import org.testcontainers.utility.DockerImageName
import kotlin.uuid.Uuid

internal object MariaDbTestServer {
    private const val PASSWORD = "test-password"
    private const val PORT = 3306

    private val container by lazy {
        GenericContainer(DockerImageName.parse("mariadb:11.8.3-ubi9"))
            .withEnv("MARIADB_ROOT_PASSWORD", PASSWORD)
            .withExposedPorts(PORT)
            .waitingFor(Wait.forLogMessage(".*ready for connections.*", 2))
            .also { it.start() }
    }

    fun start() {
        container
    }

    fun databaseWith(vararg tables: Table): Database {
        val database = createDatabase(
            schemaName = "outbox_${Uuid.random().toHexString()}",
            dbUrl = "mariadb://${container.host}",
            dbPort = container.getMappedPort(PORT).toString(),
            dbUsername = "root",
            dbPassword = PASSWORD,
        )
        transaction(database) { SchemaUtils.create(*tables) }
        return database
    }
}
