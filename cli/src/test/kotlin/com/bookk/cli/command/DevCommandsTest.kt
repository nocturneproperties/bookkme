package com.bookk.cli.command

import com.bookk.cli.Environment
import com.bookk.cli.dev.DevOperations
import com.bookk.cli.release.CliBuild
import com.bookk.cli.system.FakeConsole
import com.bookk.cli.system.FakeContainer
import com.bookk.cli.system.LocalDocker
import com.bookk.cli.system.LocalNetwork
import com.bookk.cli.system.NetworkAddress
import com.bookk.cli.system.OperatorFolder
import com.bookk.cli.system.Place
import com.bookk.cli.system.Programs
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.createDirectory
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText

internal class DevCommandsTest {

    private class SutFixture(vararg answers: String, startFolder: Path? = null) {
        val home: Path = Files.createTempDirectory("home")
        val console = FakeConsole(answers.toList())
        val programs = mockk<Programs>()
        val network = mockk<LocalNetwork>()
        private val localEnvironment = mapOf("PATH" to "/bin", "GOST_API" to ":18080")
        private val remoteDocker =
            mapOf("DOCKER_HOST" to "ssh://root@203.0.113.10", "DOCKER_CONTEXT" to "swarm-manager")
        private val operatorPlace = Place(home, localEnvironment + remoteDocker)
        private val sut = BookkmeCli(
            build = CliBuild(version = "1.2.3", isRelease = false),
            console = console,
            operations = Operations(
                playbooks = mockk(),
                vault = mockVaultOperations(),
                backups = mockBackupOperations(),
                serverReleases = mockk(),
                checkAccess = mockk(),
                updateCli = mockk(),
                accounts = Environment.entries.associateWith { unusedAccountOperations() },
                legal = Environment.entries.associateWith { mockLegalOperations() },
                flags = Environment.entries.associateWith { mockFlagOperations() },
                traces = Environment.entries.associateWith { mockk() },
                events = Environment.entries.associateWith { mockEventOperations() },
                dev = DevOperations(
                    docker = LocalDocker(programs, operatorPlace),
                    network = network,
                    operatorFolder = OperatorFolder(home),
                    programs = programs,
                    console = console,
                    operatorPlace = operatorPlace,
                    startFolder = startFolder ?: home,
                ),
            ),
        )

        val phoneFile: Path = home.resolve(".bookkme/phone")

        init {
            every { network.addresses() } returns listOf(MACHINE, VPN)
            every { network.isListening(any()) } returns true
            every { programs.read(match { "ps" in it }, any()) } answers {
                FakeContainer.list(CONTAINERS, firstArg())
            }
            every { programs.read(match { it.first() == "curl" }) } returns "\n200"
            every { programs.read(listOf("gost", "-V")) } returns "gost 3.3.3 (go1.27.3 darwin/arm64)\n"
            every { programs.run(any(), any()) } returns 0
        }

        fun dockerPlace(folder: Path = home): Place {
            return Place(folder, localEnvironment)
        }

        fun savePhone(address: String) {
            home.resolve(".bookkme").createDirectory()
            phoneFile.writeText(address)
        }

        fun answersFrom(address: String, answer: String?) {
            every { programs.read(match { it.first() == "curl" && it.last().startsWith(address) }) } returns answer
        }

        fun run(command: String): Int {
            return sut.run(command.split(" "))
        }

        fun lineOf(part: String): String {
            return console.output.lines().single { part in it }
        }

        fun verifyNoProxyStarted() {
            verify(exactly = 0) { programs.run(any(), any()) }
        }
    }

    @Test
    fun `should roll out the checkout it is started in on the local Docker`() = runUnitTest {
        given()
        val checkout = checkout()
        val fromRoot = SutFixture(startFolder = checkout)
        val fromInside = SutFixture(startFolder = checkout.resolve("cli/src").createDirectories())

        whenn()
        val exitCodes = listOf(fromRoot.run("dev rollout"), fromInside.run("dev rollout --microservices"))

        then()
        assertEquals(listOf(0, 0), exitCodes)
        val scripts = checkout.resolve("deployment/dev")
        verify(exactly = 1) {
            fromRoot.programs.run(listOf("sh", "rollout-monolith.sh"), fromRoot.dockerPlace(scripts))
            fromInside.programs.run(listOf("sh", "rollout.sh"), fromInside.dockerPlace(scripts))
        }
        assertTrue(fromRoot.console.questions.isEmpty() && fromInside.console.questions.isEmpty())
    }

    @Test
    fun `should fail with the exit code of the rollout script`() = runUnitTest {
        given()
        val fixture = SutFixture(startFolder = checkout())
        every { fixture.programs.run(any(), any()) } returns 17

        whenn()
        val exitCode = fixture.run("dev rollout")

        then()
        assertEquals(17, exitCode)
    }

