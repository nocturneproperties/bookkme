package com.bookk.cli.ansible

import com.bookk.cli.CommandRefused
import com.bookk.cli.release.CliBuild
import com.bookk.cli.release.EmbeddedDeployment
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
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText

internal class AnsiblePlaybooksTest {

    private class SutFixture(isRelease: Boolean = true, environment: Map<String, String> = emptyMap()) {
        val home: Path = Files.createTempDirectory("home")
        val operatorFolder = OperatorFolder(home)
        val programs = mockk<Programs>()
        val sut = AnsiblePlaybooks(
            build = CliBuild(version = "1.2.3", isRelease = isRelease),
            operatorFolder = operatorFolder,
            ansible = Ansible(EmbeddedDeployment(), programs, environment),
            programs = programs,
        )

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
        val exitCode = fixture.sut.run(PlaybookRun(playbook = "site.yml", isCheck = true, tags = "nginx"))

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
    fun `should ignore every Ansible setting of the machine except the vault password`() = runUnitTest {
        given()
        val fixture = SutFixture(
            environment = mapOf(
                "PATH" to "/bin",
                "ANSIBLE_CONFIG" to "/home/operator/ansible.cfg",
                "ANSIBLE_INVENTORY" to "/home/operator/hosts",
                "ANSIBLE_VAULT_PASSWORD" to "password",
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
        fixture.sut.run(PlaybookRun(playbook = "site.yml", isCheck = true, tags = null))

        then()
        val expected = mapOf(
            "PATH" to "/bin",
            "ANSIBLE_VAULT_PASSWORD" to "password",
            "ANSIBLE_CONFIG" to "$folder/ansible.cfg",
        )
        assertEquals(expected, passed)
    }

    @Test
    fun `should only run in check mode from a checkout`() = runUnitTest {
        given()
        val fixture = SutFixture(isRelease = false)
        fixture.programs.installAnsible()
        fixture.saveVault()

        whenn()
        val result = runCatching {
            fixture.sut.run(PlaybookRun(playbook = "site.yml", isCheck = false, tags = null))
        }

        then()
        assertTrue(result.exceptionOrNull() is CommandRefused)
        fixture.verifyNothingRan()
    }

    @Test
    fun `should run outside check mode from a release`() = runUnitTest {
        given()
        val fixture = SutFixture()
        with(fixture) {
            programs.installAnsible()
            saveVault()
            every { programs.run(any(), any()) } returns 0
        }

        whenn()
        fixture.sut.run(PlaybookRun(playbook = "site.yml", isCheck = false, tags = null))

        then()
        verify(exactly = 1) { fixture.programs.run(listOf("ansible-playbook", "playbooks/site.yml"), any()) }
    }

    @Test
    fun `should say what to install when Ansible is missing`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.saveVault()
        every { fixture.programs.read(any()) } returns null

        whenn()
        val result = runCatching { fixture.sut.run(PlaybookRun("site.yml", isCheck = true, tags = null)) }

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
        val result = runCatching { fixture.sut.run(PlaybookRun("site.yml", isCheck = true, tags = null)) }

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
        val result = runCatching { fixture.sut.run(PlaybookRun("site.yml", isCheck = true, tags = null)) }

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
        val result = runCatching { fixture.sut.run(PlaybookRun("site.yml", isCheck = true, tags = null)) }

        then()
        val message = requireNotNull(result.exceptionOrNull()?.message)
        assertTrue("${fixture.home}/.bookkme/vault.yml" in message)
        assertTrue("bookkme prod vault create" in message)
        fixture.verifyNothingRan()
    }
}
