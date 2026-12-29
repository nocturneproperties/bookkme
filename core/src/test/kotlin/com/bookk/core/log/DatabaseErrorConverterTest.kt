package com.bookk.core.log

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.LoggerContext
import ch.qos.logback.classic.PatternLayout
import ch.qos.logback.classic.spi.LoggingEvent
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.sql.SQLException
import java.sql.SQLIntegrityConstraintViolationException

internal class DatabaseErrorConverterTest {

    private class SutFixture {
        private val context = LoggerContext()
        private val logger: Logger = context.getLogger("test")
        private val layout = PatternLayout().also {
            it.context = context
            it.instanceConverterMap["safeEx"] = java.util.function.Supplier { DatabaseErrorConverter() }
            it.pattern = "%msg%n%safeEx"
            it.start()
        }

        fun textOf(error: Throwable): String {
            return layout.doLayout(LoggingEvent("test", logger, Level.ERROR, "Failed", error, null))
        }
    }

    @Test
    fun `should leave out what a database error says, also in the errors wrapped around it`() = runUnitTest {
        given()
        val refusal = SQLIntegrityConstraintViolationException("Duplicate entry 'anna@example.com'", "23000", 1062)
        val error = IllegalStateException("Cannot save anna", RuntimeException(refusal))

        whenn()
        val text = SutFixture().textOf(error)

        then()
        assertFalse("anna" in text) { text }
        assertTrue("java.lang.IllegalStateException: <left out, a database error>" in text) { text }
        assertTrue("SQLIntegrityConstraintViolationException: <left out, a database error>" in text) { text }
        assertTrue("DatabaseErrorConverterTest" in text) { text }
    }

    @Test
    fun `should leave out a suppressed database error`() = runUnitTest {
        given()
        val refusal = SQLIntegrityConstraintViolationException("Duplicate entry 'anna@example.com'", "23000", 1062)
        val error = IllegalStateException("The job failed").apply { addSuppressed(refusal) }

        whenn()
        val text = SutFixture().textOf(error)

        then()
        assertFalse("anna" in text) { text }
        assertTrue("SQLIntegrityConstraintViolationException" in text) { text }
    }

    @Test
    fun `should leave out what the errors underneath a database error say`() = runUnitTest {
        given()
        val driverError = IllegalArgumentException("Cannot convert 'anna@example.com'").apply {
            addSuppressed(IllegalStateException("Closing after anna@example.com"))
        }
        val error = IllegalStateException("Cannot save", SQLException("Refused", driverError))

        whenn()
        val text = SutFixture().textOf(error)

        then()
        assertFalse("anna" in text) { text }
        assertTrue("Caused by: java.lang.IllegalArgumentException: <left out, a database error>" in text) { text }
    }

    @Test
    fun `should keep the message of every other error`() = runUnitTest {
        given()
        val error = IllegalStateException("The key is missing", RuntimeException("No file"))

        whenn()
        val text = SutFixture().textOf(error)

        then()
        assertTrue("java.lang.IllegalStateException: The key is missing" in text) { text }
        assertTrue("Caused by: java.lang.RuntimeException: No file" in text) { text }
    }

    @Test
    fun `should add nothing to a line without an error`() = runUnitTest {
        given()
        val context = LoggerContext()
        val converter = DatabaseErrorConverter().apply {
            this.context = context
            start()
        }

        whenn()
        val text = converter.convert(LoggingEvent("test", context.getLogger("test"), Level.INFO, "Done", null, null))

        then()
        assertEquals("", text)
    }
}
