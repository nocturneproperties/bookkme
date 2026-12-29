package com.bookk.cli.command

import com.bookk.cli.CommandRefused
import com.bookk.cli.Environment
import com.bookk.cli.access.CheckAccess
import com.bookk.cli.access.FakeOperationsServer
import com.bookk.cli.account.AccountOperations
import com.bookk.cli.account.Accounts
import com.bookk.cli.ansible.Playbook
import com.bookk.cli.ansible.Playbooks
import com.bookk.cli.backup.DrillBackups
import com.bookk.cli.backup.RehearseCheckout
import com.bookk.cli.backup.RehearseVersion
import com.bookk.cli.release.CliBuild
import com.bookk.cli.release.ServerReleases
import com.bookk.cli.release.UpdateCli
import com.bookk.cli.system.FakeConsole
import com.bookk.cli.vault.CreateVault
import com.bookk.cli.vault.EditVault
import com.bookk.cli.vault.TakeOverVault
import com.bookk.cli.vault.UpdateVault
import com.bookk.cli.vault.ViewVault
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
import kotlin.io.path.Path

internal class BookkmeCliTest {

    private class SutFixture(answers: List<String> = emptyList(), isRelease: Boolean = true) {
        val console = FakeConsole(answers)
        val playbooks = mockk<Playbooks>()
        val createVault = mockk<CreateVault>()
        val takeOverVault = mockk<TakeOverVault>()
        val updateVault = mockk<UpdateVault>()
        val editVault = mockk<EditVault>()
        val viewVault = mockk<ViewVault>()
        val drillBackups = mockk<DrillBackups>()
        val rehearseVersion = mockk<RehearseVersion>()
        val rehearseCheckout = mockk<RehearseCheckout>()
        val serverReleases = mockk<ServerReleases>()
        val checkAccess = mockk<CheckAccess>()
        val updateCli = mockk<UpdateCli>()
        val sut = BookkmeCli(
            build = CliBuild(version = "1.2.3", isRelease = isRelease),
            console = console,
            operations = Operations(
                playbooks = playbooks,
                vault = mockVaultOperations(createVault, takeOverVault, updateVault, editVault, viewVault),
                backups = mockBackupOperations(drillBackups, rehearseVersion, rehearseCheckout),
                serverReleases = serverReleases,
                checkAccess = checkAccess,
                updateCli = updateCli,
                dev = mockDevOperations(),
                accounts = Environment.entries.associateWith { environment ->
                    AccountOperations(environment, Accounts(FakeOperationsServer()), console)
                },
                legal = Environment.entries.associateWith { mockLegalOperations() },
                flags = Environment.entries.associateWith { mockFlagOperations() },
                traces = Environment.entries.associateWith { mockk() },
                events = Environment.entries.associateWith { mockEventOperations() },
            ),
        )

        fun verifyNothingRan() {
            verify(exactly = 0) { playbooks.check(any()) }
            verify(exactly = 0) { playbooks.apply(any(), any(), any()) }
            verify(exactly = 0) { playbooks.run(any()) }
            verify(exactly = 0) { createVault() }
            verify(exactly = 0) { takeOverVault(any()) }
        }
    }

    @Test
    fun `should show the installed version`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val exitCode = fixture.sut.run(listOf("--version"))

