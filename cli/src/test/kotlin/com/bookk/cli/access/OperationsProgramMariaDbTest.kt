package com.bookk.cli.access

import com.bookk.core.test.given
import com.bookk.core.test.runIntegrationTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.wait.strategy.Wait
import org.testcontainers.junit.jupiter.Testcontainers
import org.testcontainers.utility.DockerImageName
import java.nio.file.Files
import java.nio.file.Path
import java.sql.DriverManager
import java.util.Base64
import java.util.concurrent.TimeUnit
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.uuid.Uuid

@Testcontainers(disabledWithoutDocker = true)
internal class OperationsProgramMariaDbTest {

    companion object {
        private const val PASSWORD = "test-password"
        private const val PORT = 3306
        private const val ROLE = "../deployment/ansible/roles/ssh_access/files"
        private const val FAR_FUTURE = 2_524_705_445
        private const val LEGAL_URL = "https://bookkme.com/privacy/2050-01-02"
        private val INDEX_KEY = ByteArray(32) { it.toByte() }
        private val container = GenericContainer(DockerImageName.parse("mariadb:11.8.3-ubi9"))
            .withEnv("MARIADB_ROOT_PASSWORD", PASSWORD)
            .withExposedPorts(PORT)
            .waitingFor(Wait.forLogMessage(".*ready for connections.*", 2))

        @JvmStatic
        @BeforeAll
        fun startMariaDb() {
            container.start()
            migrate("authorization")
            migrate("user")
            migrate("business")
            repeat(2) { installProcedures() }
        }

        private fun migrate(schema: String) {
            Flyway.configure()
                .dataSource(urlOf(schema), "root", PASSWORD)
                .createSchemas(true)
                .defaultSchema(schema)
                .locations("filesystem:../service/$schema/data/src/main/resources/db/migration/$schema")
                .load()
                .migrate()
        }

        private fun installProcedures() {
            val client = listOf("mariadb", "-uroot", "-p$PASSWORD")
            val installed = runProgram(inDatabase(client), Path.of("$ROLE/operations.sql").readText())
            check(installed.exitCode == 0) { installed.errors }
        }

        private fun urlOf(schema: String): String {
            return "jdbc:mariadb://${container.host}:${container.getMappedPort(PORT)}/$schema" +
                "?createDatabaseIfNotExist=true&sslMode=trust"
        }

        private fun inDatabase(command: List<String>, user: String = "root"): List<String> {
            return listOf("docker", "exec", "--interactive", "--user", user, container.containerId) + command
        }

        private fun runProgram(
            command: List<String>,
            input: String,
            environment: Map<String, String> = emptyMap(),
        ): Outcome {
            val errors = Files.createTempFile("errors", ".txt")
            val process = ProcessBuilder(command)
                .redirectError(errors.toFile())
                .apply { environment().putAll(environment) }
                .start()
            process.outputStream.use { it.write(input.toByteArray()) }
            val output = process.inputStream.bufferedReader().readText()
            check(process.waitFor(1, TimeUnit.MINUTES)) { "$command didn't end" }
            return Outcome(process.exitValue(), output, errors.readText())
        }
    }

    private class Outcome(val exitCode: Int, val output: String, val errors: String) {
        val answer: Map<String, String> = output.lines()
            .filter { "=" in it }
            .associate { it.substringBefore("=") to it.substringAfter("=") }
        val refused: String? = answer["refused"]
    }

    private class SutFixture {
        val email = "${Uuid.random()}@example.com"
        val userId = Uuid.random()
        val request = (1..999_999_999).random()
        val legalVersionName = userId.toHexString().take(20)
        private val folder: Path = Files.createTempDirectory("operations")
        private val keyFile = folder.resolve("key").apply { writeText(Base64.getEncoder().encodeToString(INDEX_KEY)) }

        fun send(command: String, vararg fields: Pair<String, Any>, operator: String = "anna"): Outcome {
            val values = mapOf(*fields)
            return sendText(command, values.entries.joinToString("") { (name, value) -> "$name=$value\n" }, operator)
        }

