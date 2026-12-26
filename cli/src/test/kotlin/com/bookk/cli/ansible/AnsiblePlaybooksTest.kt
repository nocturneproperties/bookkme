package com.bookk.cli.ansible

import com.bookk.cli.CommandRefused
import com.bookk.cli.release.CliBuild
import com.bookk.cli.release.EmbeddedDeployment
import com.bookk.cli.system.FakeConsole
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
import java.nio.file.attribute.PosixFilePermissions
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.getPosixFilePermissions
import kotlin.io.path.readText
import kotlin.io.path.writeText

internal class AnsiblePlaybooksTest {

    private class SutFixture(
        isRelease: Boolean = true,
        environment: Map<String, String> = emptyMap(),
        answers: List<String> = emptyList(),
    ) {
        val home: Path = Files.createTempDirectory("home")
        val console = FakeConsole(answers)
        val operatorFolder = OperatorFolder(home)
        val programs = mockk<Programs>()
        val sut = AnsiblePlaybooks(
            build = CliBuild(version = "1.2.3", isRelease = isRelease),
            operatorFolder = operatorFolder,
            ansible = Ansible(EmbeddedDeployment(), programs, environment),
            programs = programs,
            console = console,
        )

        fun ansibleAnswers(vararg exitCodes: Int): List<List<String>> {
            val commands = mutableListOf<List<String>>()
            every { programs.run(any(), any()) } answers {
                commands += firstArg<List<String>>()
                exitCodes[commands.lastIndex]
            }
            return commands
        }

        fun saveVault() {
            operatorFolder.vault.parent.createDirectories()
            operatorFolder.vault.writeText("the operator's vault")
        }

        fun verifyNothingRan() {
            verify(exactly = 0) { programs.run(any(), any()) }
        }
    }

    @Test
    fun `should run the embedded playbook with the operator's vault`() = runUnitTest {
        given()
        val fixture = SutFixture()
        var vault: String? = null
        var command: List<String>? = null
        with(fixture) {
            programs.installAnsible()
            saveVault()
            every { programs.run(any(), any()) } answers {
                command = firstArg()
                val folder = secondArg<Place>().folder
                assertTrue(folder.resolve("playbooks/site.yml").exists())
                vault = folder.resolve("inventory/group_vars/all/vault.yml").readText()
                3
            }
        }

        whenn()
        val exitCode = fixture.sut.check(Playbook("site.yml", tags = "nginx"))

        then()
        assertEquals(3, exitCode)
        assertEquals("the operator's vault", vault)
        assertEquals(
            listOf("ansible-playbook", "playbooks/site.yml", "--check", "--diff", "--tags", "nginx"),
            command,
        )
        assertTrue(fixture.operatorFolder.vault.exists())
    }

    @Test
    fun `should pass on the release but no Ansible setting of the machine except the vault password`() = runUnitTest {
        given()
        val fixture = SutFixture(
            environment = mapOf(
                "PATH" to "/bin",
                "ANSIBLE_CONFIG" to "/home/operator/ansible.cfg",
                "ANSIBLE_INVENTORY" to "/home/operator/hosts",
                "ANSIBLE_VAULT_PASSWORD" to "password",
                "BOOKKME_RELEASE" to "9.9.9",
            ),
        )
        var passed: Map<String, String> = emptyMap()
        var folder: Path? = null
        with(fixture) {
            programs.installAnsible()
            saveVault()
            every { programs.run(any(), any()) } answers {
                val place = secondArg<Place>()
                folder = place.folder
                passed = place.environment
                0
            }
        }

        whenn()
        fixture.sut.check(Playbook("site.yml"))

        then()
        val expected = mapOf(
            "PATH" to "/bin",
            "ANSIBLE_VAULT_PASSWORD" to "password",
            "ANSIBLE_CONFIG" to "$folder/ansible.cfg",
            "BOOKKME_RELEASE" to "1.2.3",
        )
        assertEquals(expected, passed)
    }

    @Test
    fun `should only run in check mode from a checkout`() = runUnitTest {
        given()
        val fixture = SutFixture(isRelease = false, answers = listOf("y", "y"))
        fixture.programs.installAnsible()
        fixture.saveVault()

        whenn()
        val run = runCatching { fixture.sut.run(Playbook("site.yml")) }
        val applied = runCatching { fixture.sut.apply(Playbook("site.yml"), QUESTION) }

        then()
        assertTrue(run.exceptionOrNull() is CommandRefused)
        assertTrue(applied.exceptionOrNull() is CommandRefused)
        assertEquals(emptyList<String>(), fixture.console.questions)
        fixture.verifyNothingRan()
    }

    @Test
    fun `should run a playbook with its variables`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.programs.installAnsible()
        fixture.saveVault()
        val commands = fixture.ansibleAnswers(0)
        val playbook = Playbook("deploy.yml", variables = mapOf("version" to "1.2.3", "stop_first" to "true"))

        whenn()
        fixture.sut.run(playbook)