        then()
        assertEquals(0, exitCode)
        assertEquals("bookkme 1.2.3", fixture.console.output)
    }

    @Test
    fun `should say when it was built from a checkout`() = runUnitTest {
        given()
        val fixture = SutFixture(isRelease = false)

        whenn()
        fixture.sut.run(listOf("--version"))

        then()
        assertEquals("bookkme 1.2.3 (from a checkout, check mode only)", fixture.console.output)
    }

    @Test
    fun `should update itself without an environment, to the newest or the given version`() = runUnitTest {
        given()
        val fixture = SutFixture()
        every { fixture.updateCli(any()) } returns 0

        whenn()
        val newest = fixture.sut.run(listOf("update"))
        val given = fixture.sut.run(listOf("update", "0.1.0"))

        then()
        assertEquals(listOf(0, 0), listOf(newest, given))
        verify(exactly = 1) { fixture.updateCli(null) }
        verify(exactly = 1) { fixture.updateCli("0.1.0") }
        fixture.verifyNothingRan()
    }

    @Test
    fun `should fail when the update fails`() = runUnitTest {
        given()
        val fixture = SutFixture()
        every { fixture.updateCli(any()) } returns 1

        whenn()
        val exitCode = fixture.sut.run(listOf("update"))

        then()
        assertEquals(1, exitCode)
    }

    @Test
    fun `should not update when the command is wrong or only asks for help`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val tooMany = fixture.sut.run(listOf("update", "0.1.0", "0.2.0"))
        val help = fixture.sut.run(listOf("update", "--help"))

        then()
        assertEquals(listOf(1, 0), listOf(tooMany, help))
        assertTrue("bookkme update" in fixture.console.output)
        verify(exactly = 0) { fixture.updateCli(any()) }
    }

    @Test
    fun `should refuse a command without an environment and show both full commands`() = runUnitTest {
        given()
        val commands = listOf(
            listOf("infra", "check", "--tags", "nginx"),
            listOf("--tags", "nginx", "infra", "check"),
            listOf("production", "infra", "check"),
            listOf("infra", "check", "prod"),
        )

        whenn()
        val runs = commands.map { command ->
            val fixture = SutFixture()
            Triple(command.joinToString(" "), fixture, fixture.sut.run(command))
        }

        then()
        runs.forEach { (command, fixture, exitCode) ->
            assertEquals(2, exitCode)
            assertTrue("  bookkme prod $command\n" in fixture.console.errors)
            assertTrue("  bookkme dev $command" in fixture.console.errors)
            fixture.verifyNothingRan()
        }
    }

    @Test
    fun `should ask for an environment when started alone`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val exitCode = fixture.sut.run(emptyList())

        then()
        assertEquals(2, exitCode)
        assertTrue("  bookkme prod\n  bookkme dev" in fixture.console.errors)
        fixture.verifyNothingRan()
    }

    @Test
    fun `should check the infrastructure in check mode with the given tags`() = runUnitTest {
        given()
        val fixture = SutFixture()
        every { fixture.playbooks.check(any()) } returns 0

        whenn()
        val exitCode = fixture.sut.run(listOf("prod", "infra", "check", "--tags", "nginx,vpn"))

        then()
        assertEquals(0, exitCode)
        verify(exactly = 1) {
            fixture.playbooks.check(Playbook("site.yml", tags = "nginx,vpn"))
        }
    }

    @Test
    fun `should check the whole infrastructure without tags`() = runUnitTest {
        given()
        val fixture = SutFixture()
        every { fixture.playbooks.check(any()) } returns 0

        whenn()
        fixture.sut.run(listOf("prod", "infra", "check"))

        then()
        verify(exactly = 1) {
            fixture.playbooks.check(Playbook("site.yml", tags = null))
        }
    }

    @Test
    fun `should fail with the exit code of the playbook`() = runUnitTest {
        given()
        val fixture = SutFixture()
        every { fixture.playbooks.check(any()) } returns 4

        whenn()
        val exitCode = fixture.sut.run(listOf("prod", "infra", "check"))

        then()
        assertEquals(4, exitCode)
    }

    @Test
    fun `should show why a command was refused`() = runUnitTest {
        given()
        val fixture = SutFixture()
        every { fixture.playbooks.check(any()) } throws CommandRefused("Ansible isn't installed")

        whenn()
        val exitCode = fixture.sut.run(listOf("prod", "infra", "check"))

        then()
        assertEquals(1, exitCode)
        assertEquals("Ansible isn't installed", fixture.console.errors)
    }

    @Test
    fun `should create a new vault or take over an existing one`() = runUnitTest {
        given()
        val fixture = SutFixture()
        every { fixture.createVault() } returns Unit
        every { fixture.takeOverVault(any()) } returns Unit

        whenn()
        val created = fixture.sut.run(listOf("prod", "vault", "create"))
        val takenOver = fixture.sut.run(listOf("prod", "vault", "create", "--from", "old/vault.yml"))

        then()
        assertEquals(listOf(0, 0), listOf(created, takenOver))
        verify(exactly = 1) { fixture.createVault() }
        verify(exactly = 1) { fixture.takeOverVault(Path("old/vault.yml")) }
    }

    @Test
    fun `should fail with the exit code of the vault editor`() = runUnitTest {
        given()
        val fixture = SutFixture()
        every { fixture.editVault(null) } returns 5

        whenn()
        val exitCode = fixture.sut.run(listOf("prod", "vault", "edit"))

        then()
        assertEquals(5, exitCode)
    }

    @Test
    fun `should edit the vault in the given editor, from the command line and the menu`() = runUnitTest {
        given()
        val fixture = SutFixture(answers = listOf("vault edit code --wait", "vault edit nano"))
        every { fixture.editVault(any()) } returns 0

        whenn()
        fixture.sut.run(listOf("prod", "vault", "edit", "code", "--wait"))
        fixture.sut.run(listOf("prod"))

        then()
        verify(exactly = 2) { fixture.editVault("code --wait") }
        verify(exactly = 1) { fixture.editVault("nano") }
    }

    @Test
    fun `should update and view the vault`() = runUnitTest {
        given()
        val fixture = SutFixture()
        every { fixture.updateVault() } returns Unit
        every { fixture.viewVault() } returns 3

        whenn()
        val updated = fixture.sut.run(listOf("prod", "vault", "update"))
        val viewed = fixture.sut.run(listOf("prod", "vault", "view"))

        then()
        assertEquals(listOf(0, 3), listOf(updated, viewed))
        verify(exactly = 1) { fixture.updateVault() }
    }

    @Test
    fun `should apply the infrastructure after asking about production`() = runUnitTest {
        given()
        val fixture = SutFixture()
        every { fixture.playbooks.apply(any(), any()) } returns 4

        whenn()
        val exitCode = fixture.sut.run(listOf("prod", "infra", "apply", "--tags", "nginx"))

        then()
        assertEquals(4, exitCode)
        verify(exactly = 1) {
            fixture.playbooks.apply(Playbook("site.yml", tags = "nginx"), match { "nginx to PRODUCTION" in it })
        }
    }

    @Test
    fun `should bootstrap without a preview, since new servers can't be checked`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val playbook = Playbook("site.yml", tags = "backup", variables = mapOf("allow_new_stacks" to "true"))
        every { fixture.playbooks.apply(any(), any(), any()) } returns 0
        every { fixture.playbooks.check(any()) } returns 0

        whenn()
        fixture.sut.run(listOf("prod", "infra", "bootstrap", "--tags", "backup"))
        fixture.sut.run(listOf("prod", "infra", "bootstrap", "--tags", "backup", "--check"))

        then()
        verify(exactly = 1) {
            fixture.playbooks.apply(playbook, match { "PRODUCTION" in it }, hasPreview = false)
        }
        verify(exactly = 1) { fixture.playbooks.check(playbook) }
    }

    @Test
    fun `should deploy each app with its own playbook`() = runUnitTest {
        given()
        val fixture = SutFixture()
        every { fixture.playbooks.apply(any(), any()) } returns 0
        every { fixture.serverReleases.requireSupported("0.25.0") } returns Unit
        val playbooks = mapOf("server" to "deploy.yml", "site" to "deploy-site.yml", "webapp" to "deploy-webapp.yml")

        whenn()
        val exitCodes = playbooks.keys.map { fixture.sut.run(listOf("prod", "deploy", it, "0.25.0")) }

        then()
        assertEquals(listOf(0, 0, 0), exitCodes)
        playbooks.values.forEach { file ->
            verify(exactly = 1) {
                fixture.playbooks.apply(
                    Playbook(file, variables = mapOf("version" to "0.25.0")),
                    match { "0.25.0" in it && "PRODUCTION" in it },
                )
            }
        }
    }

    @Test
    fun `should create a stack or stop the old server first only when asked`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val variables = mapOf("version" to "0.25.0", "allow_new_stacks" to "true")
        every { fixture.playbooks.apply(any(), any()) } returns 0
        every { fixture.serverReleases.requireSupported("0.25.0") } returns Unit

        whenn()
        fixture.sut.run(listOf("prod", "deploy", "server", "0.25.0", "--first", "--stop-first"))
        fixture.sut.run(listOf("prod", "deploy", "site", "0.25.0", "--first"))
        val refused = fixture.sut.run(listOf("prod", "deploy", "site", "0.25.0", "--stop-first"))

        then()
        verify(exactly = 1) {
            fixture.playbooks.apply(
                Playbook("deploy.yml", variables = variables + ("stop_first" to "true")),
                match { "stopping the old one first" in it },
            )
        }
        verify(exactly = 1) {
            fixture.playbooks.apply(Playbook("deploy-site.yml", variables = variables), any())
        }
        assertFalse(refused == 0)
    }

    @Test
    fun `should only check a deploy with --check`() = runUnitTest {
        given()
        val fixture = SutFixture()
        every { fixture.playbooks.check(any()) } returns 2
        every { fixture.serverReleases.requireSupported("0.25.0") } returns Unit

        whenn()
        val exitCodes = listOf("server", "site", "webapp").map { app ->
            fixture.sut.run(listOf("prod", "deploy", app, "0.25.0", "--check"))
        }

        then()
        assertEquals(listOf(2, 2, 2), exitCodes)
        verify(exactly = 3) { fixture.playbooks.check(match { it.variables == mapOf("version" to "0.25.0") }) }
        verify(exactly = 0) { fixture.playbooks.apply(any(), any(), any()) }
    }

    @Test
    fun `should not deploy or check a server version that needs a newer bookkme`() = runUnitTest {
        given()
        val fixture = SutFixture()
        every { fixture.serverReleases.requireSupported("0.30.0") } throws CommandRefused("needs bookkme 1.3.0")

        whenn()
        val deployed = fixture.sut.run(listOf("prod", "deploy", "server", "0.30.0"))
        val checked = fixture.sut.run(listOf("prod", "deploy", "server", "0.30.0", "--check"))

        then()
        assertEquals(listOf(1, 1), listOf(deployed, checked))
        fixture.verifyNothingRan()
    }

    @Test
    fun `should refuse a missing or malformed version`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val versions = listOf(emptyList(), listOf(""), listOf("1.0.0 stop_first=true"), listOf("../main"))

        whenn()
        val exitCodes = listOf("server", "site", "webapp").flatMap { app ->
            versions.map { fixture.sut.run(listOf("prod", "deploy", app) + it) }
        } + versions.drop(1).map { fixture.sut.run(listOf("prod", "backup", "rehearse") + it) }

        then()
        assertTrue(exitCodes.none { it == 0 })
        fixture.verifyNothingRan()
        verify(exactly = 0) { fixture.serverReleases.requireSupported(any()) }
        verify(exactly = 0) { fixture.rehearseVersion(any(), any()) }
    }

    @Test
    fun `should fetch the backups without asking, since production doesn't change`() = runUnitTest {
        given()
        val fixture = SutFixture()
        every { fixture.playbooks.run(any()) } returns 0

        whenn()
        fixture.sut.run(listOf("prod", "backup", "fetch"))

        then()
        verify(exactly = 1) { fixture.playbooks.run(Playbook("fetch-backups.yml")) }
    }

    @Test
    fun `should drill to a moment typed on the command line or in the menu`() = runUnitTest {
        given()
        val fixture = SutFixture(answers = listOf("backup drill --until '2026-11-02 14:30:00'", "backup drill"))
        every { fixture.drillBackups(any()) } returns 0

        whenn()
        fixture.sut.run(listOf("prod", "backup", "drill", "--until", "2026-11-02T14:30"))
        fixture.sut.run(listOf("prod"))

        then()
        verify(exactly = 2) { fixture.drillBackups("2026-11-02 14:30:00") }
        verify(exactly = 1) { fixture.drillBackups(null) }
    }

    @Test
    fun `should refuse a moment it can't read`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val exitCode = fixture.sut.run(listOf("prod", "backup", "drill", "--until", "yesterday"))

        then()
        assertFalse(exitCode == 0)
        assertTrue("YYYY-MM-DD HH:MM:SS" in fixture.console.errors)
        verify(exactly = 0) { fixture.drillBackups(any()) }
    }

    @Test
    fun `should rehearse either a version or a checkout`() = runUnitTest {
        given()
        val fixture = SutFixture()
        every { fixture.rehearseVersion(any(), any()) } returns 0
        every { fixture.rehearseCheckout(any(), any()) } returns 0

        whenn()
        fixture.sut.run(listOf("prod", "backup", "rehearse", "0.25.0", "--until", "2026-11-02 14:30:00"))
        fixture.sut.run(listOf("prod", "backup", "rehearse", "--checkout", "../server"))
        val both = fixture.sut.run(listOf("prod", "backup", "rehearse", "0.25.0", "--checkout", "../server"))
        val neither = fixture.sut.run(listOf("prod", "backup", "rehearse"))

        then()
        verify(exactly = 1) { fixture.rehearseVersion("0.25.0", "2026-11-02 14:30:00") }
        verify(exactly = 1) { fixture.rehearseCheckout(Path("../server"), null) }
        assertFalse(both == 0)
        assertFalse(neither == 0)
    }

    @Test
    fun `should stay in the menu after a quote that isn't closed`() = runUnitTest {
        given()
        val fixture = SutFixture(answers = listOf("backup drill --until '2026", "infra check"))
        every { fixture.playbooks.check(any()) } returns 0

        whenn()
        val exitCode = fixture.sut.run(listOf("prod"))

        then()
        assertEquals(0, exitCode)
        assertTrue(fixture.console.errors.isNotEmpty())
        verify(exactly = 1) { fixture.playbooks.check(any()) }
    }

    @Test
    fun `should refuse infrastructure commands on dev`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val exitCode = fixture.sut.run(listOf("dev", "infra", "check"))

        then()
        assertEquals(2, exitCode)
        assertEquals("infra exists only for prod", fixture.console.errors)
        fixture.verifyNothingRan()
    }

    @Test
    fun `should check the operator's access on the named or remembered server`() = runUnitTest {
        given()
        val fixture = SutFixture(isRelease = false)
        every { fixture.checkAccess(any()) } returns Unit

        whenn()
        val first = fixture.sut.run(listOf("prod", "access", "check", "--server", "203.0.113.11"))
        val second = fixture.sut.run(listOf("prod", "access", "check"))

        then()
        assertEquals(0, first)
        assertEquals(0, second)
        verify(exactly = 1) { fixture.checkAccess("203.0.113.11") }
        verify(exactly = 1) { fixture.checkAccess(null) }
    }

    @Test
    fun `should show why the server refused the operator`() = runUnitTest {
        given()
        val fixture = SutFixture()
        every { fixture.checkAccess(any()) } throws CommandRefused("refused by the server")

        whenn()
        val exitCode = fixture.sut.run(listOf("prod", "access", "check"))

        then()
        assertEquals(1, exitCode)
        assertTrue("refused by the server" in fixture.console.errors)
    }

    @Test
    fun `should refuse an unknown command`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val exitCode = fixture.sut.run(listOf("prod", "infra", "destroy"))

        then()
        assertFalse(exitCode == 0)
        assertTrue("destroy" in fixture.console.errors)
        fixture.verifyNothingRan()
    }

    @Test
    fun `should open a menu that names production and runs the same commands until it is left`() = runUnitTest {
        given()
        val fixture =
            SutFixture(answers = listOf("", "infra check --tags nginx", "infra destroy", "exit", "infra check"))
        every { fixture.playbooks.check(any()) } returns 1

        whenn()
        val exitCode = fixture.sut.run(listOf("prod"))

        then()
        assertEquals(0, exitCode)
        assertTrue("BookkMe · PRODUCTION · bookkme 1.2.3" in fixture.console.output)
        assertTrue(Regex("""Infra\s+check""").containsMatchIn(fixture.console.output))
        assertTrue("destroy" in fixture.console.errors)
        verify(exactly = 1) {
            fixture.playbooks.check(Playbook("site.yml", tags = "nginx"))
        }
    }

    @Test
    fun `should leave the menu when the input ends`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val exitCode = fixture.sut.run(listOf("prod"))

        then()
        assertEquals(0, exitCode)
        fixture.verifyNothingRan()
    }
}
