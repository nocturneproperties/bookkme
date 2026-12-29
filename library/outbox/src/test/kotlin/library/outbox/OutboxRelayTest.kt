package library.outbox

import com.bookk.core.data.eventstreaming.DataSubject
import com.bookk.core.data.eventstreaming.EventStreaming
import com.bookk.core.data.eventstreaming.EventStreaming.RawRecord
import com.bookk.core.data.eventstreaming.Publication
import com.bookk.core.data.eventstreaming.TakenMark
import com.bookk.core.data.eventstreaming.impl.PersonalTestEvent
import com.bookk.core.domain.datasource.transaction.TransactionIsolation
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.mockedTransactionManager
import com.bookk.core.test.CapturedLog
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.core.trace.Trace
import io.mockk.coVerify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.serialization.protobuf.ProtoBuf
import library.outbox.datasource.OutboxEvent
import library.outbox.datasource.OutboxEventDataSource
import library.outbox.personal.MarkingPersonalDataCipher
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Clock
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class OutboxRelayTest {

    private class SutFixture(testScope: TestScope) {
        val clock = VirtualClock(testScope)
        val transactionManager = mockedTransactionManager()
        val outbox = InMemoryOutbox(transactionManager)
        val producer = ScriptedProducer(transactionManager)
        val cipher = MarkingPersonalDataCipher()
        val protoBuf = ProtoBuf { encodeDefaults = true }
        val sut = relay()

        fun relay(): OutboxRelay {
            return OutboxRelay(
                outboxEventDataSource = outbox,
                transactionManager = transactionManager,
                rawProducer = producer,
                personalDataCipher = cipher,
                batchSize = BATCH_SIZE,
                idleDelay = IDLE_DELAY,
                maxRunning = MAX_RUNNING,
                clock = clock,
            )
        }

        fun plaintextOf(event: PersonalTestEvent): ByteArray {
            return protoBuf.encodeToByteArray(PersonalTestEvent.serializer(), event)
        }

        fun storeSealed(event: PersonalTestEvent) {
            outbox.store(
                event.topic,
                payload = MarkingPersonalDataCipher.sealed(event.dataSubject, plaintextOf(event)),
                personalDataEncrypted = true,
            )
        }

        fun publishedPersonalEvents(): List<PersonalTestEvent> {
            return producer.published.map { protoBuf.decodeFromByteArray(PersonalTestEvent.serializer(), it.payload) }
        }
    }

    private class VirtualClock(private val testScope: TestScope) : Clock {
        override fun now(): Instant {
            return Instant.parse("2026-12-29T12:00:00Z") + testScope.currentTime.milliseconds
        }
    }

    private class InMemoryOutbox(private val transactionManager: TransactionManager) : OutboxEventDataSource {
        private class Row(val event: OutboxEvent, var takenUntil: Instant? = null)

        private val rows = mutableListOf<Row>()
        private var lastId = 0L
        var takes = 0
        var isDown = false

        fun store(
            topic: String,
            payload: ByteArray = byteArrayOf(1),
            personalDataEncrypted: Boolean = false,
            trace: Trace? = null,
        ) {
            rows += Row(OutboxEvent.stub(++lastId, topic, "key", payload, personalDataEncrypted, trace))
        }

        fun topics(): List<String> {
            return rows.map { it.event.topic }
        }

        override suspend fun enqueue(
            topic: String,
            partitionKey: String?,
            payload: ByteArray,
            personalDataEncrypted: Boolean,
            trace: Trace?,
        ) {
            store(topic, payload, personalDataEncrypted, trace)
        }

        override suspend fun getOldestCreatedAt(): Instant? {
            return null
        }

        override suspend fun take(limit: Int, now: Instant, until: Instant): List<OutboxEvent> {
            requireTransaction()
            takes++
            check(!isDown) { "database down" }
            return rows
                .filter { row -> row.takenUntil?.let { it < now } ?: true }
                .take(limit)
                .onEach { it.takenUntil = until }
                .map { it.event }
        }

        override suspend fun renew(ids: List<Long>, expiringBefore: Instant, until: Instant) {
            requireTransaction()
            rows.filter { row -> row.event.id in ids && row.takenUntil?.let { it < expiringBefore } == true }
                .forEach { it.takenUntil = until }
        }

        override suspend fun release(ids: List<Long>) {
            requireTransaction()
            rows.filter { it.event.id in ids }.forEach { it.takenUntil = null }
        }

        override suspend fun delete(ids: List<Long>) {
            requireTransaction()
            rows.removeIf { it.event.id in ids }
        }

        private suspend fun requireTransaction() {
            check(transactionManager.isInTransaction()) { "No transaction in context." }
        }
    }

    private class ScriptedProducer(
        private val transactionManager: TransactionManager,
    ) : EventStreaming.RawProducer<String> {
        val published = mutableListOf<RawRecord<String>>()
        val outcomes = mutableMapOf<String, Publication>()
        var isBrokerDown = false
        var hasPublishedInTransaction = false

        fun topics(): List<String> {
            return published.map { it.topic }
        }

        override suspend fun publish(topic: String, partitionKey: String?, payload: ByteArray) {
            publishAll(listOf(RawRecord(topic, partitionKey, payload)))
        }

        override suspend fun publishAll(records: List<RawRecord<String>>): List<Publication> {
            check(!isBrokerDown) { "broker down" }
            hasPublishedInTransaction = hasPublishedInTransaction || transactionManager.isInTransaction()
            published += records
            return records.map { outcomes[it.topic] ?: Publication.Settled }
        }
    }

    private class RunningPublication : Publication {
        private val settled = CompletableDeferred<Boolean>()

        override val isFinished: Boolean get() = settled.isCompleted

        override suspend fun awaitSettled(): Boolean {
            return settled.await()
        }

        fun settle() {
            settled.complete(true)
        }
    }

    @Test
    fun `should publish every taken event in order outside the transaction`() = runUnitTest {
        given()
        val fixture = SutFixture(this)
        fixture.outbox.store("topic.first", payload = byteArrayOf(1))
        fixture.outbox.store("topic.second", payload = byteArrayOf(2))

        whenn()
        val taken = fixture.sut.relayBatch()

        then()
        assertEquals(2, taken.getOrNull())
        assertEquals(listOf("topic.first", "topic.second"), fixture.producer.topics())
        assertEquals(listOf<Byte>(1, 2), fixture.producer.published.map { it.payload.single() })
        assertEquals(listOf("key", "key"), fixture.producer.published.map { it.partitionKey })
        assertFalse(fixture.producer.hasPublishedInTransaction)
    }

    @Test
    fun `should publish every event with its own trace and say so in it`() = runUnitTest {
        given()
        val fixture = SutFixture(this)
        val first = Trace.start("request:1").next("event:1")
        val second = Trace.start("job:auth-deleteExpired").next("event:2")
        fixture.outbox.store("topic.first", trace = first)
        fixture.outbox.store("topic.second", trace = second)

        whenn()
        val logged = CapturedLog("OutboxRelay").use { log ->
            fixture.sut.relayBatch()
            log.tracesOf("Sent outbox event")
        }

        then()
        assertEquals(listOf(first, second), fixture.producer.published.map { it.trace })
        assertEquals(listOf(first, second), logged)
    }

    @Test
    fun `should start a trace for an event stored before traces`() = runUnitTest {
        given()
        val fixture = SutFixture(this)
        fixture.outbox.store("topic.first", trace = null)

        whenn()
        fixture.sut.relayBatch()

        then()
        val trace = fixture.producer.published.single().trace
        assertEquals("event:outbox-1" to null, trace?.step to trace?.cause)
    }

    @Test
    fun `should delete an event on the pass after it was settled`() = runUnitTest {
        given()
        val fixture = SutFixture(this)
        fixture.outbox.store("topic.first")
        fixture.sut.relayBatch()
        val storedWhilePublished = fixture.outbox.topics()

        whenn()
        fixture.sut.relayBatch()

        then()
        assertEquals(listOf("topic.first"), storedWhilePublished)
        assertTrue(fixture.outbox.topics().isEmpty())
        assertEquals(1, fixture.producer.published.size)
    }

    @Test
    fun `should take events in a read committed transaction`() = runUnitTest {
        given()
        val fixture = SutFixture(this)

        whenn()
        fixture.sut.relayBatch()

        then()
        coVerify { fixture.transactionManager.transaction<Any>(TransactionIsolation.READ_COMMITTED, any()) }
    }

    @Test
    fun `should not log what a failing database says`() = runUnitTest {
        given()
        val fixture = SutFixture(this)
        fixture.outbox.isDown = true

        whenn()
        val logged = CapturedLog("OutboxRelay").use { log ->
            fixture.sut.start(backgroundScope)
            runCurrent()
            log.linesVisibleInProduction("Failed to relay outbox events")
        }

        then()
        assertEquals(1, logged.size)
        assertTrue("java.lang.IllegalStateException" in logged.single()) { logged.single() }
        assertFalse("database down" in logged.single()) { logged.single() }
    }

    @Test
    fun `should publish nothing when the outbox is empty`() = runUnitTest {
        given()
        val fixture = SutFixture(this)

        whenn()
        val taken = fixture.sut.relayBatch()

        then()
        assertEquals(0, taken.getOrNull())
        assertTrue(fixture.producer.published.isEmpty())
    }

    @Test
    fun `should relay later events while a full batch is still being handled`() = runUnitTest {
        given()
        val fixture = SutFixture(this)
        fixture.producer.outcomes["topic.slow"] = RunningPublication()
        repeat(BATCH_SIZE) { fixture.outbox.store("topic.slow") }
        fixture.outbox.store("topic.later")

        whenn()
        repeat(3) { fixture.sut.relayBatch() }

        then()
        assertEquals(listOf("topic.slow", "topic.slow", "topic.later"), fixture.producer.topics())
        assertEquals(listOf("topic.slow", "topic.slow"), fixture.outbox.topics())
    }

    @Test
    fun `should take no more events than may be handled at once until some are settled`() = runUnitTest {
        given()
        val fixture = SutFixture(this)
        val slow = RunningPublication()
        fixture.producer.outcomes["topic.slow"] = slow
        repeat(MAX_RUNNING + 1) { fixture.outbox.store("topic.slow") }

        whenn()
        repeat(MAX_RUNNING + 1) { fixture.sut.relayBatch() }
        val publishedWhileFull = fixture.producer.published.size
        slow.settle()
        fixture.sut.relayBatch()

        then()
        assertEquals(MAX_RUNNING, publishedWhileFull)
        assertEquals(MAX_RUNNING + 1, fixture.producer.published.size)
    }

    @Test
    fun `should publish an event only once however long it is being handled`() = runUnitTest {
        given()
        val fixture = SutFixture(this)
        val slow = RunningPublication()
        fixture.producer.outcomes["topic.slow"] = slow
        fixture.outbox.store("topic.slow")
        fixture.sut.start(backgroundScope)

        whenn()
        advanceTimeBy(TakenMark.DURATION * 5)
        val otherInstance = fixture.relay()
        val takenByOther = otherInstance.relayBatch()
        slow.settle()
        advanceTimeBy(IDLE_DELAY * 2)

        then()
        assertEquals(0, takenByOther.getOrNull())
        assertEquals(1, fixture.producer.published.size)
        assertTrue(fixture.outbox.topics().isEmpty())
    }

    @Test
    fun `should not publish a running event again when its mark could not be renewed in time`() = runUnitTest {
        given()
        val fixture = SutFixture(this)
        fixture.producer.outcomes["topic.slow"] = RunningPublication()
        fixture.outbox.store("topic.slow")
        fixture.sut.start(backgroundScope)
        runCurrent()

        whenn()
        fixture.outbox.isDown = true
        advanceTimeBy(TakenMark.DURATION * 2)
        fixture.outbox.isDown = false
        advanceTimeBy(1.minutes)

        then()
        assertEquals(1, fixture.producer.published.size)
    }

    @Test
    fun `should let another instance take the events of a stopped one once their marks expire`() = runUnitTest {
        given()
        val fixture = SutFixture(this)
        fixture.producer.outcomes["topic.first"] = RunningPublication()
        fixture.outbox.store("topic.first")
        fixture.sut.relayBatch()
        val otherInstance = fixture.relay()

        whenn()
        val takenAtOnce = otherInstance.relayBatch()
        advanceTimeBy(TakenMark.DURATION + 1.seconds)
        val takenAfterExpiry = otherInstance.relayBatch()

        then()
        assertEquals(0, takenAtOnce.getOrNull())
        assertEquals(1, takenAfterExpiry.getOrNull())
        assertEquals(2, fixture.producer.published.size)
    }

    @Test
    fun `should publish an event nobody could settle again on the next pass`() = runUnitTest {
        given()
        val fixture = SutFixture(this)
        fixture.producer.outcomes["topic.stuck"] = Publication.Undelivered
        fixture.outbox.store("topic.stuck")
        fixture.outbox.store("topic.delivered")
        fixture.sut.relayBatch()

        whenn()
        fixture.sut.relayBatch()

        then()
        assertEquals(listOf("topic.stuck", "topic.delivered", "topic.stuck"), fixture.producer.topics())
        assertEquals(listOf("topic.stuck"), fixture.outbox.topics())
    }

    @Test
    fun `should relay the other events while one is always rejected`() = runUnitTest {
        given()
        val fixture = SutFixture(this)
        fixture.producer.outcomes["topic.rejected"] = Publication.Rejected(IllegalStateException("anna@example.com"))
        repeat(BATCH_SIZE) { fixture.outbox.store("topic.rejected") }
        fixture.outbox.store("topic.later")

        whenn()
        repeat(3) { fixture.sut.relayBatch() }

        then()
        assertEquals(listOf("topic.rejected", "topic.rejected", "topic.later"), fixture.producer.topics())
        assertEquals(listOf("topic.rejected", "topic.rejected"), fixture.outbox.topics())
    }

    @Test
    fun `should try a rejected event again once its mark expires and delete it when accepted`() = runUnitTest {
        given()
        val fixture = SutFixture(this)
        fixture.producer.outcomes["topic.rejected"] = Publication.Rejected(IllegalStateException("refused"))
        fixture.outbox.store("topic.rejected")
        fixture.sut.start(backgroundScope)
        runCurrent()

        whenn()
        advanceTimeBy(TakenMark.DURATION - 1.seconds)
        val triesBeforeExpiry = fixture.producer.published.size
        fixture.producer.outcomes.clear()
        advanceTimeBy(5.seconds)

        then()
        assertEquals(1, triesBeforeExpiry)
        assertEquals(2, fixture.producer.published.size)
        assertTrue(fixture.outbox.topics().isEmpty())
    }

    @Test
    fun `should say in its trace that an event was rejected without quoting the reason`() = runUnitTest {
        given()
        val fixture = SutFixture(this)
        val trace = Trace.start("request:1").next("event:1")
        fixture.producer.outcomes["topic.rejected"] = Publication.Rejected(IllegalStateException("anna@example.com"))
        fixture.outbox.store("topic.rejected", trace = trace)

        whenn()
        val (lines, traces) = CapturedLog("OutboxRelay").use { log ->
            fixture.sut.relayBatch()
            log.linesVisibleInProduction() to log.tracesOf("Could not send outbox event")
        }

        then()
        assertEquals(listOf(trace), traces)
        assertTrue("java.lang.IllegalStateException" in lines.single()) { lines.single() }
        assertFalse("anna@example.com" in lines.single()) { lines.single() }
    }

    @Test
    fun `should fail and publish the batch again on the next pass when publishing fails`() = runUnitTest {
        given()
        val fixture = SutFixture(this)
        fixture.outbox.store("topic.first")
        fixture.outbox.store("topic.second")
        fixture.producer.isBrokerDown = true

        whenn()
        val failed = fixture.sut.relayBatch()
        fixture.producer.isBrokerDown = false
        val recovered = fixture.sut.relayBatch()

        then()
        assertTrue(failed.isFailure)
        assertEquals(2, recovered.getOrNull())
        assertEquals(listOf("topic.first", "topic.second"), fixture.producer.topics())
    }

    @Test
    fun `should publish a sealed event opened`() = runUnitTest {
        given()
        val fixture = SutFixture(this)
        val event = PersonalTestEvent(userId = Uuid.random(), name = "Alice", topic = PERSONAL_TOPIC)
        fixture.storeSealed(event)

        whenn()
        fixture.sut.relayBatch()

        then()
        assertEquals(listOf(event), fixture.publishedPersonalEvents())
        assertEquals(event.dataSubject, fixture.producer.published.single().dataSubject)
    }

    @Test
    fun `should publish a plaintext event as it was stored`() = runUnitTest {
        given()
        val fixture = SutFixture(this)
        val event = PersonalTestEvent(userId = Uuid.random(), name = "Alice", topic = PERSONAL_TOPIC)
        fixture.outbox.store(PERSONAL_TOPIC, payload = fixture.plaintextOf(event))

        whenn()
        fixture.sut.relayBatch()

        then()
        assertEquals(listOf(event), fixture.publishedPersonalEvents())
    }

    @Test
    fun `should drop a sealed event whose data subject was erased since it was stored`() = runUnitTest {
        given()
        val fixture = SutFixture(this)
        val userId = Uuid.random()
        fixture.storeSealed(PersonalTestEvent(userId = userId, name = "Alice", topic = PERSONAL_TOPIC))
        fixture.cipher.erase(DataSubject.User(userId))

        whenn()
        fixture.sut.relayBatch()

        then()
        assertTrue(fixture.producer.published.isEmpty())
        assertTrue(fixture.outbox.topics().isEmpty())
    }

    @Test
    fun `should drop a sealed event that cannot be opened and relay the rest of the batch`() = runUnitTest {
        given()
        val fixture = SutFixture(this)
        fixture.outbox.store(PERSONAL_TOPIC, payload = byteArrayOf(0x7f, 0x7f, 0x7f), personalDataEncrypted = true)
        fixture.outbox.store("topic.plain")

        whenn()
        fixture.sut.relayBatch()

        then()
        assertEquals(listOf("topic.plain"), fixture.producer.topics())
        assertEquals(listOf("topic.plain"), fixture.outbox.topics())
    }

    @Test
    fun `should relay the next batch immediately while the previous batch was full`() = runUnitTest {
        given()
        val fixture = SutFixture(this)
        val topics = listOf("topic.first", "topic.second", "topic.third")
        topics.forEach { fixture.outbox.store(it) }

        whenn()
        fixture.sut.start(backgroundScope)
        runCurrent()

        then()
        assertEquals(topics, fixture.producer.topics())
        assertEquals(2, fixture.outbox.takes)
    }

    @Test
    fun `should wait for the idle delay before polling again after a partial batch`() = runUnitTest {
        given()
        val fixture = SutFixture(this)
        fixture.sut.start(backgroundScope)
        runCurrent()

        whenn()
        advanceTimeBy(IDLE_DELAY - 1.milliseconds)
        runCurrent()
        val takesJustBeforeIdleDelay = fixture.outbox.takes
        advanceTimeBy(1.milliseconds)
        runCurrent()

        then()
        assertEquals(1, takesJustBeforeIdleDelay)
        assertEquals(2, fixture.outbox.takes)
    }

    @Test
    fun `should keep relaying after a batch fails`() = runUnitTest {
        given()
        val fixture = SutFixture(this)
        fixture.outbox.store("topic.first")
        fixture.outbox.isDown = true

        whenn()
        fixture.sut.start(backgroundScope)
        runCurrent()
        fixture.outbox.isDown = false
        advanceTimeBy(IDLE_DELAY)
        runCurrent()

        then()
        assertEquals(listOf("topic.first"), fixture.producer.topics())
    }

    private companion object {
        const val PERSONAL_TOPIC = "personal.topic"
        const val BATCH_SIZE = 2
        const val MAX_RUNNING = 5
        val IDLE_DELAY = 1.seconds
    }
}
