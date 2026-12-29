package library.outbox

import com.bookk.core.domain.datasource.transaction.mockedTransactionManager
import com.bookk.core.test.CapturedLog
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import library.outbox.datasource.OutboxEventDataSource
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import kotlin.time.Clock
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

internal class OutboxMonitorTest {

    private class SutFixture(testScope: TestScope) {
        val outboxEventDataSource = mockk<OutboxEventDataSource>()
        private val meterRegistry = SimpleMeterRegistry()
        val sut = OutboxMonitor(
            outboxEventDataSource = outboxEventDataSource,
            transactionManager = mockedTransactionManager(),
            meterRegistry = meterRegistry,
            serviceName = "user",
            interval = 30.seconds,
            clock = VirtualClock(testScope),
        )

        fun age(): Double? {
            return meterRegistry
                .find(OutboxMonitor.OLDEST_EVENT_AGE_METRIC)
                .tag("service", "user")
                .gauge()
                ?.value()
        }
    }

    private class VirtualClock(private val testScope: TestScope) : Clock {
        override fun now(): Instant {
            return START + testScope.currentTime.milliseconds
        }
    }

    @Test
    fun `should tell how long the oldest event has waited and nothing once it is gone`() = runUnitTest {
        given()
        val fixture = SutFixture(this)
        coEvery { fixture.outboxEventDataSource.getOldestCreatedAt() } returnsMany listOf(START - 5.minutes, null)

        whenn()
        fixture.sut.start(backgroundScope)
        runCurrent()
        val whileWaiting = fixture.age()
        advanceTimeBy(30.seconds)
        runCurrent()

        then()
        assertEquals(300.0, whileWaiting)
        assertEquals(0.0, fixture.age())
    }

    @Test
    fun `should not log what a failing database says`() = runUnitTest {
        given()
        val fixture = SutFixture(this)
        coEvery { fixture.outboxEventDataSource.getOldestCreatedAt() } throws IllegalStateException("database down")

        whenn()
        val logged = CapturedLog("OutboxMonitor").use { log ->
            fixture.sut.start(backgroundScope)
            runCurrent()
            log.linesVisibleInProduction("Failed to read the oldest outbox event")
        }

        then()
        assertEquals(1, logged.size)
        assertFalse("database down" in logged.single()) { logged.single() }
    }

    @Test
    fun `should keep counting while the database can't be read and read it again later`() = runUnitTest {
        given()
        val fixture = SutFixture(this)
        coEvery { fixture.outboxEventDataSource.getOldestCreatedAt() } returns START andThenThrows
            IllegalStateException("database down") andThen null

        whenn()
        fixture.sut.start(backgroundScope)
        advanceTimeBy(45.seconds)
        val whileDown = fixture.age()
        advanceTimeBy(30.seconds)

        then()
        assertEquals(45.0, whileDown)
        assertEquals(0.0, fixture.age())
    }

    private companion object {
        val START = Instant.parse("2026-12-29T12:00:00Z")
    }
}
