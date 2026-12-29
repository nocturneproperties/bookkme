package com.bookk.core.data.eventstreaming.impl

import com.bookk.core.data.eventstreaming.DltEvent
import com.bookk.core.data.eventstreaming.ExhaustedEvent
import com.bookk.core.data.eventstreaming.Publication
import com.bookk.core.data.eventstreaming.StandardEventConsumer
import com.bookk.core.domain.datasource.transaction.TransactionIsolation
import com.bookk.core.domain.datasource.transaction.mockedTransactionManager
import com.bookk.core.test.CapturedLog
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.spyk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

internal class ExhaustedEventReplayerImplTest {

    private class SutFixture(batchSize: Int = ExhaustedEventReplayerImpl.DEFAULT_BATCH_SIZE) {
        val transactionManager = mockedTransactionManager()
        val exhaustedEventDataSource = spyk(InMemoryExhaustedEventDataSource(transactionManager))
        val consumer = mockk<StandardEventConsumer>().apply { coEvery { replay(any()) } returns Publication.Settled }
        val meterRegistry = SimpleMeterRegistry()
        val sut = ExhaustedEventReplayerImpl(
            consumer = consumer,
            exhaustedEventDataSource = exhaustedEventDataSource,
            transactionManager = transactionManager,
            meterRegistry = meterRegistry,
            consumerGroup = GROUP,
            interval = INTERVAL,
            batchSize = batchSize,
            clock = FixedClock,
        )

        fun parkedGauge(topic: String): Double? = meterRegistry.find(ExhaustedEventReplayerImpl.PARKED_EVENTS_METRIC)
            .tags("consumer_group", GROUP, "topic", topic)
            .gauge()
            ?.value()
    }

    private fun dltEvent(originalTopic: String = TOPIC): DltEvent {
        return DltEvent.stub(originalTopic = originalTopic)
    }

    private fun publicationSettledBy(handling: Deferred<Unit>): Publication {
        return object : Publication {
            override val isFinished: Boolean get() = handling.isCompleted

            override suspend fun awaitSettled(): Boolean {
                handling.await()
                return true
            }
        }
    }

    private fun TestScope.nextTick() {
        advanceTimeBy(INTERVAL + LONGER_THAN_SETTLE_WAIT)
        runCurrent()
    }

    @Test
    fun `should replay every event parked before it started`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val first = fixture.exhaustedEventDataSource.park(dltEvent())
        val second = fixture.exhaustedEventDataSource.park(dltEvent(originalTopic = OTHER_TOPIC))

        whenn()
        fixture.sut.start(backgroundScope)
        runCurrent()