        fun sendText(
            command: String,
            input: String,
            operator: String = "anna",
            database: String = inDatabase(clientCommand(), user = "mysql").joinToString(" "),
            indexKey: String = "cat '$keyFile'",
        ): Outcome {
            val program = listOf(
                "python3", "-I", "$ROLE/bookkme-operations.py", "--operator", operator, "--level", "operations",
                "--database", database, "--index-key", indexKey,
            )
            return runProgram(program, input, mapOf("SSH_ORIGINAL_COMMAND" to command))
        }

        fun runAsOperationsUser(sql: String): Outcome {
            return runProgram(inDatabase(clientCommand(), user = "mysql"), sql)
        }

        private fun clientCommand(): List<String> {
            return listOf("mariadb", "--user=bookkme_cli", "--sandbox", "--batch", "operations")
        }

        fun insertAccount(columns: Map<String, String> = emptyMap()) {
            val values = mapOf(
                "id" to "UNHEX(MD5('$userId'))",
                "user_id" to "UNHEX('${userId.toHexString()}')",
                "uuid" to "UNHEX(MD5('handle $userId'))",
                "created_at" to "NOW(6)",
                "updated_at" to "NOW(6)",
            ) + columns
            execute(
                "INSERT INTO authorization.authentication SET " +
                    values.entries.joinToString { "${it.key} = ${it.value}" },
            )
            execute(
                "INSERT INTO user.profile SET id = UNHEX('${userId.toHexString()}'), created_at = NOW(6), " +
                    "updated_at = NOW(6), name_encrypted = '', last_name_encrypted = '', email_encrypted = '', " +
                    "email_index = '${indexOf(email)}'",
            )
        }

        fun insertBusiness() {
            execute(
                "INSERT INTO business.business SET id = UNHEX('${Uuid.random().toHexString()}'), " +
                    "user_id = UNHEX('${userId.toHexString()}'), name = '', description = '', address = '', " +
                    "currency = 'UAH', timezone = 'Europe/Kyiv', created_at = NOW(6), updated_at = NOW(6)",
            )
        }

        fun scheduleDeletion() {
            execute(
                "INSERT INTO authorization.account_deletion SET auth_id = UNHEX(MD5('$userId')), " +
                    "requested_at = NOW(6), deletes_at = '2037-01-01 00:00:00'",
            )
        }

        fun change(): Array<Pair<String, Any>> {
            return arrayOf("email" to email, "account" to userId.toHexString(), "request" to request)
        }

        fun legalVersion(): Array<Pair<String, Any>> {
            return arrayOf(
                "document" to "PRIVACY_POLICY",
                "version" to legalVersionName,
                "effective" to FAR_FUTURE,
            )
        }

        fun publishLegalVersion(vararg fields: Pair<String, Any>): Outcome {
            val change = mapOf<String, Any>("request" to request, "url" to LEGAL_URL) + fields
            return send("legal-publish", *change.toList().toTypedArray())
        }

        fun legalVersions(): List<String?> {
            return read(
                "SELECT url, DATE_FORMAT(effective_at, '%Y-%m-%d %H:%i:%s') FROM user.legal_document_version " +
                    "WHERE version = '$legalVersionName'",
            )
        }

