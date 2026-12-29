package com.bookk.core

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.LoggerContext
import ch.qos.logback.classic.joran.JoranConfigurator
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.classic.spi.LoggingEvent
import ch.qos.logback.core.ConsoleAppender
import ch.qos.logback.core.read.ListAppender
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.core.trace.Trace
import kotlinx.coroutines.withContext
import org.slf4j.MDC
import java.sql.SQLException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

internal class LogbackConfigurationTest {

    private class SutFixture {
        val context = LoggerContext()
        val rootLogger: Logger get() = context.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME)
        val relyingPartyLogger: Logger get() = context.getLogger("com.yubico.webauthn.RelyingParty")
        val logged = ListAppender<ILoggingEvent>()

        fun captureLogs() {
            logged.context = context
            logged.start()
            rootLogger.addAppender(logged)
        }

        fun printed(error: Throwable): String {
            val appender = rootLogger.getAppender("STDOUT") as ConsoleAppender<ILoggingEvent>
            val event = LoggingEvent("test", rootLogger, Level.ERROR, "Failed", error, null)
            return appender.encoder.encode(event).decodeToString()
        }

        fun configure() {
            context.mdcAdapter = MDC.getMDCAdapter()
            val configurator = JoranConfigurator()
            configurator.context = context
            configurator.doConfigure(requireNotNull(javaClass.getResource("/logback.xml")))
        }
    }

    @Test
    fun `should log at info when no level is configured`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        fixture.configure()

        then()
        assertEquals(Level.INFO, fixture.rootLogger.level)
    }

    @Test
    fun `should log at the configured level`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.context.putProperty("APPLICATION_LOG_LEVEL", "debug")

        whenn()
        fixture.configure()

        then()
        assertEquals(Level.DEBUG, fixture.rootLogger.level)
    }

    @Test
    fun `should keep apache http client wire and header logs out of debug output`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.context.putProperty("APPLICATION_LOG_LEVEL", "debug")

        whenn()
        fixture.configure()

        then()
        assertFalse(fixture.context.getLogger("org.apache.hc.client5.http.headers").isDebugEnabled)
        assertFalse(fixture.context.getLogger("org.apache.hc.client5.http.wire").isDebugEnabled)
        assertFalse(fixture.context.getLogger("org.apache.hc.core5.http2.frame").isInfoEnabled)
    }

    @Test
    fun `should drop the relying party warning about non-url origins`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.configure()
        fixture.captureLogs()

        whenn()
        fixture.relyingPartyLogger.warn(
            "Allowed origin is not a valid URL, it will match only by exact string equality: {}",
            "android:apk-key-hash:l63z2UoYmCmoJ2V8Z9CfAxPkbhd7IjZvUrihusXdt10",
        )

        then()
        assertTrue(fixture.logged.list.isEmpty())
    }

    @Test
    fun `should keep other relying party warnings`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.configure()
        fixture.captureLogs()

        whenn()
        fixture.relyingPartyLogger.warn("Unknown algorithm: {}. Please file a bug report.", -7)

        then()
        assertEquals(1, fixture.logged.list.size)
    }

    @Test
    fun `should print the trace of the coroutine and nothing a database error says`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.configure()
        val trace = Trace.start("request:1")

        whenn()
        val traced = withContext(trace) { fixture.printed(SQLException("Duplicate entry 'anna@example.com'")) }
        val untraced = fixture.printed(IllegalStateException("No file"))

        then()
        assertTrue("[trace=$trace]: Failed" in traced, traced)
        assertFalse("anna" in traced, traced)
        assertTrue("[trace=-]: Failed" in untraced, untraced)
        assertTrue("java.lang.IllegalStateException: No file" in untraced, untraced)
    }
}
