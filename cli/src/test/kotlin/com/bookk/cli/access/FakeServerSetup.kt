package com.bookk.cli.access

import com.bookk.cli.system.Place
import com.bookk.cli.system.Programs
import io.mockk.every
import java.nio.file.Path
import java.security.MessageDigest
import kotlin.io.path.Path
import kotlin.io.path.readBytes

internal class FakeServerSetup(private val programs: Programs) {
    val place = Place(Path("/"), mapOf("SSH_AUTH_SOCK" to "/agent"))
    val commands = mutableListOf<List<String>>()
    val embeddedProgram = digestOf("bookkme-operations.py")
    val embeddedProcedures = digestOf("operations.sql")

    fun runs(release: String, digest: String, procedures: String = embeddedProcedures) {
        answers("operator=anna\nlevel=operations\nrelease=$release\ndigest=$digest\nprocedures=$procedures\n")
    }

    fun answers(answer: String?) {
        every { programs.read(capture(commands), place) } returns answer
    }

    private fun digestOf(file: String): String {
        val content = Path.of("../deployment/ansible/roles/ssh_access/files/$file").readBytes()
        return MessageDigest.getInstance("SHA-256").digest(content).toHexString()
    }
}
