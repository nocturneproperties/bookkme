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
        private const val ROLE = "deployment/ansible/roles/ssh_access/files"
        private const val FAR_FUTURE = 2_524_705_445
        private const val PARKED_AT = FAR_FUTURE
        private val SERVICES = listOf("appointments", "authorization", "billing", "business", "notifications", "user")
        private val TERMS = "document" to "TERMS_OF_SERVICE"
        private val CHANGES = mapOf(
            "change_en" to "New provider: Example's \\ \"Cloud\" = hosting; -- $(id)",
            "change_uk" to "Новий постачальник: «Хмара» — хостинг.",
            "change_pl" to "Nowy dostawca: „Chmura” – hosting.",
        )
        private val REACH = listOf("accounts", "email", "email_unsure", "push", "telegram", "unreached")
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
            migrate("notifications")
            migrate("appointments")
            migrate("billing")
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
        val ownEffectiveTime = FAR_FUTURE + request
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

        fun publishTerms() {
            val published = publishLegalVersion(*legalVersion(), TERMS, "effective" to ownEffectiveTime)
            check(published.refused == null) { published.output }
        }

        fun announcement(vararg fields: Pair<String, Any>): Map<String, String> {
            val version = mapOf(TERMS, "version" to legalVersionName) + fields
            val checked = send("legal-announcement", *version.toList().toTypedArray())
            check(checked.refused == null && checked.exitCode == 0) { checked.output + checked.errors }
            return checked.answer
        }

        fun announce(expected: Any, vararg fields: Pair<String, Any>): Outcome {
            val change = mapOf(TERMS, "version" to legalVersionName, "request" to request, "expected" to expected)
            return send("legal-announce", *(change + CHANGES + fields).toList().toTypedArray())
        }

        fun noticed(): List<String?> {
            return read(
                "SELECT `document` FROM user.legal_document_notice " +
                    "WHERE version = '$legalVersionName' AND user_id = UNHEX('${userId.toHexString()}')",
            )
        }

        fun insertTelegramIdentity() {
            execute(
                "INSERT INTO authorization.telegram_identity SET id = UNHEX(MD5('$userId')), " +
                    "auth_id = UNHEX(MD5('$userId')), telegram_id_index = '${userId.toHexString()}', " +
                    "created_at = NOW(6)",
            )
        }

        fun insertNotificationTargets(
            isPushOn: Boolean = false,
            hasPushToken: Boolean = false,
            hasTelegram: Boolean = false,
        ) {
            val owner = "createdAt = NOW(6), user_id = UNHEX('${userId.toHexString()}')"
            val settings = "UNHEX(MD5('settings $userId'))"
            execute("INSERT INTO notifications.notification_settings SET id = $settings, $owner")
            listOf(false, false, isPushOn).forEachIndexed { channel, isOn ->
                execute(
                    "INSERT INTO notifications.notification_channels SET id = UNHEX(MD5('$channel $userId')), " +
                        "createdAt = NOW(6), settings_id = $settings, channel = $channel, enabled = $isOn, " +
                        "available_to_clients = TRUE",
                )
            }
            execute(
                "INSERT INTO notifications.notification_email_targets SET id = UNHEX(MD5('$userId')), $owner, " +
                    "email_encrypted = '', source_updated_at = NOW(6)",
            )
            repeat(2) { device ->
                execute(
                    "INSERT INTO notifications.device SET id = UNHEX(MD5('$device $userId')), $owner, " +
                        "auth_id = UNHEX(MD5('$userId')), device_uuid = UNHEX(MD5('uuid $device $userId')), " +
                        "`language` = 0, notification_token = ${if (hasPushToken) "'token'" else "NULL"}",
                )
            }
            if (hasTelegram) {
                execute(
                    "INSERT INTO notifications.notification_telegram_targets SET id = UNHEX(MD5('$userId')), " +
                        "$owner, telegram_tag_encrypted = ''",
                )
            }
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

        fun insertFlag(isVisibleToApps: Boolean, service: String = "billing"): String {
            val name = "flag_${userId.toHexString().take(20)}"
            execute("INSERT INTO $service.feature_flag SET name = '$name', visible_to_apps = $isVisibleToApps")
            return name
        }

        fun setFlag(name: String, enabled: Any): Outcome {
            return send("flag-set", "flag" to name, "enabled" to enabled, "request" to request)
        }

        fun flags(outcome: Outcome = send("flag-list")): List<String> {
            check(outcome.refused == null && outcome.exitCode == 0) { outcome.output + outcome.errors }
            return outcome.answer.getValue("flags").split(",")
        }

        fun flagRow(name: String, service: String = "billing"): String? {
            return read(
                "SELECT enabled, visible_to_apps FROM $service.feature_flag WHERE name = '$name'",
            ).singleOrNull()
        }

        fun park(service: String, vararg topics: String, isRequested: Boolean = false) {
            topics.forEach { topic ->
                val id = Uuid.random().toHexString()
                execute(
                    "INSERT INTO `$service`.exhausted_event SET id = UNHEX('$id'), idempotency_key = '$id', " +
                        "createdAt = '2050-01-02 03:04:05', original_topic = '$topic', attempt = 3, " +
                        "payload = '$email', replay_requested = $isRequested",
                )
            }
        }

        fun parkedTopic(): String {
            return "test.topic_${userId.toHexString().take(20)}"
        }

        fun parkedEvents(): List<String> {
            val outcome = send("events-list")
            check(outcome.refused == null && outcome.exitCode == 0) { outcome.output + outcome.errors }
            check(email !in outcome.output) { "The list shows an event's content" }
            return outcome.answer["events"]?.split(",").orEmpty()
        }

        fun replay(service: String, topic: String, expected: Any): Outcome {
            return send(
                "events-replay",
                "request" to request,
                "service" to service,
                "topic" to topic,
                "expected" to expected,
            )
        }

        fun requested(service: String, topic: String): List<String?> {
            return read(
                "SELECT replay_requested FROM `$service`.exhausted_event WHERE original_topic = '$topic' " +
                    "ORDER BY replay_requested",
            )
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
            "UPDATE user.legal_document_version SET announced_at = NULL;",
            "SELECT * FROM user.legal_document_notice;",
            "SELECT * FROM appointments.feature_flag;",
            "UPDATE appointments.feature_flag SET enabled = TRUE;",
            "SELECT * FROM billing.feature_flag;",
            "UPDATE billing.feature_flag SET enabled = TRUE;",
            "SELECT * FROM notifications.exhausted_event;",
            "UPDATE notifications.exhausted_event SET replay_requested = TRUE;",
            "DELETE FROM notifications.exhausted_event;",
            "SELECT * FROM notifications.device;",
            "SELECT * FROM authorization.telegram_identity;",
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

    @Test
    fun `should count whom a notice reaches on each channel`() = runIntegrationTest {
        given()
        val fixture = SutFixture()
        fixture.publishTerms()
        val before = fixture.announcement()
        val byEmailAndPush = SutFixture().apply { insertAccount() }
        val withPushOff = SutFixture().apply { insertAccount() }
        val telegramAccount = SutFixture().apply { insertAccount() }
        val demo = SutFixture().apply { insertAccount(mapOf("demo_expires_at" to "NOW(6)")) }
        val withoutSettings = SutFixture().apply { insertAccount() }
        val erased = SutFixture().apply { insertAccount() }
        byEmailAndPush.insertNotificationTargets(isPushOn = true, hasPushToken = true)
        withPushOff.insertNotificationTargets(hasPushToken = true)
        telegramAccount.insertTelegramIdentity()
        telegramAccount.insertNotificationTargets(isPushOn = true, hasTelegram = true)
        demo.insertNotificationTargets(isPushOn = true)
        erased.insertNotificationTargets()
        erased.send("account-erase-now", *erased.change(), "businesses" to 0)

        whenn()
        val after = fixture.announcement()

        then()
        val added = REACH.associateWith { after.getValue(it).toInt() - before.getValue(it).toInt() }
        assertEquals(REACH.zip(listOf(5, 2, 1, 1, 1, 2)).toMap(), added)
        assertEquals("${fixture.ownEffectiveTime}", after["effective"])
        assertTrue(after.getValue("seconds_left").toLong() > 0)
        assertNull(after["announced"])
        assertEquals("0", after["marked"])
        assertEquals(emptyList<String>(), withoutSettings.noticed())
    }

    @Test
    fun `should mark every account once for a version and record it`() = runIntegrationTest {
        given()
        val fixture = SutFixture()
        fixture.insertAccount()
        fixture.publishTerms()
        val accounts = fixture.announcement().getValue("accounts").toInt()

        whenn()
        val outdated = fixture.announce(accounts + 1)
        val markedTooEarly = fixture.noticed()
        val announced = fixture.announce(accounts)
        val again = fixture.announce(accounts)
        val signedUpLater = SutFixture().apply { insertAccount() }
        val afterwards = fixture.announcement()

        then()
        assertTrue("changed since" in outdated.refused.orEmpty()) { outdated.output + outdated.errors }
        assertEquals(emptyList<String>(), markedTooEarly)
        assertEquals("$accounts", announced.answer["marked"]) { announced.output + announced.errors }
        assertTrue("already announced" in again.refused.orEmpty()) { again.output + again.errors }
        assertEquals("$accounts", afterwards["marked"])
        assertNotNull(afterwards["announced"])
        assertEquals(listOf("TERMS_OF_SERVICE"), fixture.noticed())
        assertEquals(emptyList<String>(), signedUpLater.noticed())
        assertEquals(
            listOf(
                "anna|legal publish|TERMS_OF_SERVICE ${fixture.legalVersionName} published",
                "anna|legal announce|TERMS_OF_SERVICE ${fixture.legalVersionName} announced to $accounts accounts",
            ),
            fixture.records(),
        )
    }

    @Test
    fun `should announce the data processing agreement only to people who own a business`() = runIntegrationTest {
        given()
        val agreement = "document" to "DATA_PROCESSING_AGREEMENT"
        val owner = SutFixture().apply { insertAccount() }
        val client = SutFixture().apply { insertAccount() }
        repeat(2) { owner.insertBusiness() }
        owner.publishLegalVersion(*owner.legalVersion(), agreement)

        whenn()
        val accounts = owner.announcement(agreement).getValue("accounts")
        val announced = owner.announce(accounts, agreement)

        then()
        assertEquals(accounts, announced.answer["marked"]) { announced.output + announced.errors }
        val marked = owner.read(
            "SELECT LOWER(HEX(user_id)) FROM user.legal_document_notice WHERE version = '${owner.legalVersionName}'",
        )
        assertEquals(accounts.toInt(), marked.size)
        assertTrue(owner.userId.toHexString() in marked)
        assertFalse(client.userId.toHexString() in marked)
    }

    @Test
    fun `should refuse to announce a version that isn't published or is already in effect`() = runIntegrationTest {
        given()
        val unpublished = SutFixture()
        val inEffect = SutFixture()
        inEffect.insertAccount()
        inEffect.execute(
            "INSERT INTO user.legal_document_version (document, version, url, effective_at) " +
                "VALUES ('TERMS_OF_SERVICE', '${inEffect.legalVersionName}', '$LEGAL_URL', '2001-01-01 00:00:00')",
        )

        whenn()
        val checked = unpublished.announcement()
        val refusals = listOf(unpublished, inEffect).map { it.announce(it.announcement().getValue("accounts")) }

        then()
        assertNull(checked["effective"])
        assertTrue("isn't published" in refusals.first().refused.orEmpty()) { refusals.first().output }
        assertTrue("already in effect" in refusals.last().refused.orEmpty()) { refusals.last().output }
        assertTrue(inEffect.announcement().getValue("seconds_left").toLong() < 0)
        assertEquals(emptyList<String>(), inEffect.noticed() + unpublished.records() + inEffect.records())
    }

    @Test
    fun `should store what changed exactly as written in every language`() = runIntegrationTest {
        given()
        val fixture = SutFixture()
        fixture.insertAccount()
        fixture.publishTerms()

        whenn()
        val announced = fixture.announce(fixture.announcement().getValue("accounts"))

        then()
        assertNull(announced.refused)
        val stored = CHANGES.keys.map { column ->
            fixture.read(
                "SELECT HEX(CONVERT($column USING utf8mb4)) FROM user.legal_document_version " +
                    "WHERE version = '${fixture.legalVersionName}'",
            ).single()
        }
        assertEquals(CHANGES.values.map { it.toByteArray().toHexString(HexFormat.UpperCase) }, stored)
    }

    @Test
    fun `should refuse an announcement that doesn't say what changed in every language`() = runIntegrationTest {
        given()
        val fixture = SutFixture()
        fixture.insertAccount()
        fixture.publishTerms()
        val accounts = fixture.announcement().getValue("accounts")
        val invalid = listOf("", "  ", "x".repeat(401), "two\tcolumns")

        whenn()
        val refusals = invalid.flatMap { text -> CHANGES.keys.map { fixture.announce(accounts, it to text) } }
        val longest = fixture.announce(accounts, *CHANGES.keys.map { it to "„".repeat(400) }.toTypedArray())

        then()
        refusals.forEach { assertTrue("what changed" in it.refused.orEmpty()) { it.output + it.errors } }
        assertEquals(accounts, longest.answer["marked"]) { longest.output + longest.errors }
    }

    @Test
    fun `should list every flag the server knows and record nothing`() = runIntegrationTest {
        given()
        val fixture = SutFixture()
        val serverOnly = fixture.insertFlag(isVisibleToApps = false, service = "appointments")

        whenn()
        val flags = fixture.flags()

        then()
        assertTrue("subscription_required:off:apps:billing" in flags) { "$flags" }
        assertTrue("$serverOnly:off:server:appointments" in flags) { "$flags" }
        assertEquals(flags.sorted(), flags)
        assertEquals(emptyList<String>(), fixture.records())
    }

    @Test
    fun `should turn a flag of either service on and off and record both`() = runIntegrationTest {
        given()
        val fixtures = listOf("appointments", "billing").associateWith { SutFixture() }
        val untouched = SutFixture().insertFlag(isVisibleToApps = true)

        fixtures.forEach { (service, fixture) ->
            val flag = fixture.insertFlag(isVisibleToApps = true, service)

            whenn()
            val turnedOn = fixture.flags(fixture.setFlag(flag, enabled = 1))
            val rowTurnedOn = fixture.flagRow(flag, service)
            val turnedOff = fixture.flags(fixture.setFlag(flag, enabled = 0))

            then()
            assertTrue("$flag:on:apps:$service" in turnedOn) { "$turnedOn" }
            assertTrue("$untouched:off:apps:billing" in turnedOn) { "$turnedOn" }
            assertEquals("1|1", rowTurnedOn)
            assertTrue("$flag:off:apps:$service" in turnedOff) { "$turnedOff" }
            assertEquals(listOf("anna|flag set|$flag on", "anna|flag set|$flag off"), fixture.records())
        }
    }

    @Test
    fun `should refuse a flag that is unknown, not valid or already in the requested state`() = runIntegrationTest {
        given()
        val fixture = SutFixture()
        val flag = fixture.insertFlag(isVisibleToApps = true)

        whenn()
        val unknown = fixture.setFlag("${flag}_2", enabled = 1)
        val unchanged = fixture.setFlag(flag, enabled = 0)
        val invalid =
            listOf("", "' OR 1=1", flag.uppercase(), "x".repeat(65)).map { fixture.setFlag(it, enabled = 1) } +
                fixture.setFlag(flag, enabled = 2)

        then()
        assertTrue("doesn't know this flag" in unknown.refused.orEmpty()) { unknown.output + unknown.errors }
        assertTrue("already" in unchanged.refused.orEmpty()) { unchanged.output + unchanged.errors }
        invalid.forEach { assertTrue("Nothing was changed" in it.refused.orEmpty()) { it.output + it.errors } }
        assertEquals("0|1", fixture.flagRow(flag))
        assertNull(fixture.flagRow("${flag}_2"))
        assertEquals(emptyList<String>(), fixture.records())
    }

    @Test
    fun `should list the parked events of every service by topic and record nothing`() = runIntegrationTest {
        given()
        val fixture = SutFixture()
        val topic = fixture.parkedTopic()
        SERVICES.forEach { fixture.park(it, topic, topic) }
        fixture.park("user", topic, isRequested = true)
        fixture.park("user", "$topic.other")

        whenn()
        val parked = fixture.parkedEvents().filter { topic in it }

        then()
        assertEquals(
            listOf(
                "appointments:$topic:2:0:$PARKED_AT",
                "authorization:$topic:2:0:$PARKED_AT",
                "billing:$topic:2:0:$PARKED_AT",
                "business:$topic:2:0:$PARKED_AT",
                "notifications:$topic:2:0:$PARKED_AT",
                "user:$topic:3:1:$PARKED_AT",
                "user:$topic.other:1:0:$PARKED_AT",
            ),
            parked,
        )
        assertEquals(emptyList<String>(), fixture.records())
    }

    @Test
    fun `should request the replay of one service's topic and record it`() = runIntegrationTest {
        given()
        val fixtures = SERVICES.associateWith { SutFixture() }
        fixtures.forEach { (service, fixture) ->
            val topic = fixture.parkedTopic()
            SERVICES.forEach { fixture.park(it, topic) }
            fixture.park(service, topic, "$topic.other")
            fixture.park(service, topic, isRequested = true)
        }

        whenn()
        val outcomes = fixtures.mapValues { (service, fixture) ->
            fixture.replay(service, fixture.parkedTopic(), expected = 2)
        }

        then()
        fixtures.forEach { (service, fixture) ->
            val outcome = outcomes.getValue(service)
            val topic = fixture.parkedTopic()
            assertEquals("2", outcome.answer["requested"]) { outcome.output + outcome.errors }
            assertEquals(listOf("1", "1", "1"), fixture.requested(service, topic))
            assertEquals(listOf("0"), fixture.requested(service, "$topic.other"))
            (SERVICES - service).forEach { assertEquals(listOf("0"), fixture.requested(it, topic)) }
            assertEquals(listOf("anna|events replay|$service $topic requested for 2 events"), fixture.records())
        }
    }

    @Test
    fun `should request no replay when the parked events aren't the ones that were shown`() = runIntegrationTest {
        given()
        val fixture = SutFixture()
        val topic = fixture.parkedTopic()
        fixture.park("business", topic, topic)
        fixture.park("user", topic, isRequested = true)

        whenn()
        val fewerShown = fixture.replay("business", topic, expected = 1)
        val moreShown = fixture.replay("business", topic, expected = 3)
        val alreadyRequested = fixture.replay("user", topic, expected = 1)
        val notParked = fixture.replay("appointments", topic, expected = 1)
        val invalid = listOf(
            fixture.replay("mysql", topic, expected = 2),
            fixture.replay("business`.client", topic, expected = 2),
            fixture.replay("business", "' OR 1=1", expected = 2),
            fixture.replay("business", "", expected = 2),
            fixture.replay("business", topic, expected = 0),
        )

        then()
        listOf(fewerShown, moreShown).forEach {
            assertTrue("changed since it was shown" in it.refused.orEmpty()) { it.output + it.errors }
        }
        listOf(alreadyRequested, notParked).forEach {
            assertTrue("waits for a replay any more" in it.refused.orEmpty()) { it.output + it.errors }
        }
        (invalid + fewerShown + notParked).forEach {
            assertTrue("Nothing was changed" in it.refused.orEmpty()) { it.output + it.errors }
        }
        assertEquals(listOf("0", "0"), fixture.requested("business", topic))
        assertEquals(emptyList<String>(), fixture.records())
    }
}
