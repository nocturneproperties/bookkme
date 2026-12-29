package library.outbox

import com.bookk.core.data.ExposedTransactionManager
import com.bookk.core.data.eventstreaming.DltEvent
import com.bookk.core.data.eventstreaming.DltRetry
import com.bookk.core.data.eventstreaming.EventStreaming.Event
import com.bookk.core.data.eventstreaming.impl.ExhaustedEventReplayerImpl
import com.bookk.core.data.eventstreaming.impl.PersonalTestEvent
import com.bookk.core.data.eventstreaming.impl.embedded.EmbeddedEventConsumer
import com.bookk.core.data.eventstreaming.impl.embedded.EmbeddedEventProducer
import com.bookk.core.data.eventstreaming.impl.embedded.TopicQueueHolder
import com.bookk.core.data.eventstreaming.impl.inMemoryEventIdempotencyStorage
import com.bookk.core.data.eventstreaming.registerReceiver
import com.bookk.core.test.given
import com.bookk.core.test.runIntegrationTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.protobuf.ProtoBuf
import library.outbox.datasource.ExhaustedEventRowDataSourceImpl
import library.outbox.datasource.OutboxEventDataSourceImpl
import library.outbox.datasource.SealingExhaustedEventDataSource
import library.outbox.orm.table.ExhaustedEventTable
import library.outbox.orm.table.OutboxEventTable
import library.outbox.personal.MarkingPersonalDataCipher
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.suspendTransaction
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.uuid.Uuid

internal class EmbeddedDeliveryMariaDbTest {

    companion object {
        private const val TOPIC = "embedded.delivery"
        private const val USED_UP_DELAYED_ATTEMPTS = 3

        @JvmStatic
        @BeforeAll
        fun startMariaDb() {
            MariaDbTestServer.start()
        }
    }

    private class SutFixture {
        val database = MariaDbTestServer.databaseWith(OutboxEventTable, ExhaustedEventTable)
        val transactionManager = ExposedTransactionManager(database)
        val outboxEventDataSource = OutboxEventDataSourceImpl()
        val cipher = MarkingPersonalDataCipher()
        val exhaustedEventDataSource = SealingExhaustedEventDataSource(ExhaustedEventRowDataSourceImpl(), cipher)
        val eventIdempotencyStorage = inMemoryEventIdempotencyStorage()
        val protoBuf = ProtoBuf { encodeDefaults = true }
        val event = PersonalTestEvent(userId = Uuid.random(), name = "Alice", topic = TOPIC)

        suspend fun runService(
            until: suspend () -> Unit,
            onEvent: suspend (Event<String>) -> Unit,
        ) {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            val topicQueueHolder = TopicQueueHolder<String>()
            val consumer = consumer(topicQueueHolder)
            consumer.registerReceiver<PersonalTestEvent, String>(TOPIC, onEvent)
            consumer.start(scope)
            relay(topicQueueHolder).start(scope)
            replayer(consumer).start(scope)
            try {
                withTimeout(20.seconds) { until() }
            } finally {
                scope.coroutineContext.job.cancelAndJoin()
            }
        }

        suspend fun enqueueEvent() {
            suspendTransaction(db = database) {
                outboxEventDataSource.enqueue(TOPIC, null, encodedEvent(), personalDataEncrypted = false)
            }
        }

        suspend fun parkGivenUpEvent() {
            suspendTransaction(db = database) {
                exhaustedEventDataSource.save(
                    event,
                    DltEvent.stub(
                        payload = encodedEvent(),
                        originalTopic = TOPIC,
                        attempt = 1,
                        delayedAttempts = USED_UP_DELAYED_ATTEMPTS,
                    ),
                )
            }
        }

        suspend fun awaitEmptyOutbox() {
            while (outboxSize() > 0) delay(50.milliseconds)
        }

        suspend fun outboxSize(): Long {
            return suspendTransaction(db = database) { OutboxEventTable.selectAll().count() }
        }

        suspend fun awaitParkedAttempts(attempts: Int) {
            while (parkedAttempts() != listOf(attempts)) delay(50.milliseconds)
        }

        suspend fun parkedAttempts(): List<Int> {
            return suspendTransaction(db = database) {
                ExhaustedEventTable.selectAll().map { it[ExhaustedEventTable.attempt] }
            }
        }

        private fun encodedEvent(): ByteArray {
            return protoBuf.encodeToByteArray(PersonalTestEvent.serializer(), event)
        }

        private fun consumer(topicQueueHolder: TopicQueueHolder<String>): EmbeddedEventConsumer {
            return EmbeddedEventConsumer(
                topicQueueHolder = topicQueueHolder,
                protoBuf = protoBuf,
                exhaustedEventDataSource = exhaustedEventDataSource,
                transactionManager = transactionManager,
                eventIdempotencyStorage = eventIdempotencyStorage,
                consumerGroup = "business_group",
            )
        }

        private fun relay(topicQueueHolder: TopicQueueHolder<String>): OutboxRelay {
            return OutboxRelay(
                outboxEventDataSource = outboxEventDataSource,
                transactionManager = transactionManager,
                rawProducer = EmbeddedEventProducer(topicQueueHolder),
                personalDataCipher = cipher,
            )
        }

        private fun replayer(consumer: EmbeddedEventConsumer): ExhaustedEventReplayerImpl {
            return ExhaustedEventReplayerImpl(
                consumer = consumer,
                exhaustedEventDataSource = exhaustedEventDataSource,
                transactionManager = transactionManager,
                meterRegistry = SimpleMeterRegistry(),
                consumerGroup = "business_group",
            )
        }
    }

    @Test
    fun `should deliver an event again after the service stopped while handling it`() = runIntegrationTest {
        given()
        val fixture = SutFixture()
        fixture.enqueueEvent()
        val handling = CompletableDeferred<Unit>()
        val handled = ConcurrentLinkedQueue<Event<String>>()

        whenn()
        withContext(Dispatchers.IO) {
            fixture.runService(until = { stopAfterRelayHadTimeToDelete(handling) }) {
                handling.complete(Unit)
                awaitCancellation()
            }
            fixture.runService(until = { fixture.awaitEmptyOutbox() }) { handled += it }
        }

        then()
        assertEquals(listOf<Event<String>>(fixture.event), handled.toList())
    }

    @Test
    fun `should keep a parked event when the service stopped while handling its replay`() = runIntegrationTest {
        given()
        val fixture = SutFixture()
        fixture.parkGivenUpEvent()
        val handling = CompletableDeferred<Unit>()

        whenn()
        withContext(Dispatchers.IO) {
            fixture.runService(until = { stopAfterRelayHadTimeToDelete(handling) }) {
                handling.complete(Unit)
                awaitCancellation()
            }
        }

        then()
        assertEquals(1, fixture.parkedAttempts().size)
    }

    @Test
    fun `should park a replayed event that fails again while its batch is still locked`() = runIntegrationTest {
        given()
        val fixture = SutFixture()
        fixture.parkGivenUpEvent()
        val attempts = AtomicInteger(0)

        whenn()
        withContext(Dispatchers.IO) {
            fixture.runService(until = { fixture.awaitParkedAttempts(DltRetry.DEFAULT_MAX_ATTEMPTS) }) {
                attempts.incrementAndGet()
                throw IllegalStateException("boom")
            }
        }

        then()
        assertEquals(DltRetry.DEFAULT_MAX_ATTEMPTS, attempts.get())
    }

    private suspend fun stopAfterRelayHadTimeToDelete(handling: CompletableDeferred<Unit>) {
        handling.await()
        delay(500.milliseconds)
    }
}
