package com.bookk.core.data.eventstreaming.impl.kafka

import com.bookk.core.data.eventstreaming.DltEvent
import com.bookk.core.data.eventstreaming.DltRetry
import com.bookk.core.data.eventstreaming.EventStreaming
import com.bookk.core.data.eventstreaming.impl.FlakyExhaustedEventDataSource
import com.bookk.core.data.eventstreaming.impl.inMemoryEventIdempotencyStorage
import com.bookk.core.data.eventstreaming.registerReceiver
import com.bookk.core.domain.datasource.transaction.mockedTransactionManager
import com.bookk.core.test.CapturedLog
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.just
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.testTimeSource
import kotlinx.serialization.protobuf.ProtoBuf
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.apache.kafka.common.KafkaException
import org.apache.kafka.common.TopicPartition
import org.apache.kafka.common.header.internals.RecordHeaders
import org.apache.kafka.common.record.TimestampType
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.Optional
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlin.time.TimeSource

internal class KafkaEventConsumerLoopTest {

    private class SutFixture(
        failingCommits: Int = 0,
        failingSaves: Int = 0,
        timeSource: TimeSource = TimeSource.Monotonic,
    ) {
        val topic = "loop"
        val dltTopic = DltRetry.dltTopic(topic, "loop-group")
        val protoBuf = ProtoBuf { encodeDefaults = true }
        val kafka = ScriptedConsumer(failingCommits)
        val dltProducer = mockk<EventStreaming.Producer<String>>()
        val transactionManager = mockedTransactionManager()
        val exhaustedEventDataSource = FlakyExhaustedEventDataSource(failingSaves, transactionManager)
        val handled = mutableListOf<KeyedTestEvent>()
        val sut = KafkaEventConsumer(
            consumer = kafka,
            consumerGroup = "loop-group",
            eventIdempotencyStorage = inMemoryEventIdempotencyStorage(),
            protoBuf = protoBuf,
            dltProducer = dltProducer,
            exhaustedEventDataSource = exhaustedEventDataSource,
            transactionManager = transactionManager,
            timeSource = timeSource,
        )

        init {
            sut.registerReceiver<KeyedTestEvent, String>(topic) { handled += it }
            kafka.schedulePollTask {
                val partitions = listOf(topic, dltTopic).map { TopicPartition(it, 0) }
                kafka.updateBeginningOffsets(partitions.associateWith { 0L })
                kafka.rebalance(partitions)
            }
        }

        fun event(sequence: Int): KeyedTestEvent {
            return KeyedTestEvent(entityId = "entity-1", sequence = sequence, topic = topic)
        }

        fun encoded(event: KeyedTestEvent): ByteArray {
            return protoBuf.encodeToByteArray(KeyedTestEvent.serializer(), event)
        }

        fun encodedDlt(payload: ByteArray, attempt: Int, delayedAttempts: Int = 0): ByteArray {
            val dltEvent = DltEvent.stub(
                payload = payload,
                originalTopic = topic,
                attempt = attempt,
                delayedAttempts = delayedAttempts,
            )
            return protoBuf.encodeToByteArray(DltEvent.serializer(), dltEvent)
        }

        fun arrives(topic: String, offset: Long, payload: ByteArray) {
            kafka.schedulePollTask { kafka.addRecord(ConsumerRecord(topic, 0, offset, null, payload)) }
        }

        fun arriveTogether(events: List<KeyedTestEvent>) {
            kafka.schedulePollTask {
                events.forEachIndexed { offset, event ->
                    kafka.addRecord(ConsumerRecord(topic, 0, offset.toLong(), null, encoded(event)))
                }
            }
        }

        fun retryArrives(offset: Long, sentAt: Instant) {
            val payload = encodedDlt(encoded(event(sequence = offset.toInt())), attempt = 1)
            val record = ConsumerRecord<String, ByteArray>(
                dltTopic,
                0,
                offset,
                sentAt.toEpochMilliseconds(),
                TimestampType.CREATE_TIME,
                ConsumerRecord.NULL_SIZE,
                payload.size,
                null,
                payload,
                RecordHeaders(),
                Optional.empty(),
            )
            kafka.schedulePollTask { kafka.addRecord(record) }
        }

        fun pollFails() {
            kafka.schedulePollTask { kafka.setPollException(KafkaException("poll failed")) }
        }

        suspend fun consumeEverything(scope: CoroutineScope) {
            lateinit var job: Job
            kafka.scheduleNopPollTask()
            kafka.schedulePollTask { job.cancel() }
            job = sut.start(scope)
            job.join()
        }
    }

    @Test
    fun `should not handle an event again after a failed commit and commit it with the next one`() = runUnitTest {
        given()
        val fixture = SutFixture(failingCommits = 1)
        val events = List(2) { fixture.event(sequence = it) }
        events.forEachIndexed { offset, event ->
            fixture.arrives(fixture.topic, offset.toLong(), fixture.encoded(event))
        }

        whenn()
        fixture.consumeEverything(this)

        then()
        assertEquals(events, fixture.handled)
        assertEquals(listOf(mapOf(fixture.topic to 2L)), fixture.kafka.commits)
    }

