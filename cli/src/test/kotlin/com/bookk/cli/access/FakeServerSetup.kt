package com.bookk.cli.access

import com.bookk.cli.ansible.installAnsible
import com.bookk.cli.system.OperatorFolder
import com.bookk.cli.system.Place
import com.bookk.cli.system.Programs
import io.mockk.every
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import java.nio.file.Path
import java.security.MessageDigest
import kotlin.io.path.Path
import kotlin.io.path.exists
import kotlin.io.path.readBytes
import kotlin.io.path.readText
import kotlin.io.path.writeText

internal class FakeServerSetup(private val programs: Programs) {
    val place = Place(Path("/"), mapOf("SSH_AUTH_SOCK" to "/agent"))
    val commands = mutableListOf<List<String>>()
    var vaultReads = 0
        private set
    val embeddedProgram = digestOf("bookkme-operations.py")
    val embeddedProcedures = digestOf("operations.sql")

    fun runs(release: String, digest: String, procedures: String = embeddedProcedures) {
        answers("operator=anna\nlevel=operations\nrelease=$release\ndigest=$digest\nprocedures=$procedures\n")
    }

    fun answers(answer: String?) {
        every { programs.read(capture(commands), place) } returns answer
    }

    fun isInVault(operatorFolder: OperatorFolder, address: String?) {
        operatorFolder.create()
        operatorFolder.vault.writeText("the vault")
        programs.installAnsible()
        every { programs.read(listOf("bash", "scripts/database-server.sh"), any()) } answers {
            val folder = secondArg<Place>().folder
            assertEquals("the vault", folder.resolve("inventory/group_vars/all/vault.yml").readText())
            assertTrue(folder.resolve("scripts/database-server.sh").exists())
            vaultReads++
            address
        }
    }

    private fun digestOf(file: String): String {
        val content = Path.of("deployment/ansible/roles/ssh_access/files/$file").readBytes()
        return MessageDigest.getInstance("SHA-256").digest(content).toHexString()
    }
}