        private fun indexOf(email: String): String {
            val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(INDEX_KEY, "HmacSHA256")) }
            return Base64.getEncoder().encodeToString(mac.doFinal(email.toByteArray()))
        }

        fun execute(sql: String) {
            DriverManager.getConnection(urlOf("authorization"), "root", PASSWORD).use { connection ->
                connection.createStatement().use { it.execute(sql) }
            }
        }

        fun read(sql: String): List<String?> {
            return DriverManager.getConnection(urlOf("authorization"), "root", PASSWORD).use { connection ->
                connection.createStatement().use { statement ->
                    val rows = statement.executeQuery(sql)
                    buildList {
                        while (rows.next()) {
                            add(
                                (1..rows.metaData.columnCount).joinToString("|") {
                                    "${rows.getString(it)}"
                                },
                            )
                        }
                    }
                }
            }
        }

        fun hoursOpen(): String? {
            return read(
                "SELECT ROUND(TIMESTAMPDIFF(MINUTE, NOW(6), recovery_allowed_until) / 60) " +
                    "FROM authorization.authentication WHERE user_id = UNHEX('${userId.toHexString()}')",
            ).single()
        }

        fun notice(): String? {
            return read(
                "SELECT recovery_notice FROM authorization.authentication " +
                    "WHERE user_id = UNHEX('${userId.toHexString()}')",
            ).single()
        }

        fun hold(): String? {
            return read(
                "SELECT deletion_hold, dormancy_stage, dormancy_warned_at FROM authorization.authentication " +
                    "WHERE user_id = UNHEX('${userId.toHexString()}')",
            ).single()
        }

        fun deletionRequest(): String? {
            return read(
                "SELECT deletion_request FROM authorization.authentication " +
                    "WHERE user_id = UNHEX('${userId.toHexString()}')",
            ).single()
        }

        fun requestedErasures(): List<String?> {
            return read(
                "SELECT reapply_requested, ABS(TIMESTAMPDIFF(MINUTE, erased_at, NOW(6))) <= 1 " +
                    "FROM authorization.erased_account WHERE user_id = UNHEX('${userId.toHexString()}')",
            )
        }

        fun records(): List<String?> {
            return read(
                "SELECT operator, command, result FROM operations.operation_record " +
                    "WHERE request_number = $request ORDER BY id",
            )
        }
    }

    @Test
    fun `should find an account by its email address and record nothing`() = runIntegrationTest {
        given()
        val fixture = SutFixture()
        fixture.insertAccount()

        whenn()
        val found = fixture.send("account-find", "email" to " ${fixture.email.uppercase()} ")

        then()
        assertEquals(
            mapOf(
                "account" to fixture.userId.toHexString(),
                "state" to "active",
                "hold" to "0",
                "businesses" to "0",
            ),
            found.answer,
        )
        assertFalse(fixture.email in found.output + found.errors)
    }

    @Test
    fun `should show what an operator has to know about an account`() = runIntegrationTest {
        given()
        val states = mapOf(
            "demo" to mapOf("demo_expires_at" to "NOW(6) + INTERVAL 1 DAY"),
            "dormant" to mapOf("dormancy_stage" to "1", "deletion_hold" to "TRUE"),
            "active" to mapOf("recovery_allowed_until" to "NOW(6) - INTERVAL 1 MINUTE"),
        )
        val leaving = SutFixture()
        leaving.insertAccount(mapOf("recovery_allowed_until" to "'2037-01-02 03:04:05'"))
        leaving.scheduleDeletion()
        repeat(2) { leaving.insertBusiness() }

        whenn()
        val answers = states.mapValues { (_, columns) ->
            val fixture = SutFixture()
            fixture.insertAccount(columns)
            fixture.send("account-find", "email" to fixture.email).answer
        }
        val leavingAnswer = leaving.send("account-find", "email" to leaving.email).answer

        then()
        answers.forEach { (state, answer) ->
            assertEquals(state, answer["state"])
            assertNull(answer["recovery_until"])
        }
        assertEquals("1", answers.getValue("dormant")["hold"])
        assertEquals("deletion scheduled", leavingAnswer["state"])
        assertEquals("2", leavingAnswer["businesses"])
        assertEquals("2114380800", leavingAnswer["deletes_at"])
        assertEquals("2114478245", leavingAnswer["recovery_until"])
    }

    @Test
    fun `should open and close recovery and record both under the operator of the key`() = runIntegrationTest {
        given()
        val fixture = SutFixture()
        val another = SutFixture()
        fixture.insertAccount()
        another.insertAccount()
        val change = arrayOf(
            "email" to fixture.email,
            "account" to fixture.userId.toHexString(),
            "request" to fixture.request,
        )

        whenn()
        val opened = fixture.send("recovery-open", *change, "hours" to 48)
        val hoursOpen = fixture.hoursOpen()
        val closed = fixture.send("recovery-close", *change, operator = "michael")

        then()
        assertNotNull(opened.answer["recovery_until"]) { opened.output + opened.errors }
        assertEquals("48", hoursOpen)
        assertNull(closed.refused)
        assertNull(closed.answer["recovery_until"])
        assertEquals("null", fixture.hoursOpen())
        assertEquals("null", another.hoursOpen())
        assertEquals(
            listOf("anna|recovery open|opened for 48 hours", "michael|recovery close|closed"),
            fixture.records(),
        )
    }

    @Test
    fun `should drop a pending notice when recovery is closed`() = runIntegrationTest {
        given()
        val fixture = SutFixture()
        fixture.insertAccount(
            mapOf("recovery_notice" to "'REQUESTED'", "recovery_allowed_until" to "NOW(6) + INTERVAL 1 DAY"),
        )

        whenn()
        val closed = fixture.send(
            "recovery-close",
            "email" to fixture.email,
            "account" to fixture.userId.toHexString(),
            "request" to fixture.request,
        )

        then()
        assertNull(closed.refused)
        assertEquals("null", fixture.hoursOpen())
        assertEquals("DONE", fixture.notice())
    }

    @Test
    fun `should say when the database or the key of the app can't be reached`() = runIntegrationTest {
        given()
        val fixture = SutFixture()
        val input = "email=${fixture.email}\n"

        whenn()
        val stuck = listOf("exit 124", "exit 137", "kill -9 \$\$")
            .map { fixture.sendText("account-find", input, database = "sh -c '$it'") }
        val keyless = listOf("false", "true").map { fixture.sendText("account-find", input, indexKey = it) }

        then()
        stuck.forEach {
            assertEquals(1, it.exitCode)
            assertTrue("The database stopped answering. Check what changed" in it.errors) { it.errors }
        }
        keyless.forEach {
            assertEquals(1, it.exitCode)
            assertTrue(
                "the app isn't running on this server, is older than 0.25.0 or Docker doesn't answer" in it.errors,
            ) {
                it.errors
            }
        }
        assertFalse((stuck + keyless).any { "Traceback" in it.errors })
    }

    @Test
    fun `should change and record nothing when an account isn't the one that was shown`() = runIntegrationTest {
        given()
        val fixture = SutFixture()
        val another = SutFixture()
        fixture.insertAccount()
        another.insertAccount()

        whenn()
        val refused = fixture.send(
            "recovery-open",
            "email" to fixture.email,
            "account" to another.userId.toHexString(),
            "request" to fixture.request,
            "hours" to 48,
        )

        then()
        assertTrue("Nothing was changed" in refused.refused.orEmpty()) { refused.output + refused.errors }
        assertEquals(listOf("null", "null"), listOf(fixture.hoursOpen(), another.hoursOpen()))
        assertEquals(emptyList<String>(), fixture.records())
    }

    @Test
    fun `should refuse accounts whose recovery can't be opened or closed`() = runIntegrationTest {
        given()
        val demo = SutFixture()
        val closed = SutFixture()
        demo.insertAccount(mapOf("demo_expires_at" to "NOW(6) + INTERVAL 1 DAY"))
        closed.insertAccount()

        whenn()
        val unknown = SutFixture().run { send("account-find", "email" to email) }
        val opened = demo.send(
            "recovery-open",
            "email" to demo.email,
            "account" to demo.userId.toHexString(),
            "request" to demo.request,
            "hours" to 48,
        )
        val closedAgain = closed.send(
            "recovery-close",
            "email" to closed.email,
            "account" to closed.userId.toHexString(),
            "request" to closed.request,
        )
        val placeholder = demo.send(
            "recovery-open",
            "email" to "1@telegramundeliverable.org",
            "account" to demo.userId.toHexString(),
            "request" to demo.request,
            "hours" to 48,
        )

        then()
        assertEquals("No account has this email address.", unknown.refused)
        assertTrue("demo" in opened.refused.orEmpty())
        assertTrue("already closed" in closedAgain.refused.orEmpty())
        assertTrue("Telegram" in placeholder.refused.orEmpty())
        assertEquals(emptyList<String>(), demo.records() + closed.records())
    }

    @Test
    fun `should request the notice for exactly the people that were counted`() = runIntegrationTest {
        given()
        val waiting = mapOf("recovery_notice" to "'WAITING'", "recovery_allowed_until" to "NOW(6)")
        val fixture = SutFixture()
        fixture.insertAccount(waiting)
        SutFixture().insertAccount(waiting)
        SutFixture().insertAccount(waiting + ("demo_expires_at" to "NOW(6)"))
        SutFixture().insertAccount(waiting + ("recovery_allowed_until" to "NULL"))

        whenn()
        val counted = fixture.send("recovery-count")
        val outdated = fixture.send("recovery-announce", "request" to fixture.request, "expected" to 3)
        val stillWaiting = fixture.send("recovery-count")
        val announced = fixture.send("recovery-announce", "request" to fixture.request, "expected" to 2)
        val afterwards = fixture.send("recovery-count")

        then()
        assertEquals(mapOf("waiting" to "2"), counted.answer)
        assertTrue("Nothing was changed" in outdated.refused.orEmpty())
        assertEquals(mapOf("waiting" to "2"), stillWaiting.answer)
        assertEquals(mapOf("requested" to "2", "waiting" to "0"), announced.answer)
        assertEquals(mapOf("waiting" to "0"), afterwards.answer)
        assertEquals(listOf("anna|recovery announce|requested for 2 accounts"), fixture.records())
    }

    @Test
    fun `should change nothing when the operation can't be recorded`() = runIntegrationTest {
        given()
        val fixture = SutFixture()
        fixture.insertAccount()
        fixture.execute(
            "ALTER TABLE operations.operation_record ADD CONSTRAINT refused CHECK (request_number <> ${fixture.request})",
        )

        whenn()
        val unrecorded = try {
            fixture.send(
                "recovery-open",
                "email" to fixture.email,
                "account" to fixture.userId.toHexString(),
                "request" to fixture.request,
                "hours" to 48,
            )
        } finally {
            fixture.execute("ALTER TABLE operations.operation_record DROP CONSTRAINT refused")
        }

        then()
        assertFalse(unrecorded.exitCode == 0)
        assertEquals("null", fixture.hoursOpen())
        assertEquals(emptyList<String>(), fixture.records())
    }

    @Test
    fun `should give the operations user nothing but the procedures`() = runIntegrationTest {
        given()
        val fixture = SutFixture()
        fixture.insertAccount()
        val statements = listOf(
            "SELECT * FROM operations.operation_record;",
            "INSERT INTO operations.operation_record (operator, command, request_number, result) VALUES ('a', 'b', 1, 'c');",
            "UPDATE operations.operation_record SET operator = 'b';",
            "DELETE FROM operations.operation_record;",
            "SELECT * FROM authorization.authentication;",
            "UPDATE authorization.authentication SET recovery_allowed_until = NOW(6);",
            "SELECT * FROM user.profile;",
            "SELECT * FROM business.business;",
            "SELECT * FROM user.legal_document_version;",
            "INSERT INTO user.legal_document_version (document, version, url, effective_at) VALUES ('a', 'b', 'c', NOW(6));",
            "INSERT INTO authorization.erased_account (user_id, erased_at) VALUES ('', NOW(6));",
            "CREATE TABLE operations.another (id INT);",
            "DROP PROCEDURE operations.open_recovery;",
            "SELECT LOAD_FILE('/etc/passwd');",
            "system id",
            "\\! id",
        )

        whenn()
        val outcomes = statements.associateWith(fixture::runAsOperationsUser)

        then()
        outcomes.forEach { (statement, outcome) ->
            val readNothing = outcome.exitCode == 0 && outcome.output.lines().getOrNull(1) == "NULL"
            assertTrue(outcome.exitCode != 0 || readNothing) { "$statement: ${outcome.output}" }
            assertFalse("uid=" in outcome.output)
        }
    }

    @Test
    fun `should refuse every request it doesn't know and every field that isn't expected`() = runIntegrationTest {
        given()
        val fixture = SutFixture()
        fixture.insertAccount()
        val account = "account=${fixture.userId.toHexString()}\n"
        val valid = "email=${fixture.email}\n${account}request=${fixture.request}\nhours=48\n"
        val requests = listOf(
            "sh" to "",
            "account-find; id" to "email=${fixture.email}\n",
            "recovery-open --operator michael" to valid,
            "account-find" to "",
            "account-find" to "email=someone\n",
            "recovery-open" to valid + "operator=michael\n",
            "recovery-open" to valid + "hours=49\n",
            "recovery-open" to valid.replace("hours=48", "hours=721"),
            "recovery-open" to valid.replace("hours=48", "hours=0"),
            "recovery-open" to valid.replace("hours=48", "hours=1 OR 1"),
            "recovery-open" to valid.replace("request=", "request=x"),
            "recovery-open" to valid.replace(account, "account=' OR 1=1\n"),
            "recovery-open" to valid + "x".repeat(10_000),
        )

        whenn()
        val outcomes = requests.map { (command, input) -> fixture.sendText(command, input) }

        then()
        outcomes.zip(requests).forEach { (outcome, request) ->
            assertTrue(outcome.exitCode != 0 || outcome.refused != null) { "${request.first}: ${outcome.output}" }
            assertFalse(fixture.email in outcome.output + outcome.errors)
        }
        assertEquals("null", fixture.hoursOpen())
        assertEquals(emptyList<String>(), fixture.records())
    }

    @Test
    fun `should hold and release an account and record both`() = runIntegrationTest {
        given()
        val fixture = SutFixture()
        val another = SutFixture()
        fixture.insertAccount(mapOf("dormancy_stage" to "2", "dormancy_warned_at" to "NOW(6)"))
        another.insertAccount()

        whenn()
        val held = fixture.send("account-hold", *fixture.change())
        val afterHold = fixture.hold()
        val heldAgain = fixture.send("account-hold", *fixture.change())
        val released = fixture.send("account-release", *fixture.change(), operator = "michael")
        val releasedAgain = fixture.send("account-release", *fixture.change())

        then()
        assertEquals("1", held.answer["hold"]) { held.output + held.errors }
        assertEquals("active", held.answer["state"])
        assertEquals("1|0|null", afterHold)
        assertTrue("already on hold" in heldAgain.refused.orEmpty())
        assertEquals("0", released.answer["hold"]) { released.output + released.errors }
        assertTrue("isn't on hold" in releasedAgain.refused.orEmpty())
        assertEquals(listOf("0|0|null", "0|0|null"), listOf(fixture.hold(), another.hold()))
        assertEquals(listOf("anna|account hold|held", "michael|account release|released"), fixture.records())
    }

    @Test
    fun `should request the erasure the app runs itself, delete nothing and record it`() = runIntegrationTest {
        given()
        val fixture = SutFixture()
        val another = SutFixture()
        fixture.insertAccount()
        fixture.insertBusiness()
        fixture.scheduleDeletion()
        another.insertAccount()

        whenn()
        val erased = fixture.send("account-erase-now", *fixture.change(), "businesses" to 1)
        val found = fixture.send("account-find", "email" to fixture.email)
        val erasedAgain = fixture.send("account-erase-now", *fixture.change(), "businesses" to 1)
        val held = fixture.send("account-hold", *fixture.change())

        then()
        assertEquals(mapOf("requested" to "1"), erased.answer) { erased.output + erased.errors }
        assertEquals("erasure requested", found.answer["state"])
        assertTrue("already requested" in erasedAgain.refused.orEmpty())
        assertTrue("erasure" in held.refused.orEmpty())
        assertEquals(listOf("1|1"), fixture.requestedErasures())
        assertEquals("0|0|null", fixture.hold())
        assertEquals(emptyList<String>(), another.requestedErasures())
        assertEquals(listOf("anna|account erase --now|requested"), fixture.records())
    }

    @Test
    fun `should erase no account that is on hold or no longer the one that was shown`() = runIntegrationTest {
        given()
        val held = SutFixture()
        val changed = SutFixture()
        val another = SutFixture()
        held.insertAccount(mapOf("deletion_hold" to "TRUE"))
        changed.insertAccount()
        changed.insertBusiness()
        another.insertAccount()
        val anothersId = "account" to another.userId.toHexString()
        val mixed = arrayOf("email" to changed.email, anothersId, "request" to changed.request)

        whenn()
        val onHold = held.send("account-erase-now", *held.change(), "businesses" to 0)
        val newBusiness = changed.send("account-erase-now", *changed.change(), "businesses" to 0)
        val otherAccounts = listOf(
            changed.send("account-erase-now", *mixed, "businesses" to 0),
            changed.send("account-hold", *mixed),
            changed.send("account-release", *mixed),
        )

        then()
        assertTrue("on hold" in onHold.refused.orEmpty()) { onHold.output + onHold.errors }
        assertTrue("businesses" in newBusiness.refused.orEmpty()) { newBusiness.output + newBusiness.errors }
        otherAccounts.forEach { assertTrue("no longer the one" in it.refused.orEmpty()) { it.output + it.errors } }
        listOf(held, changed, another).forEach { assertEquals(emptyList<String>(), it.requestedErasures()) }
        assertEquals("0|0|null", another.hold())
        assertEquals(emptyList<String>(), held.records() + changed.records())
    }

    @Test
    fun `should request a deletion in 7 days and take the request back`() = runIntegrationTest {
        given()
        val fixture = SutFixture()
        fixture.insertAccount()

        whenn()
        val erased = fixture.send("account-erase", *fixture.change())
        val requested = fixture.deletionRequest()
        val erasedAgain = fixture.send("account-erase", *fixture.change())
        val held = fixture.send("account-hold", *fixture.change())
        val kept = fixture.send("account-keep", *fixture.change(), operator = "michael")
        val keptAgain = fixture.send("account-keep", *fixture.change())

        then()
        assertEquals("deletion requested", erased.answer["state"]) { erased.output + erased.errors }
        assertEquals("SCHEDULE", requested)
        assertTrue("already" in erasedAgain.refused.orEmpty())
        assertTrue("Try again in a minute" in held.refused.orEmpty())
        assertEquals("active", kept.answer["state"]) { kept.output + kept.errors }
        assertTrue("No deletion" in keptAgain.refused.orEmpty())
        assertEquals("NONE", fixture.deletionRequest())
        assertEquals(emptyList<String>(), fixture.requestedErasures())
        assertEquals(
            listOf("anna|account erase|requested in 7 days", "michael|account keep|cancellation requested"),
            fixture.records(),
        )
    }

    @Test
    fun `should leave the cancelling of a scheduled deletion to the server`() = runIntegrationTest {
        given()
        val fixture = SutFixture()
        fixture.insertAccount(mapOf("deletion_hold" to "TRUE"))
        fixture.scheduleDeletion()

        whenn()
        val kept = fixture.send("account-keep", *fixture.change())
        val keptAgain = fixture.send("account-keep", *fixture.change())

        then()
        assertEquals("cancellation requested", kept.answer["state"]) { kept.output + kept.errors }
        assertEquals("2114380800", kept.answer["deletes_at"])
        assertEquals("CANCEL", fixture.deletionRequest())
        assertTrue("already requested" in keptAgain.refused.orEmpty())
        assertEquals(1, fixture.records().size)
    }

    @Test
    fun `should schedule or cancel nothing for an account in another state`() = runIntegrationTest {
        given()
        val held = SutFixture()
        val leaving = SutFixture()
        val erasing = SutFixture()
        held.insertAccount(mapOf("deletion_hold" to "TRUE"))
        leaving.insertAccount()
        leaving.scheduleDeletion()
        erasing.insertAccount()
        erasing.scheduleDeletion()
        erasing.send("account-erase-now", *erasing.change(), "businesses" to 0)
        val othersId = "account" to held.userId.toHexString()
        val mixed = arrayOf("email" to leaving.email, othersId, "request" to leaving.request)

        whenn()
        val refusals = listOf(
            held.send("account-erase", *held.change()) to "on hold",
            leaving.send("account-erase", *leaving.change()) to "already",
            erasing.send("account-erase", *erasing.change()) to "already",
            erasing.send("account-keep", *erasing.change()) to "can't be cancelled",
            leaving.send("account-erase", *mixed) to "no longer the one",
            leaving.send("account-keep", *mixed) to "no longer the one",
        )

        then()
        refusals.forEach { (outcome, reason) ->
            assertTrue(reason in outcome.refused.orEmpty()) { "$reason: ${outcome.output}${outcome.errors}" }
        }
        assertEquals(List(3) { "NONE" }, listOf(held, leaving, erasing).map { it.deletionRequest() })
        assertEquals(emptyList<String>(), held.records() + leaving.records())
    }

    @Test
    fun `should publish a legal document version once and record it`() = runIntegrationTest {
        given()
        val fixture = SutFixture()
        val version = fixture.legalVersion()

        whenn()
        val before = fixture.send("legal-check", *version)
        val published = fixture.publishLegalVersion(*version)
        val after = fixture.send("legal-check", *version)
        val again = fixture.publishLegalVersion(*version, "effective" to FAR_FUTURE + 1)

        then()
        assertEquals("0", before.answer["published"]) { before.output + before.errors }
        assertEquals("0", before.answer["at_once"])
        assertEquals("0", before.answer["superseded"])
        assertEquals(mapOf("url" to LEGAL_URL, "effective" to "$FAR_FUTURE"), published.answer) {
            published.output + published.errors
        }
        assertEquals("1", after.answer["published"])
        assertTrue("already published" in again.refused.orEmpty()) { again.output + again.errors }
        assertEquals(listOf("$LEGAL_URL|2050-01-02 03:04:05"), fixture.legalVersions())
        assertEquals(
            listOf("anna|legal publish|PRIVACY_POLICY ${fixture.legalVersionName} published"),
            fixture.records(),
        )
    }

    @Test
    fun `should show the version in effect and refuse one that would never replace it`() = runIntegrationTest {
        given()
        val fixture = SutFixture()
        val current = SutFixture()
        val upcoming = SutFixture()
        val terms = "document" to "TERMS_OF_SERVICE"
        current.publishLegalVersion(*current.legalVersion(), terms, "effective" to 1_700_000_000)
        upcoming.publishLegalVersion(*upcoming.legalVersion(), terms)
        val times = mapOf("older" to 1_600_000_000, "same" to 1_700_000_000, "same upcoming" to FAR_FUTURE)

        whenn()
        val superseded = times.mapValues { (_, time) ->
            val version = fixture.legalVersion() + terms + ("effective" to time)
            fixture.send("legal-check", *version) to fixture.publishLegalVersion(*version)
        }
        val now = fixture.send("legal-check", *fixture.legalVersion(), terms, "effective" to 1_700_000_001)
        val beforeUpcoming = fixture.send("legal-check", *fixture.legalVersion(), terms, "effective" to FAR_FUTURE - 1)

        then()
        superseded.forEach { (time, outcomes) ->
            val (check, publishing) = outcomes
            assertEquals("1", check.answer["superseded"]) { time + check.output + check.errors }
            assertTrue("never" in publishing.refused.orEmpty()) { time + publishing.output + publishing.errors }
        }
        assertEquals(current.legalVersionName, now.answer["in_effect"])
        assertEquals(listOf("1", "0"), listOf(now.answer["at_once"], now.answer["superseded"]))
        assertEquals(listOf("0", "0"), listOf(beforeUpcoming.answer["at_once"], beforeUpcoming.answer["superseded"]))
        assertEquals(emptyList<String>(), fixture.legalVersions() + fixture.records())
    }

    @Test
    fun `should refuse a legal document version that isn't valid`() = runIntegrationTest {
        given()
        val fixture = SutFixture()
        val invalid = listOf(
            "document" to "COOKIE_POLICY",
            "document" to "privacy_policy",
            "version" to "",
            "version" to "1' OR '1'='1",
            "version" to "../2027-01-01",
            "version" to "x".repeat(33),
            "url" to "http://bookkme.com/privacy/1",
            "url" to "https://bookkme.com/privacy/1'",
            "url" to "https://bookkme.com/" + "x".repeat(512),
            "effective" to "2027-01-01",
            "effective" to "4102444800",
            "effective" to "0",
            "request" to "0",
        )

        whenn()
        val outcomes = invalid.map { fixture.publishLegalVersion(*fixture.legalVersion(), it) }

        then()
        outcomes.zip(invalid).forEach { (outcome, field) ->
            assertTrue("Nothing was changed." in outcome.refused.orEmpty()) { "$field: ${outcome.output}" }
        }
        assertEquals(emptyList<String>(), fixture.legalVersions() + fixture.records())
    }
}