    @Test
    fun `should commit and poll again after a minute instead of finishing a slow batch`() = runUnitTest {
        given()
        val fixture = SutFixture(timeSource = testTimeSource)
        val events = List(5) { fixture.event(sequence = it) }
        fixture.sut.registerReceiver<KeyedTestEvent, String>(fixture.topic) {
            delay(25.seconds)
            fixture.handled += it
        }
        fixture.arriveTogether(events)

        whenn()
        fixture.consumeEverything(this)

        then()
        assertEquals(events, fixture.handled)
        assertEquals(listOf(mapOf(fixture.topic to 3L), mapOf(fixture.topic to 5L)), fixture.kafka.commits)
    }

    @Test
    fun `should handle at least one event per poll however slow it is`() = runUnitTest {
        given()
        val fixture = SutFixture(timeSource = testTimeSource)
        val events = List(2) { fixture.event(sequence = it) }
        fixture.sut.registerReceiver<KeyedTestEvent, String>(fixture.topic) {
            delay(2.minutes)
            fixture.handled += it
        }
        fixture.arriveTogether(events)

        whenn()
        fixture.consumeEverything(this)

        then()
        assertEquals(events, fixture.handled)
        assertEquals(listOf(mapOf(fixture.topic to 1L), mapOf(fixture.topic to 2L)), fixture.kafka.commits)
    }

    @Test
    fun `should not wait again for retries whose delay has already passed`() = runUnitTest {
        given()
        val fixture = SutFixture()
        repeat(3) { fixture.retryArrives(offset = it.toLong(), sentAt = Clock.System.now() - 1.minutes) }

        whenn()
        fixture.consumeEverything(this)

        then()
        assertEquals(3, fixture.handled.size)
        assertEquals(0, testScheduler.currentTime)
    }

    @Test
    fun `should wait no longer than the delay for a retry sent by a server whose clock is ahead`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.retryArrives(offset = 0, sentAt = Clock.System.now() + 1.hours)

        whenn()
        fixture.consumeEverything(this)

        then()
        assertEquals(1, fixture.handled.size)
        assertEquals(DltRetry.backoffMillis(1), testScheduler.currentTime)
    }

    @Test
    fun `should keep the number of delayed attempts when retrying an event`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val sent = slot<DltEvent>()
        coEvery { fixture.dltProducer.send(capture(sent), any()) } just Runs
        fixture.sut.registerReceiver<KeyedTestEvent, String>(fixture.topic) { throw IllegalStateException("boom") }
        val payload = fixture.encoded(fixture.event(sequence = 0))
        fixture.arrives(fixture.dltTopic, 0, fixture.encodedDlt(payload, attempt = 0, delayedAttempts = 2))

        whenn()
        fixture.consumeEverything(this)

        then()
        assertEquals(2, sent.captured.delayedAttempts)
    }

    @Test
    fun `should keep consuming after a poll fails`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val event = fixture.event(sequence = 0)
        fixture.pollFails()
        fixture.arrives(fixture.topic, 0, fixture.encoded(event))

        whenn()
        fixture.consumeEverything(this)

        then()
        assertEquals(listOf(event), fixture.handled)
    }

    @Test
    fun `should park an event on its next delivery when neither parking nor requeueing worked`() = runUnitTest {
        given()
        val fixture = SutFixture(failingSaves = 1)
        val payload = fixture.encoded(fixture.event(sequence = 0))
        coEvery { fixture.dltProducer.send(any<DltEvent>(), any()) } throws KafkaException("broker unreachable")
        fixture.arrives(fixture.dltTopic, 0, fixture.encodedDlt(payload, attempt = DltRetry.DEFAULT_MAX_ATTEMPTS))

        whenn()
        fixture.consumeEverything(this)

        then()
        assertArrayEquals(payload, fixture.exhaustedEventDataSource.findByOriginalTopic(fixture.topic).single().payload)
        assertEquals(listOf(mapOf(fixture.dltTopic to 0L), mapOf(fixture.dltTopic to 1L)), fixture.kafka.commits)
        assertTrue(fixture.handled.isEmpty())
        coVerify(exactly = 1) { fixture.dltProducer.send(any<DltEvent>(), any()) }
    }

    @Test
    fun `should report and skip an unreadable dlt record and handle the next one`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val event = fixture.event(sequence = 0)
        fixture.arrives(fixture.dltTopic, 0, byteArrayOf(1, 2, 3))
        fixture.arrives(fixture.dltTopic, 1, fixture.encodedDlt(fixture.encoded(event), attempt = 1))

        whenn()
        val lines = CapturedLog("KafkaEventConsumer").use { log ->
            fixture.consumeEverything(this)
            log.linesVisibleInProduction(containing = fixture.dltTopic)
        }

        then()
        val expected = "Dropped an unreadable dlt record, topic: ${fixture.dltTopic}, partition: 0, offset: 0. Error: "
        assertTrue(lines.single().startsWith(expected))
        assertEquals(listOf(event), fixture.handled)
        assertTrue(fixture.exhaustedEventDataSource.findByOriginalTopic(fixture.topic).isEmpty())
    }
}