        then()
        val variables = listOf("--extra-vars", "version=1.2.3", "--extra-vars", "stop_first=true")
        assertEquals(listOf(listOf("ansible-playbook", "playbooks/deploy.yml") + variables), commands)
    }

    @Test
    fun `should show what would change before asking and then apply the same`() = runUnitTest {
        given()
        val fixture = SutFixture(answers = listOf("y"))
        fixture.programs.installAnsible()
        fixture.saveVault()
        val commands = fixture.ansibleAnswers(0, 4)

        whenn()
        val exitCode = fixture.sut.apply(Playbook("site.yml", tags = "nginx"), QUESTION)

        then()
        val applied = listOf("ansible-playbook", "playbooks/site.yml", "--tags", "nginx")
        val checked = listOf("ansible-playbook", "playbooks/site.yml", "--check", "--diff", "--tags", "nginx")
        assertEquals(listOf(checked, applied), commands)
        assertEquals("$QUESTION [y/N] ", fixture.console.questions.single())
        assertEquals(4, exitCode)
    }

    @Test
    fun `should change nothing without a confirmation`() = runUnitTest {
        given()
        val fixture = SutFixture(answers = listOf(""))
        fixture.programs.installAnsible()
        fixture.saveVault()
        val commands = fixture.ansibleAnswers(0)

        whenn()
        val result = runCatching { fixture.sut.apply(Playbook("site.yml"), QUESTION) }

        then()
        assertTrue(result.exceptionOrNull() is CommandRefused)
        assertTrue("--check" in commands.single())
    }

    @Test
    fun `should neither ask nor change anything when the check fails`() = runUnitTest {
        given()
        val fixture = SutFixture(answers = listOf("y"))
        fixture.programs.installAnsible()
        fixture.saveVault()
        val commands = fixture.ansibleAnswers(2)

        whenn()
        val exitCode = fixture.sut.apply(Playbook("site.yml"), QUESTION)

        then()
        assertEquals(2, exitCode)
        assertTrue("--check" in commands.single())
        assertEquals(emptyList<String>(), fixture.console.questions)
        assertTrue("nothing was changed" in fixture.console.errors)
    }

    @Test
    fun `should ask without a check first when there is no preview`() = runUnitTest {
        given()
        val fixture = SutFixture(answers = listOf("y"))
        fixture.programs.installAnsible()
        fixture.saveVault()
        val commands = fixture.ansibleAnswers(0)

        whenn()
        fixture.sut.apply(Playbook("site.yml"), QUESTION, hasPreview = false)

        then()
        assertEquals(listOf(listOf("ansible-playbook", "playbooks/site.yml")), commands)
        assertEquals("$QUESTION [y/N] ", fixture.console.questions.single())
    }

    @Test
    fun `should keep the fetched backups and VPN configs after the run`() = runUnitTest {
        given()
        val fixture = SutFixture()
        with(fixture) {
            programs.installAnsible()
            saveVault()
            every { programs.run(any(), any()) } answers {
                val folder = secondArg<Place>().folder
                folder.resolve("backups/dump").writeText("a dump")
                folder.resolve("vpn-clients/admin-2.conf").writeText("a config")
                0
            }
        }

        whenn()
        repeat(2) { fixture.sut.run(Playbook("fetch-backups.yml")) }

        then()
        val operator = fixture.home.resolve(".bookkme")
        assertEquals("a dump", operator.resolve("backups/dump").readText())
        assertEquals("a config", operator.resolve("vpn-clients/admin-2.conf").readText())
        listOf("backups", "vpn-clients").forEach { folder ->
            val permissions = PosixFilePermissions.toString(operator.resolve(folder).getPosixFilePermissions())
            assertEquals("rwx------", permissions)
        }
    }

    @Test
    fun `should say what to install when Ansible is missing`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.saveVault()
        every { fixture.programs.read(any()) } returns null

        whenn()
        val result = runCatching { fixture.sut.check(Playbook("site.yml")) }

        then()
        assertTrue("brew install ansible" in requireNotNull(result.exceptionOrNull()?.message))
        fixture.verifyNothingRan()
    }

    @Test
    fun `should refuse an Ansible that is too old`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.programs.installAnsible(version = "2.9.27")
        fixture.saveVault()

        whenn()
        val result = runCatching { fixture.sut.check(Playbook("site.yml")) }

        then()
        val message = requireNotNull(result.exceptionOrNull()?.message)
        assertTrue("2.9.27" in message)
        assertTrue("2.21" in message)
        fixture.verifyNothingRan()
    }

    @Test
    fun `should name the missing Ansible collections`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.programs.installAnsible(collections = Ansible.COLLECTIONS - "community.docker")
        fixture.saveVault()

        whenn()
        val result = runCatching { fixture.sut.check(Playbook("site.yml")) }

        then()
        val message = requireNotNull(result.exceptionOrNull()?.message)
        assertTrue("community.docker" in message)
        assertFalse("ansible.posix" in message)
        fixture.verifyNothingRan()
    }

    @Test
    fun `should say where the vault belongs when it is missing`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.programs.installAnsible()

        whenn()
        val result = runCatching { fixture.sut.check(Playbook("site.yml")) }

        then()
        val message = requireNotNull(result.exceptionOrNull()?.message)
        assertTrue("${fixture.home}/.bookkme/vault.yml" in message)
        assertTrue("bookkme prod vault create" in message)
        fixture.verifyNothingRan()
    }

    private companion object {
        const val QUESTION = "Apply this to PRODUCTION?"
    }
}
