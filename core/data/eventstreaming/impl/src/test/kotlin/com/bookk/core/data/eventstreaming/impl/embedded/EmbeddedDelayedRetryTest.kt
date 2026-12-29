package com.bookk.core.data.eventstreaming.impl.embedded

import com.bookk.core.data.eventstreaming.DltRetry
import com.bookk.core.data.eventstreaming.impl.ExhaustedEventReplayerImpl
import com.bookk.core.data.eventstreaming.impl.InMemoryExhaustedEventDataSource
import com.bookk.core.data.eventstreaming.impl.inMemoryEventIdempotencyStorage
import com.bookk.core.data.eventstreaming.impl.kafka.KeyedTestEvent
import com.bookk.core.data.eventstreaming.registerReceiver
import com.bookk.core.domain.datasource.transaction.mockedTransactionManager
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

internal class EmbeddedDelayedRetryTest {

    private class SutFixture(testScope: TestScope) {
        val clock = VirtualClock(testScope)
        val transactionManager = mockedTransactionManager()
        val exhaustedEventDataSource = InMemoryExhaustedEventDataSource(transactionManager, clock)
        val topicQueueHolder = TopicQueueHolder<String>()
        val producer = EmbeddedEventProducer(topicQueueHolder)
        val consumer = EmbeddedEventConsumer(
            topicQueueHolder = topicQueueHolder,
            protoBuf = encodedEventProtoBuf,
            exhaustedEventDataSource = exhaustedEventDataSource,
            transactionManager = transactionManager,
            eventIdempotencyStorage = inMemoryEventIdempotencyStorage(),
            consumerGroup = GROUP,
        )
        val meterRegistry = SimpleMeterRegistry()
        val replayer = ExhaustedEventReplayerImpl(
            consumer = consumer,
            exhaustedEventDataSource = exhaustedEventDataSource,
            transactionManager = transactionManager,
            meterRegistry = meterRegistry,
            consumerGroup = GROUP,
            clock = clock,
        )

        fun start(scope: CoroutineScope, onEvent: suspend (KeyedTestEvent) -> Unit) {
            consumer.registerReceiver<KeyedTestEvent, String>(TOPIC, onEvent)
            consumer.start(scope)
            replayer.start(scope)
        }

        fun event(sequence: Int = 0): KeyedTestEvent {
            return KeyedTestEvent(entityId = "entity-1", sequence = sequence, topic = TOPIC)
        }

        fun parkedGauge(): Double? {
            return meterRegistry.find(ExhaustedEventReplayerImpl.PARKED_EVENTS_METRIC).gauge()?.value()
        }
    }

    private class VirtualClock(private val testScope: TestScope) : Clock {
        override fun now(): Instant {
            return START + testScope.testScheduler.currentTime.milliseconds
        }
    }

    private fun TestScope.advanceBy(time: Duration) {
        advanceTimeBy(time)
        runCurrent()
    }

    @Test
    fun `should wait for the quick retries of a whole batch at the same time`() = runUnitTest {
        given()
        val fixture = SutFixture(this)
        fixture.start(backgroundScope) { throw IllegalStateException("boom") }
        val records = List(100) { encodedRecord(fixture.event(sequence = it)) }

        whenn()
        fixture.producer.publishAll(records).forEach { it.awaitSettled() }

        then()
        val quickRetries = DltRetry.backoffMillis(1) + DltRetry.backoffMillis(2)
        assertEquals(quickRetries, testScheduler.currentTime)
        assertEquals(100, fixture.exhaustedEventDataSource.parked().size)
    }

    @Test
    fun `should handle an event on a delayed retry once the cause is gone without raising an alert`() = runUnitTest {
        given()
        val fixture = SutFixture(this)
        val handled = AtomicInteger(0)
        fixture.start(backgroundScope) {
            if (fixture.clock.now() < START + 3.minutes) throw IllegalStateException("provider down")
            handled.incrementAndGet()
        }

        whenn()
        fixture.producer.publishEncoded(fixture.event())
        advanceBy(2.minutes)
        val gaugeWhileWaiting = fixture.parkedGauge()
        advanceBy(10.minutes)

        then()
        assertEquals(null, gaugeWhileWaiting)
        assertEquals(1, handled.get())
        assertTrue(fixture.exhaustedEventDataSource.parked().isEmpty())
    }

    @Test
    fun `should give up and raise an alert after the last delayed retry`() = runUnitTest {
        given()
        val fixture = SutFixture(this)
        val attempts = AtomicInteger(0)
        fixture.start(backgroundScope) {
            attempts.incrementAndGet()
            throw IllegalStateException("boom")
        }

        whenn()
        fixture.producer.publishEncoded(fixture.event())
        advanceBy(5.hours)

        then()
        assertEquals(DltRetry.DEFAULT_MAX_ATTEMPTS * (1 + DELAYED_RETRIES), attempts.get())
        assertEquals(listOf(null), fixture.exhaustedEventDataSource.nextAttemptsAt(TOPIC))
        assertEquals(1.0, fixture.parkedGauge())
    }

    private companion object {
        const val TOPIC = "embedded.delayed-retry"
        const val GROUP = "business_group"
        const val DELAYED_RETRIES = 3
        val START: Instant = Instant.parse("2026-12-29T12:00:00Z")
    }
}
