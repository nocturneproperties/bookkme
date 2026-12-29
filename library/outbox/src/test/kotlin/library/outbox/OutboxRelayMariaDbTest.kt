package library.outbox

import com.bookk.core.data.ExposedTransactionManager
import com.bookk.core.data.eventstreaming.EventStreaming
import com.bookk.core.test.given
import com.bookk.core.test.runIntegrationTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext
import library.outbox.datasource.OutboxEventDataSourceImpl
import library.outbox.orm.table.OutboxEventTable
import library.outbox.personal.NoPersonalDataCipher
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.suspendTransaction
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean

internal class OutboxRelayMariaDbTest {

    companion object {
        @JvmStatic
        @BeforeAll
        fun startMariaDb() {
            MariaDbTestServer.start()
        }
    }

    private class RecordingProducer(
        private val beforePublish: suspend () -> Unit = {
        },
    ) : EventStreaming.RawProducer<String> {
        val publishedTopics = ConcurrentLinkedQueue<String>()

        override suspend fun publish(topic: String, partitionKey: String?, payload: ByteArray) {
            beforePublish()
            publishedTopics += topic
        }
    }

    private class SutFixture {
        val database = MariaDbTestServer.databaseWith(OutboxEventTable)
        val transactionManager = ExposedTransactionManager(database)
        val outboxEventDataSource = OutboxEventDataSourceImpl()

        fun relay(rawProducer: EventStreaming.RawProducer<String>) = OutboxRelay(
            outboxEventDataSource = outboxEventDataSource,
            transactionManager = transactionManager,
            rawProducer = rawProducer,
            personalDataCipher = NoPersonalDataCipher,
        )

        suspend fun enqueue(vararg topics: String) = topics.forEach { topic ->
            suspendTransaction(db = database) {
                outboxEventDataSource.enqueue(
                    topic = topic,
                    partitionKey = null,
                    payload = byteArrayOf(1),
                    personalDataEncrypted = false,
                )
            }
        }

        suspend fun enqueueFailingFastOnLockWait(topic: String) = suspendTransaction(db = database) {
            exec("SET SESSION innodb_lock_wait_timeout = 1")
            outboxEventDataSource.enqueue(
                topic = topic,
                partitionKey = null,
                payload = byteArrayOf(1),
                personalDataEncrypted = false,
            )
        }

        suspend fun remainingEvents(): Long = suspendTransaction(db = database) { OutboxEventTable.selectAll().count() }
    }

    @Test
    fun `should not let a second relay take the events the first one is publishing`() = runIntegrationTest {
        given()
        val fixture = SutFixture()
        fixture.enqueue("topic.first", "topic.second", "topic.third")
        val holderPublishing = CompletableDeferred<Unit>()
        val secondFinished = CompletableDeferred<Unit>()
        val holderProducer = RecordingProducer {
            holderPublishing.complete(Unit)
            secondFinished.await()
        }
        val secondProducer = RecordingProducer()

        whenn()
        val (holderResult, secondResult) = withContext(Dispatchers.IO) {
            val holder = async { fixture.relay(holderProducer).relayBatch() }
            holderPublishing.await()
            val second = fixture.relay(secondProducer).relayBatch()
            secondFinished.complete(Unit)
            holder.await() to second
        }

        then()
        assertEquals(3, holderResult.getOrNull())
        assertEquals(0, secondResult.getOrNull())
        assertEquals(listOf("topic.first", "topic.second", "topic.third"), holderProducer.publishedTopics.toList())
        assertTrue(secondProducer.publishedTopics.isEmpty())
    }

    @Test
    fun `should share the events between relays that take them at the same time`() = runIntegrationTest {
        given()
        val fixture = SutFixture()
        val topics = List(300) { "topic.$it" }
        fixture.enqueue(*topics.toTypedArray())
        val producer = RecordingProducer()

        whenn()
        withContext(Dispatchers.IO) {
            List(4) { async { fixture.relay(producer).relayUntilEmpty() } }.awaitAll()
        }

        then()
        assertEquals(topics.sorted(), producer.publishedTopics.sorted())
        assertEquals(0, fixture.remainingEvents())
    }

    @Test
    fun `should accept a new outbox event while a relay is publishing its batch`() = runIntegrationTest {
        given()
        val fixture = SutFixture()
        fixture.enqueue("topic.first", "topic.second")
        val holderPublishing = CompletableDeferred<Unit>()
        val enqueueFinished = CompletableDeferred<Unit>()
        val holderProducer = RecordingProducer {
            holderPublishing.complete(Unit)
            enqueueFinished.await()
        }

        whenn()
        val enqueueResult = withContext(Dispatchers.IO) {
            val holder = async { fixture.relay(holderProducer).relayBatch() }
            holderPublishing.await()
            val result = runCatching { fixture.enqueueFailingFastOnLockWait("topic.during-relay") }
            enqueueFinished.complete(Unit)
            holder.await()
            result
        }

        then()
        assertTrue(enqueueResult.isSuccess, "enqueue failed with ${enqueueResult.exceptionOrNull()}")
        assertEquals(3, fixture.remainingEvents())
    }

    @Test
    fun `should publish the batch again on the next pass when publishing fails`() = runIntegrationTest {
        given()
        val fixture = SutFixture()
        fixture.enqueue("topic.first", "topic.second")
        val isBrokerDown = AtomicBoolean(true)
        val producer = RecordingProducer { check(!isBrokerDown.get()) { "broker down" } }
        val relay = fixture.relay(producer)

        whenn()
        val failedResult = withContext(Dispatchers.IO) { relay.relayBatch() }
        isBrokerDown.set(false)
        withContext(Dispatchers.IO) { relay.relayUntilEmpty() }

        then()
        assertTrue(failedResult.isFailure)
        assertEquals(listOf("topic.first", "topic.second"), producer.publishedTopics.toList())
        assertEquals(0, fixture.remainingEvents())
    }

    private suspend fun OutboxRelay.relayUntilEmpty() {
        while (relayBatch().getOrThrow() > 0) continue
    }
}