        then()
        coVerify(exactly = 1) { fixture.consumer.replay(first) }
        coVerify(exactly = 1) { fixture.consumer.replay(second) }
        assertTrue(fixture.exhaustedEventDataSource.parked().isEmpty())
    }

    @Test
    fun `should not log what a failing database says`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val failure = IllegalStateException("database down")
        with(fixture.exhaustedEventDataSource) {
            coEvery { requestReplayOfGivenUp() } throws failure
            coEvery { deleteParkedBefore(any()) } throws failure
            coEvery { takeDue(any(), any(), any()) } throws failure
            coEvery { countGivenUpByOriginalTopic() } throws failure
        }

        whenn()
        val logged = CapturedLog("ExhaustedEventReplayer").use { log ->
            fixture.sut.start(backgroundScope)
            runCurrent()
            log.linesVisibleInProduction("Failed to")
        }

        then()
        assertEquals(4, logged.size) { logged.joinToString("\n") }
        assertTrue(logged.all { "java.lang.IllegalStateException" in it && "database down" !in it }) {
            logged.joinToString("\n")
        }
    }

    @Test
    fun `should not replay an event parked after it started until a replay is requested`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.sut.start(backgroundScope)
        runCurrent()

        whenn()
        val parked = fixture.exhaustedEventDataSource.park(dltEvent())
        nextTick()
        nextTick()

        then()
        coVerify(exactly = 0) { fixture.consumer.replay(any()) }
        assertEquals(listOf(parked), fixture.exhaustedEventDataSource.parked())
        coVerify(exactly = 1) { fixture.exhaustedEventDataSource.requestReplayOfGivenUp() }
    }

    @Test
    fun `should replay an event whose replay was requested by hand on the next tick`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.sut.start(backgroundScope)
        runCurrent()
        val requested = fixture.exhaustedEventDataSource.park(dltEvent(), replayRequested = true)

        whenn()
        nextTick()

        then()
        coVerify(exactly = 1) { fixture.consumer.replay(requested) }
        assertTrue(fixture.exhaustedEventDataSource.parked().isEmpty())
    }

    @Test
    fun `should replay an event once its next attempt is due and not before`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val due = fixture.exhaustedEventDataSource.park(dltEvent(), nextAttemptAt = NOW)
        val waiting = fixture.exhaustedEventDataSource.park(dltEvent(), nextAttemptAt = NOW + 1.minutes)

        whenn()
        fixture.sut.start(backgroundScope)
        runCurrent()

        then()
        coVerify(exactly = 1) { fixture.consumer.replay(due) }
        assertEquals(listOf(waiting), fixture.exhaustedEventDataSource.parked())
        assertNull(fixture.parkedGauge(TOPIC))
    }

    @Test
    fun `should keep an event the consumer cannot replay and stop requesting it`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val unreplayable = fixture.exhaustedEventDataSource.park(dltEvent())
        coEvery { fixture.consumer.replay(unreplayable) } returns null

        whenn()
        fixture.sut.start(backgroundScope)
        runCurrent()
        nextTick()

        then()
        coVerify(exactly = 1) { fixture.consumer.replay(unreplayable) }
        assertEquals(listOf(unreplayable), fixture.exhaustedEventDataSource.parked())
        assertTrue(fixture.exhaustedEventDataSource.replayRequested().isEmpty())
    }

    @Test
    fun `should replay every requested event in batches within one tick`() = runUnitTest {
        given()
        val fixture = SutFixture(batchSize = 2)
        repeat(5) { fixture.exhaustedEventDataSource.park(dltEvent()) }

        whenn()
        fixture.sut.start(backgroundScope)
        runCurrent()

        then()
        coVerify(exactly = 5) { fixture.consumer.replay(any()) }
        assertTrue(fixture.exhaustedEventDataSource.parked().isEmpty())
    }

    @Test
    fun `should wait for the events of a batch at the same time and start them in order`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val started = mutableListOf<ExhaustedEvent>()
        coEvery { fixture.consumer.replay(capture(started)) } answers {
            publicationSettledBy(async { delay(1.seconds) })
        }
        val parked = List(10) { fixture.exhaustedEventDataSource.park(dltEvent()) }

        whenn()
        fixture.sut.start(backgroundScope)
        advanceTimeBy(1.seconds)
        runCurrent()

        then()
        assertEquals(parked, started)
        assertTrue(fixture.exhaustedEventDataSource.parked().isEmpty())
    }

    @Test
    fun `should replay an event only once while it is still being handled on later ticks`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val slow = fixture.exhaustedEventDataSource.park(dltEvent())
        val handling = CompletableDeferred<Unit>()
        coEvery { fixture.consumer.replay(slow) } answers { publicationSettledBy(handling) }

        whenn()
        fixture.sut.start(backgroundScope)
        repeat(5) { nextTick() }
        val parkedWhileHandled = fixture.exhaustedEventDataSource.parked()
        handling.complete(Unit)
        repeat(2) { nextTick() }

        then()
        assertEquals(listOf(slow), parkedWhileHandled)
        coVerify(exactly = 1) { fixture.consumer.replay(slow) }
        assertTrue(fixture.exhaustedEventDataSource.parked().isEmpty())
    }

    @Test
    fun `should keep an event due when it could be neither handled nor parked`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val stuck = fixture.exhaustedEventDataSource.park(dltEvent(), nextAttemptAt = NOW)
        val healthy = fixture.exhaustedEventDataSource.park(dltEvent(originalTopic = OTHER_TOPIC), nextAttemptAt = NOW)
        coEvery { fixture.consumer.replay(stuck) } returns Publication.Undelivered

        whenn()
        fixture.sut.start(backgroundScope)
        runCurrent()
        val parkedAfterFirstTick = fixture.exhaustedEventDataSource.parked()
        nextTick()

        then()
        assertEquals(listOf(stuck), parkedAfterFirstTick)
        coVerify(exactly = 2) { fixture.consumer.replay(stuck) }
        coVerify(exactly = 1) { fixture.consumer.replay(healthy) }
        assertEquals(listOf<Instant?>(NOW), fixture.exhaustedEventDataSource.nextAttemptsAt(TOPIC))
    }

    @Test
    fun `should wait for the next tick when a full batch could not be replayed`() = runUnitTest {
        given()
        val fixture = SutFixture(batchSize = 2)
        repeat(2) { fixture.exhaustedEventDataSource.park(dltEvent()) }
        coEvery { fixture.consumer.replay(any()) } throws RuntimeException("broker down")

        whenn()
        fixture.sut.start(backgroundScope)
        runCurrent()

        then()
        coVerify(exactly = 2) { fixture.consumer.replay(any()) }
        assertEquals(2, fixture.exhaustedEventDataSource.replayRequested().size)
    }

    @Test
    fun `should keep requested events and retry them on the next tick when replaying fails`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val parked = fixture.exhaustedEventDataSource.park(dltEvent())
        coEvery { fixture.consumer.replay(parked) } throws RuntimeException("broker down") andThen Publication.Settled

        whenn()
        fixture.sut.start(backgroundScope)
        runCurrent()

        then()
        assertEquals(listOf(parked), fixture.exhaustedEventDataSource.replayRequested())
        nextTick()
        assertTrue(fixture.exhaustedEventDataSource.parked().isEmpty())
    }

    @Test
    fun `should request a replay of parked events again on the next tick when the request fails`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val parked = fixture.exhaustedEventDataSource.park(dltEvent())
        coEvery {
            fixture.exhaustedEventDataSource.requestReplayOfGivenUp()
        } throws RuntimeException("database down") andThenAnswer
            { callOriginal() }

        whenn()
        fixture.sut.start(backgroundScope)
        runCurrent()

        then()
        assertEquals(listOf(parked), fixture.exhaustedEventDataSource.parked())
        nextTick()
        coVerify(exactly = 1) { fixture.consumer.replay(parked) }
        assertTrue(fixture.exhaustedEventDataSource.parked().isEmpty())
    }

    @Test
    fun `should replay in a read committed transaction`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.exhaustedEventDataSource.park(dltEvent())

        whenn()
        fixture.sut.start(backgroundScope)
        runCurrent()

        then()
        coVerify { fixture.transactionManager.transaction<Any>(TransactionIsolation.READ_COMMITTED, any()) }
    }

    @Test
    fun `should export the number of parked events per topic`() = runUnitTest {
        given()
        val fixture = SutFixture()
        coEvery { fixture.consumer.replay(any()) } returns null
        repeat(2) { fixture.exhaustedEventDataSource.park(dltEvent()) }
        fixture.exhaustedEventDataSource.park(dltEvent(originalTopic = OTHER_TOPIC))

        whenn()
        fixture.sut.start(backgroundScope)
        runCurrent()

        then()
        assertEquals(2.0, fixture.parkedGauge(TOPIC))
        assertEquals(1.0, fixture.parkedGauge(OTHER_TOPIC))
    }

    @Test
    fun `should stop exporting a topic once its parked events are replayed`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.sut.start(backgroundScope)
        runCurrent()
        fixture.exhaustedEventDataSource.park(dltEvent())
        nextTick()
        assertEquals(1.0, fixture.parkedGauge(TOPIC))
        fixture.transactionManager.transaction { fixture.exhaustedEventDataSource.requestReplayOfGivenUp() }

        whenn()
        nextTick()

        then()
        assertNull(fixture.parkedGauge(TOPIC))
    }

    @Test
    fun `should delete events parked longer than the retention period`() = runUnitTest {
        given()
        val fixture = SutFixture()
        coEvery { fixture.consumer.replay(any()) } returns null
        val expired = fixture.exhaustedEventDataSource.park(
            dltEvent(),
            parkedAt =
            NOW - ExhaustedEventReplayerImpl.DEFAULT_RETENTION - 1.minutes,
        )
        val kept = fixture.exhaustedEventDataSource.park(
            dltEvent(originalTopic = OTHER_TOPIC),
            parkedAt =
            NOW - ExhaustedEventReplayerImpl.DEFAULT_RETENTION + 1.minutes,
        )

        whenn()
        fixture.sut.start(backgroundScope)
        runCurrent()

        then()
        assertEquals(listOf(kept), fixture.exhaustedEventDataSource.parked())
        assertTrue(expired !in fixture.exhaustedEventDataSource.parked())
    }

    @Test
    fun `should keep parked events for 30 days`() = runUnitTest {
        given()
        val expected = 30.days

        whenn()
        val retention = ExhaustedEventReplayerImpl.DEFAULT_RETENTION

        then()
        assertEquals(expected, retention)
    }

    private object FixedClock : Clock {
        override fun now(): Instant = NOW
    }

    private companion object {
        const val TOPIC = "replayer.topic"
        const val OTHER_TOPIC = "replayer.other"
        const val GROUP = "appointments_group"
        val INTERVAL = 1.minutes
        val LONGER_THAN_SETTLE_WAIT = 15.seconds
        val NOW: Instant = Instant.parse("2026-11-02T12:00:00Z")
    }
}
