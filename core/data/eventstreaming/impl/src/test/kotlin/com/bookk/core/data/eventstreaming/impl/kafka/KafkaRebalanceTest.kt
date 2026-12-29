package com.bookk.core.data.eventstreaming.impl.kafka

import com.bookk.core.data.eventstreaming.DltRetry
import com.bookk.core.data.eventstreaming.impl.InMemoryExhaustedEventDataSource
import com.bookk.core.data.eventstreaming.impl.inMemoryEventIdempotencyStorage
import com.bookk.core.data.eventstreaming.registerReceiver
import com.bookk.core.data.eventstreaming.send
import com.bookk.core.domain.datasource.transaction.mockedTransactionManager
import com.bookk.core.test.given
import com.bookk.core.test.runIntegrationTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.uuid.Uuid

internal class KafkaRebalanceTest {

    companion object {
        @JvmStatic
        @BeforeAll
        fun startBroker() {
            KafkaTestBroker.servers
        }
    }

    private class SutFixture {
        val topic = "rebalance.${Uuid.random()}"
        val consumerGroup = "$topic-group"
        val producer = KafkaEventProducer(KafkaTestBroker.servers, "rebalance-test", KafkaTestBroker.protoBuf)
        val eventIdempotencyStorage = inMemoryEventIdempotencyStorage()
        val published = mutableListOf<KeyedTestEvent>()
        val handledByFirst = ConcurrentLinkedQueue<KeyedTestEvent>()
        val handledBySecond = ConcurrentLinkedQueue<KeyedTestEvent>()
        val first = instance(handledByFirst)
        val second = instance(handledBySecond)

        init {
            KafkaTestBroker.createTopic(topic, partitions = 2)
            KafkaTestBroker.createTopic(DltRetry.dltTopic(topic, consumerGroup), partitions = 2)
        }

        fun handled(): List<KeyedTestEvent> {
            return handledByFirst + handledBySecond
        }

        suspend fun publishUntil(condition: () -> Boolean) {
            withTimeout(20.seconds) {
                while (!condition()) {
                    val sequence = published.size
                    val event = KeyedTestEvent(entityId = "entity-${sequence % 8}", sequence = sequence, topic = topic)
                    producer.send(event)
                    published += event
                    delay(20.milliseconds)
                }
            }
        }

        suspend fun awaitEverythingHandled() {
            withTimeout(20.seconds) { while (!handled().containsAll(published)) delay(50.milliseconds) }
        }

        private fun instance(handled: ConcurrentLinkedQueue<KeyedTestEvent>): KafkaEventConsumer {
            val transactionManager = mockedTransactionManager()
            val consumer = KafkaEventConsumer(
                servers = KafkaTestBroker.servers,
                consumerGroup = consumerGroup,
                eventIdempotencyStorage = eventIdempotencyStorage,
                protoBuf = KafkaTestBroker.protoBuf,
                dltProducer = producer,
                exhaustedEventDataSource = InMemoryExhaustedEventDataSource(transactionManager),
                transactionManager = transactionManager,
            )
            consumer.registerReceiver<KeyedTestEvent, String>(topic) { handled += it }
            return consumer
        }
    }

    @Test
    fun `should handle every event once while a partition moves to a second instance`() = runIntegrationTest {
        given()
        val fixture = SutFixture()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        whenn()
        withContext(Dispatchers.IO) {
            val first = fixture.first.start(scope)
            fixture.publishUntil { fixture.handledByFirst.isNotEmpty() }
            val second = fixture.second.start(scope)
            fixture.publishUntil { fixture.handledBySecond.isNotEmpty() }
            fixture.awaitEverythingHandled()
            first.cancelAndJoin()
            second.cancelAndJoin()
        }

        then()
        assertEquals(fixture.published, fixture.handled().sortedBy { it.sequence })
    }
}