    @Test
    fun `should change nothing outside a checkout and say what is missing`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val exitCode = fixture.run("dev rollout")

        then()
        assertEquals(1, exitCode)
        assertTrue("isn't inside a checkout" in fixture.console.errors)
        assertTrue("Nothing was changed." in fixture.console.errors)
        verify(exactly = 0) { fixture.programs.run(any(), any()) }
    }

    @Test
    fun `should stop and remove every container of the dev stack, and no other`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val commands = mutableListOf<List<String>>()
        every { fixture.programs.read(capture(commands), fixture.dockerPlace()) } answers {
            if ("ps" in commands.last()) FakeContainer.list(CONTAINERS, commands.last()) else "c1\nc2\n"
        }

        whenn()
        val exitCode = fixture.run("dev stop")

        then()
        assertEquals(0, exitCode) { fixture.console.errors }
        assertEquals(
            listOf(
                listOf("docker", "--context", "default", "stop", "c1", "c2"),
                listOf("docker", "--context", "default", "rm", "c1", "c2"),
            ),
            commands.drop(1),
        )
        assertTrue("Its data is kept" in fixture.console.output)
        assertTrue(fixture.console.questions.isEmpty())
    }

    @Test
    fun `should leave the dev stack of another project alone`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val otherStack = listOf(FakeContainer.ofStack("x1", "shop", "Up 2 days", "/work/shop/deployment/dev"))
        every { fixture.programs.read(match { "ps" in it }, any()) } answers {
            FakeContainer.list(otherStack, firstArg())
        }

        whenn()
        val exitCode = fixture.run("dev stop")

        then()
        assertEquals(0, exitCode)
        assertTrue("isn't running" in fixture.console.output)
        verify(exactly = 0) { fixture.programs.read(match { "stop" in it || "rm" in it }, any()) }
    }

    @Test
    fun `should stop nothing when the dev stack isn't there`() = runUnitTest {
        given()
        val fixture = SutFixture()
        every { fixture.programs.read(match { "ps" in it }, any()) } returns "\n"

        whenn()
        val exitCode = fixture.run("dev stop")

        then()
        assertEquals(0, exitCode)
        assertTrue("isn't running" in fixture.console.output)
        verify(exactly = 0) { fixture.programs.read(match { "stop" in it || "rm" in it }, any()) }
    }

    @Test
    fun `should not claim that the stack is stopped when Docker fails`() = runUnitTest {
        given()
        val failsToStop = SutFixture()
        every { failsToStop.programs.read(match { "stop" in it }, any()) } returns null
        val withoutDocker = SutFixture()
        every { withoutDocker.programs.read(match { "ps" in it }, any()) } returns null

        whenn()
        val exitCodes = listOf(failsToStop.run("dev stop"), withoutDocker.run("dev stop"))

        then()
        assertEquals(listOf(1, 1), exitCodes)
        assertTrue("dev status" in failsToStop.console.errors)
        assertTrue("Docker" in withoutDocker.console.errors)
        assertFalse("kept" in failsToStop.console.output + withoutDocker.console.output)
        verify(exactly = 0) { failsToStop.programs.read(match { "rm" in it }, any()) }
    }

    @Test
    fun `should show the containers, the machine's address and that both addresses answer`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val exitCode = fixture.run("dev status")

        then()
        assertEquals(0, exitCode) { fixture.console.errors }
        assertTrue("Up 3 minutes (healthy)" in fixture.lineOf("database"))
        assertTrue("Exited (143)" in fixture.lineOf("monolith"))
        assertFalse("shop" in fixture.console.output)
        assertTrue("192.168.1.12" in fixture.console.output)
        assertFalse("✗" in fixture.console.output) { fixture.console.output }
        assertTrue("answers through the SOCKS5 proxy" in fixture.lineOf("local.bookkme.app"))
        assertTrue("answers through the HTTP proxy" in fixture.lineOf("local-app.bookkme.app"))
        verify(exactly = 1) {
            fixture.programs.read(
                match {
                    "socks5h://127.0.0.1:8889" in it && "https://local.bookkme.app" in it.last()
                },
            )
            fixture.programs.read(
                match {
                    "http://127.0.0.1:8082" in it && "https://local-app.bookkme.app" in it.last()
                },
            )
        }
        verify(exactly = 0) { fixture.programs.run(any(), any()) }
        assertFalse(fixture.home.resolve(".bookkme").exists())
    }

    @Test
    fun `should name the missing part and what can't be tested without it`() = runUnitTest {
        given()
        val vpn = SutFixture().apply { every { network.addresses() } returns listOf(MACHINE) }
        val socks = SutFixture().apply { every { network.isListening(8889) } returns false }
        val http = SutFixture().apply { every { network.isListening(8082) } returns false }
        val webApp = SutFixture().apply { every { network.isListening(8081) } returns false }
        val api = SutFixture().apply { answersFrom("http://localhost/", null) }

        whenn()
        val exitCodes = listOf(vpn, socks, http, webApp, api).map { it.run("dev status") }

        then()
        assertEquals(List(5) { 0 }, exitCodes)
        assertMissing(vpn, "VPN", apps = "not tested without the VPN", web = "not tested without the VPN")
        assertMissing(socks, "SOCKS5 proxy ", apps = "not tested without the SOCKS5 proxy", web = "answers")
        assertMissing(http, "HTTP proxy ", apps = "answers", web = "not tested without the HTTP proxy")
        assertMissing(webApp, "Web app server ", apps = "answers", web = "not tested without the web app server")
        assertTrue("not running on port 8081, start it" in webApp.lineOf("Web app server"))
        assertMissing(api, "API", apps = "not tested without the API", web = "answers")
    }

    @Test
    fun `should show an address that fails although every part is there`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.answersFrom("https://local.bookkme.app", "<html>\n502")
        fixture.answersFrom("https://local-app.bookkme.app", null)

        whenn()
        val exitCode = fixture.run("dev status")

        then()
        assertEquals(0, exitCode)
        assertTrue("✗" in fixture.lineOf("local.bookkme.app") && "HTTP 502" in fixture.lineOf("local.bookkme.app"))
        assertTrue("✗" in fixture.lineOf("local-app.bookkme.app"))
        assertTrue("no answer" in fixture.lineOf("local-app.bookkme.app"))
    }

    @Test
    fun `should show the status without a stack or a network, but not without Docker`() = runUnitTest {
        given()
        val stopped = SutFixture()
        every { stopped.programs.read(match { "ps" in it }, any()) } returns ""
        every { stopped.network.addresses() } returns emptyList()
        val withoutDocker = SutFixture()
        every { withoutDocker.programs.read(match { "ps" in it }, any()) } returns null

        whenn()
        val exitCodes = listOf(stopped.run("dev status"), withoutDocker.run("dev status"))

        then()
        assertEquals(listOf(0, 1), exitCodes)
        assertTrue("dev rollout" in stopped.console.output)
        assertTrue("isn't on a network" in stopped.console.output)
        assertTrue("Docker" in withoutDocker.console.errors)
    }

    @Test
    fun `should run both proxies in one process for the phone and the machine only`() = runUnitTest {
        given()
        val fixture = SutFixture()
        every { fixture.network.isListening(any()) } returns false

        whenn()
        val exitCode = fixture.run("dev proxy --phone 192.168.1.16")

        then()
        assertEquals(0, exitCode) { fixture.console.errors }
        val admitted = "admission=~127.0.0.1,::1,192.168.1.12,192.168.1.16"
        verify(exactly = 1) {
            fixture.programs.run(
                listOf("gost", "-L", "socks5://:8889?$admitted", "-L", "http://:8082?$admitted"),
                match { "GOST_API" !in it.environment && it.environment["GOST_LOGGER_LEVEL"] == "fatal" },
            )
        }
        assertEquals("192.168.1.16", fixture.phoneFile.readText().trim())
        assertTrue("192.168.1.12:8889" in fixture.console.output)
        assertTrue("192.168.1.12:8082" in fixture.console.output)
        assertTrue("Ctrl+C" in fixture.console.output)
    }

    @Test
    fun `should remember the phone and replace it by a new one`() = runUnitTest {
        given()
        val remembered = SutFixture().apply { savePhone("192.168.1.16\n") }
        val replaced = SutFixture().apply { savePhone("192.168.1.16\n") }
        listOf(remembered, replaced).forEach { every { it.network.isListening(any()) } returns false }

        whenn()
        val exitCodes = listOf(remembered.run("dev proxy"), replaced.run("dev proxy --phone 192.168.1.17"))

        then()
        assertEquals(listOf(0, 0), exitCodes)
        verify(exactly = 1) {
            remembered.programs.run(match { it.last().endsWith(",192.168.1.16") }, any())
            replaced.programs.run(match { it.last().endsWith(",192.168.1.17") && "1.16" !in it.last() }, any())
        }
        assertEquals("192.168.1.17", replaced.phoneFile.readText().trim())
    }

    @Test
    fun `should ask for the phone's address when none is known`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val exitCode = fixture.run("dev proxy")

        then()
        assertEquals(1, exitCode)
        assertTrue("--phone" in fixture.console.errors)
        fixture.verifyNoProxyStarted()
    }

    @Test
    fun `should never open the proxies to more than one private address`() = runUnitTest {
        given()
        val addresses =
            listOf(
                "192.168.1.0/24",
                "0.0.0.0/0",
                "0.0.0.0",
                "192.168.1.16,192.168.1.17",
                "192.168.1.*",
                "192.168.1.256",
                "192.168.1",
                "8.8.8.8",
                "172.32.0.1",
                "::/0",
                "phone.local",
                "192.168.1.16&x=y",
            )

        whenn()
        val given = addresses.map { address -> SutFixture().also { it.run("dev proxy --phone $address") } }
        val remembered = addresses.map { address ->
            SutFixture().also {
                it.savePhone(address)
                it.run("dev proxy")
            }
        }

        then()
        given.forEach { assertFalse(it.phoneFile.exists()) }
        (given + remembered).forEach { fixture ->
            assertTrue("isn't the address of a phone" in fixture.console.errors) { fixture.console.errors }
            fixture.verifyNoProxyStarted()
        }
    }

    @Test
    fun `should say how to install gost when it is missing or too old to refuse other devices`() = runUnitTest {
        given()
        val answers = listOf(null, "gost 2.12.0 (go1.21 linux/amd64)\n", "")

        whenn()
        val fixtures = answers.map { answer ->
            val fixture = SutFixture()
            every { fixture.programs.read(listOf("gost", "-V")) } returns answer
            fixture to fixture.run("dev proxy --phone 192.168.1.16")
        }

        then()
        fixtures.forEach { (fixture, exitCode) ->
            assertEquals(1, exitCode)
            assertTrue("brew install gost" in fixture.console.errors)
            fixture.verifyNoProxyStarted()
        }
    }

    @Test
    fun `should name the ports that are already in use`() = runUnitTest {
        given()
        val one = SutFixture().apply { every { network.isListening(8889) } returns false }
        val both = SutFixture()

        whenn()
        val exitCodes = listOf(one, both).map { it.run("dev proxy --phone 192.168.1.16") }

        then()
        assertEquals(listOf(1, 1), exitCodes)
        assertTrue("Port 8082 is already in use" in one.console.errors)
        assertFalse("8889" in one.console.errors)
        assertTrue("Ports 8889 and 8082 are already in use" in both.console.errors)
        listOf(one, both).forEach { it.verifyNoProxyStarted() }
    }

    @Test
    fun `should not start the proxies on a machine without a network`() = runUnitTest {
        given()
        val fixture = SutFixture()
        every { fixture.network.isListening(any()) } returns false
        every { fixture.network.addresses() } returns listOf(VPN)

        whenn()
        val exitCode = fixture.run("dev proxy --phone 192.168.1.16")

        then()
        assertEquals(1, exitCode)
        assertTrue("isn't on a network" in fixture.console.errors)
        fixture.verifyNoProxyStarted()
    }

    @Test
    fun `should offer the commands on dev only and explain them in the menu`() = runUnitTest {
        given()
        val menu = SutFixture("exit")
        val prod = SutFixture()

        whenn()
        val exitCodes = listOf(menu.run("dev"), prod.run("prod stop"))

        then()
        assertEquals(listOf(0, 2), exitCodes)
        val lines = menu.console.output.lines().map(String::trim)
        assertTrue(lines.any { it.startsWith("Rollout") && "checkout" in it }) { menu.console.output }
        assertTrue(lines.any { it.startsWith("Proxy") && "phone" in it })
        assertTrue(lines.any { it.startsWith("Account") && "find · " in it })
        assertEquals("stop exists only for dev", prod.console.errors)
        verify(exactly = 0) { prod.programs.read(any(), any()) }
    }

    private fun checkout(): Path {
        val checkout = Files.createTempDirectory("checkout")
        val scripts = checkout.resolve("deployment/dev").createDirectories()
        listOf("rollout.sh", "rollout-monolith.sh").forEach { scripts.resolve(it).writeText("") }
        return checkout
    }

    private fun assertMissing(fixture: SutFixture, part: String, apps: String, web: String) {
        assertTrue("✗ $part" in fixture.console.output) { fixture.console.output }
        assertTrue(apps in fixture.lineOf("local.bookkme.app")) { fixture.console.output }
        assertTrue(web in fixture.lineOf("local-app.bookkme.app")) { fixture.console.output }
    }

    private companion object {
        val MACHINE = NetworkAddress("192.168.1.12", isTunnel = false)
        val VPN = NetworkAddress("172.16.91.7", isTunnel = true)
        val DEV_LABEL = mapOf("com.bookkme.dev" to "true")
        val CONTAINERS = listOf(
            FakeContainer.ofStack(
                "c1",
                "database",
                "Up 3 minutes (healthy)",
                "/work/bookkme/deployment/dev",
                DEV_LABEL,
            ),
            FakeContainer.ofStack(
                "c2",
                "monolith",
                "Exited (143) 2 minutes ago",
                "/work/bookkme/deployment/dev",
                DEV_LABEL,
            ),
            FakeContainer.ofStack("x1", "shop", "Up 2 days", "/work/shop/deployment/dev"),
        )
    }
}
