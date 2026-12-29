package com.bookk.core.data.eventstreaming.impl

import com.bookk.core.domain.entity.Error
import com.bookk.core.test.CapturedLog
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import io.ktor.util.logging.KtorSimpleLogger
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.sql.SQLException
import kotlin.uuid.Uuid

internal class DeliveryLoggingTest {

    private class SutFixture {
        val loggerName = "DeliveryLoggingTest-${Uuid.random()}"
        val sut = KtorSimpleLogger(loggerName)
    }

    @Test
    fun `should name every cause of a failure without its message`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val event = PersonalTestEvent(Uuid.random(), name = "Maria Kovalenko", topic = "delivery.log.causes")
        val failure = Error.UnknownError(SQLException("Duplicate entry '${event.name}'"))

        whenn()
        val lines = CapturedLog(fixture.loggerName).use { log ->
            fixture.sut.logFailed(event, "user_group", failure)
            log.linesVisibleInProduction(containing = event.topic)
        }

        then()
        val expected = "Error while processing event for topic: ${event.topic}, " +
            "idempotencyKey: ${event.idempotencyKey}, consumer group: user_group. " +
            "Error: com.bookk.core.domain.entity.Error\$UnknownError, caused by java.sql.SQLException"
        assertEquals(listOf(expected), lines)
    }
}
