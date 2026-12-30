package com.bookk.cli.ansible

import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Path
import kotlin.io.path.readText

internal class RequiredColumnsTest {

    @Test
    fun `should wait for every table the procedures have grants on`() = runUnitTest {
        given()
        val grants = GRANT.findAll(Path.of("$ROLE/files/operations.sql").readText())

        whenn()
        val granted = grants.map { "${it.groupValues[1]}.${it.groupValues[2]}" }.filterNot { OWN_SCHEMA in it }.toSet()
        val required = requiredColumns().map { it.substringBeforeLast(".") }.toSet()

        then()
        assertTrue("billing.exhausted_event" in granted)
        assertEquals(emptySet<String>(), granted - required)
    }

    @Test
    fun `should count the columns it found against the same list it looks for`() = runUnitTest {
        given()
        val defaults = Path.of("$ROLE/defaults/main.yml").readText()
        val tasks = Path.of("$ROLE/tasks/database.yml").readText()

        whenn()
        val ready = defaults.lines().single { it.startsWith("ssh_access_database_ready:") }

        then()
        assertTrue("length == ssh_access_required_columns | length" in ready)
        assertTrue("IN ('{{ ssh_access_required_columns | join(" in tasks)
    }

    private fun requiredColumns(): List<String> {
        return Path.of("$ROLE/defaults/main.yml")
            .readText()
            .substringAfter("ssh_access_required_columns:\n", missingDelimiterValue = "")
            .lines()
            .takeWhile { it.startsWith("  - ") }
            .map { it.removePrefix("  - ") }
    }

    private companion object {
        const val ROLE = "deployment/ansible/roles/ssh_access"
        const val OWN_SCHEMA = "operations."
        val GRANT = Regex("""GRANT [^;]*?\bON `?(\w+)`?\.(\w+)\s+TO""")
    }
}
