package com.bookk.core.data.eventstreaming.impl.embedded

import com.bookk.core.data.eventstreaming.DltRetry
import com.bookk.core.data.eventstreaming.ExhaustedEvent
import com.bookk.core.data.eventstreaming.ParkedPayload
import com.bookk.core.data.eventstreaming.impl.FlakyExhaustedEventDataSource
import com.bookk.core.data.eventstreaming.impl.inMemoryEventIdempotencyStorage
import com.bookk.core.data.eventstreaming.impl.kafka.KeyedTestEvent
import com.bookk.core.data.eventstreaming.registerReceiver
import com.bookk.core.domain.datasource.transaction.mockedTransactionManager
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.serialization.encodeToByteArray
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.hours

internal class EmbeddedDeliveryTest {

    private class SutFixture(failedSaves: Int = 0) {
        val transactionManager = mockedTransactionManager()
        val exhaustedEventDataSource = FlakyExhaustedEventDataSource(failedSaves, transactionManager)
        val topicQueueHolder = TopicQueueHolder<String>()
        val producer = EmbeddedEventProducer(topicQueueHolder)
        val event = KeyedTestEvent(entityId = "entity-1", sequence = 0, topic = TOPIC)

        fun startConsumer(
            scope: CoroutineScope,
            consumerGroup: String = "business_group",
            topic: String = TOPIC,
            onEvent: suspend (KeyedTestEvent) -> Unit,
        ): EmbeddedEventConsumer {
            val consumer = EmbeddedEventConsumer(
                topicQueueHolder = topicQueueHolder,
                protoBuf = encodedEventProtoBuf,
                exhaustedEventDataSource = exhaustedEventDataSource,
                transactionManager = transactionManager,
                eventIdempotencyStorage = inMemoryEventIdempotencyStorage(),
                consumerGroup = consumerGroup,
            )
            consumer.registerReceiver<KeyedTestEvent, String>(topic, onEvent)
            consumer.start(scope)
            return consumer
        }

        fun parkedEvent(): ExhaustedEvent {
            val payload = ParkedPayload.Readable(encodedEventProtoBuf.encodeToByteArray(event))
            return ExhaustedEvent.stub(originalTopic = TOPIC, payload = payload)
        }
    }

    @Test
    fun `should not wait for the handlers before publishing returns`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.startConsumer(backgroundScope) { awaitCancellation() }

        whenn()
        val publication = fixture.producer.publishAll(listOf(encodedRecord(fixture.event))).single()
        advanceTimeBy(1.hours)

        then()
        assertFalse(publication.isFinished)
    }

    @Test
    fun `should finish publishing only after every subscriber handled the event`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val slowHandler = CompletableDeferred<Unit>()
        fixture.startConsumer(backgroundScope, consumerGroup = "user_group") { }
        fixture.startConsumer(backgroundScope, consumerGroup = "business_group") { slowHandler.await() }

        whenn()
        val publishing = async { fixture.producer.publishEncoded(fixture.event) }
        runCurrent()
        val finishedBeforeHandled = publishing.isCompleted
        slowHandler.complete(Unit)

        then()
        assertFalse(finishedBeforeHandled)
        assertTrue(publishing.await())
    }

    @Test
    fun `should finish publishing a failing event only once it is parked`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.startConsumer(backgroundScope) { throw IllegalStateException("boom") }

        whenn()
        val isSettled = fixture.producer.publishEncoded(fixture.event)

        then()
        assertTrue(isSettled)
        assertEquals(1, fixture.exhaustedEventDataSource.findByOriginalTopic(TOPIC).size)
    }

    @Test
    fun `should report only the event that could be neither handled nor parked as undelivered`() = runUnitTest {
        given()
        val fixture = SutFixture(failedSaves = Int.MAX_VALUE)
        val handled = AtomicInteger(0)
        fixture.startConsumer(backgroundScope) { throw IllegalStateException("boom") }
        fixture.startConsumer(backgroundScope, topic = HEALTHY_TOPIC) { handled.incrementAndGet() }
        val records = listOf(encodedRecord(fixture.event), encodedRecord(fixture.event.copy(topic = HEALTHY_TOPIC)))

        whenn()
        val settled = fixture.producer.publishAll(records).map { it.awaitSettled() }

        then()
        assertEquals(listOf(false, true), settled)
        assertEquals(1, handled.get())
    }

    @Test
    fun `should finish publishing an event nobody subscribes to`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val isSettled = fixture.producer.publishEncoded(fixture.event)

        then()
        assertTrue(isSettled)
    }

    @Test
    fun `should finish a replay only once the event is parked again`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val attempts = AtomicInteger(0)
        val consumer = fixture.startConsumer(backgroundScope) {
            attempts.incrementAndGet()
            throw IllegalStateException("boom")
        }

        whenn()
        val replayed = consumer.replay(fixture.parkedEvent())?.awaitSettled()

        then()
        assertEquals(true, replayed)
        assertEquals(DltRetry.DEFAULT_MAX_ATTEMPTS, attempts.get())
        assertEquals(1, fixture.exhaustedEventDataSource.findByOriginalTopic(TOPIC).size)
    }

    @Test
    fun `should not count a replay as done when the event could be neither handled nor parked`() = runUnitTest {
        given()
        val fixture = SutFixture(failedSaves = Int.MAX_VALUE)
        val consumer = fixture.startConsumer(backgroundScope) { throw IllegalStateException("boom") }

        whenn()
        val replayed = consumer.replay(fixture.parkedEvent())?.awaitSettled()

        then()
        assertEquals(false, replayed)
    }

    private companion object {
        const val TOPIC = "embedded.delivery"
        const val HEALTHY_TOPIC = "embedded.delivery.healthy"
    }
}
