package com.bookk.auth.domain.impl.event

import com.bookk.auth.domain.api.device.operation.DeleteReplacedDevice
import com.bookk.core.data.eventstreaming.impl.InMemoryExhaustedEventDataSource
import com.bookk.core.data.eventstreaming.impl.inMemoryEventIdempotencyStorage
import com.bookk.core.data.eventstreaming.impl.kafka.KafkaEventConsumer
import com.bookk.core.data.eventstreaming.impl.kafka.KafkaEventProducer
import com.bookk.core.data.eventstreaming.impl.kafka.KafkaTestBroker
import com.bookk.core.data.eventstreaming.impl.kafka.NoopProducer
import com.bookk.core.data.eventstreaming.send
import com.bookk.core.domain.datasource.transaction.mockedTransactionManager
import com.bookk.core.test.given
import com.bookk.core.test.runIntegrationTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.notifications.client.NotificationsEvent
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.withContext
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class AuthEventHandlerEventTest {

    companion object {
        @JvmStatic
        @BeforeAll
        fun startBroker() {
            KafkaTestBroker.servers
            KafkaTestBroker.createTopic(NotificationsEvent.DeviceReplaced.TOPIC, partitions = 3)
        }
    }

    private class SutFixture {
        val deleteReplacedDevice = mockk<DeleteReplacedDevice>()
        val transactionManager = mockedTransactionManager()
        val consumer = KafkaEventConsumer(
            servers = KafkaTestBroker.servers,
            consumerGroup = "auth-handler-${Uuid.random()}",
            eventIdempotencyStorage = inMemoryEventIdempotencyStorage(),
            protoBuf = KafkaTestBroker.protoBuf,
            dltProducer = NoopProducer(),
            exhaustedEventDataSource = InMemoryExhaustedEventDataSource(transactionManager),
            transactionManager = transactionManager,
        )
        val sut = AuthEventHandler(consumer, deleteReplacedDevice)
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        fun start() = sut.start(scope)

        fun stop() = scope.cancel()
    }

    private fun producer() = KafkaEventProducer(KafkaTestBroker.servers, "auth-handler-test", KafkaTestBroker.protoBuf)

    @Test
    fun `should delete the sign-in of a device that notifications found replaced`() = runIntegrationTest {
        given()
        val fixture = SutFixture()
        val authId = Uuid.random()
        val replaced = Uuid.random()
        val replacedAt = Instant.fromEpochMilliseconds(1_765_000_000_123)
        val arrived = CountDownLatch(1)
        coEvery { fixture.deleteReplacedDevice(authId, replaced, replacedAt) } answers {
            arrived.countDown()
            Result.success(Unit)
        }

        whenn()
        withContext(Dispatchers.IO) {
            fixture.start()
            producer().send(NotificationsEvent.DeviceReplaced(authId, replaced, Uuid.random(), replacedAt))
            arrived.await(20, TimeUnit.SECONDS)
        }
        fixture.stop()

        then()
        coVerify(exactly = 1) { fixture.deleteReplacedDevice(authId, replaced, replacedAt) }
    }
}
