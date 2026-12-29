package com.bookk.core.data.eventstreaming.impl.kafka

import com.bookk.core.collections.forEachReturning
import com.bookk.core.collections.onNotEmpty
import com.bookk.core.data.eventstreaming.DltRetry
import com.bookk.core.data.eventstreaming.EventIdempotencyStorage
import com.bookk.core.data.eventstreaming.EventStreaming
import com.bookk.core.data.eventstreaming.EventStreaming.Event
import com.bookk.core.data.eventstreaming.ExhaustedEvent
import com.bookk.core.data.eventstreaming.ExhaustedEventDataSource
import com.bookk.core.data.eventstreaming.Publication
import com.bookk.core.data.eventstreaming.impl.IdempotentDelivery
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.entity.runCatchingUnlessCancelled
import com.bookk.core.log.causeTypes
import com.bookk.core.trace.Trace
import io.ktor.util.collections.ConcurrentMap
import io.ktor.util.logging.KtorSimpleLogger
import io.ktor.util.logging.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.protobuf.ProtoBuf
import org.apache.kafka.clients.consumer.CloseOptions
import org.apache.kafka.clients.consumer.Consumer
import org.apache.kafka.clients.consumer.ConsumerConfig
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.apache.kafka.clients.consumer.ConsumerRecords
import org.apache.kafka.clients.consumer.KafkaConsumer
import org.apache.kafka.clients.consumer.OffsetAndMetadata
import org.apache.kafka.common.TopicPartition
import org.apache.kafka.common.serialization.ByteArrayDeserializer
import org.apache.kafka.common.serialization.StringDeserializer
import java.time.Duration
import kotlin.reflect.KType
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

class KafkaEventConsumer internal constructor(
    private val consumer: Consumer<String, ByteArray>,
    private val consumerGroup: String,
    eventIdempotencyStorage: EventIdempotencyStorage,
    private val protoBuf: ProtoBuf,
    private val dltProducer: EventStreaming.Producer<String>,
    private val exhaustedEventDataSource: ExhaustedEventDataSource,
    private val transactionManager: TransactionManager,
    private val maxAttempts: Int = DltRetry.DEFAULT_MAX_ATTEMPTS,
    private val timeSource: TimeSource = TimeSource.Monotonic,
) : EventStreaming.Consumer<String> {

    constructor(
        servers: List<String>,
        consumerGroup: String,
        eventIdempotencyStorage: EventIdempotencyStorage,
        protoBuf: ProtoBuf,
        dltProducer: EventStreaming.Producer<String>,
        exhaustedEventDataSource: ExhaustedEventDataSource,
        transactionManager: TransactionManager,
        maxAttempts: Int = DltRetry.DEFAULT_MAX_ATTEMPTS,
    ) : this(
        consumer = KafkaConsumer(
            mapOf<String, Any>(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG to servers.joinToString { it },
                ConsumerConfig.GROUP_ID_CONFIG to consumerGroup,
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG to "earliest",
                ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG to "false",
            ),
            StringDeserializer(),
            ByteArrayDeserializer(),
        ),
        consumerGroup = consumerGroup,
        eventIdempotencyStorage = eventIdempotencyStorage,
        protoBuf = protoBuf,
        dltProducer = dltProducer,
        exhaustedEventDataSource = exhaustedEventDataSource,
        transactionManager = transactionManager,
        maxAttempts = maxAttempts,
    )

    private val logger = KtorSimpleLogger("KafkaEventConsumer")
    private val idempotentDelivery = IdempotentDelivery(consumerGroup, eventIdempotencyStorage, logger)
    private val receivers = ConcurrentMap<String, KafkaEventReceiver<*>>()
    private val replayer = KafkaEventReplayer(receivers, dltProducer, logger)

    override fun <T : Event<String>> registerReceiver(
        topic: String,
        type: KType,
        onEvent: suspend (T) -> Unit,
    ): EventStreaming.Consumer<String> {
        receivers[topic] = KafkaEventReceiver(
            topic = topic,
            dltTopic = DltRetry.dltTopic(topic, consumerGroup),
            type = type,
            onEvent = onEvent,
            protoBuf = protoBuf,
            idempotentDelivery = idempotentDelivery,
            dltProducer = dltProducer,
            exhaustedEventDataSource = exhaustedEventDataSource,
            transactionManager = transactionManager,
            maxAttempts = maxAttempts,
            logger = logger,
        )
        return this
    }

    override fun start(scope: CoroutineScope): Job {
        consumer.subscribe(receivers.values.flatMap { listOf(it.topic, it.dltTopic) })
        return scope.launch {
            try {
                while (isActive) consumeNextBatch()
            } finally {
                consumer.close(CloseOptions.timeout(CLOSE_TIMEOUT))
            }
        }
    }

    override suspend fun replay(parked: ExhaustedEvent): Publication? {
        return replayer.replay(parked)
    }

    private suspend fun consumeNextBatch() {
        runCatchingUnlessCancelled {
            val records = consumer.poll(POLL_TIMEOUT)
            if (!records.isEmpty) settle(records)
        }.onFailure { error ->
            logger.error("Failed to consume events of {}, retrying in {}", consumerGroup, RETRY_DELAY, error)
            delay(RETRY_DELAY)
        }
    }

    private suspend fun settle(records: ConsumerRecords<String, ByteArray>) {
        val deadline = timeSource.markNow() + MAX_BATCH_TIME
        val progress = coroutineScope {
            records.partitions()
                .map { partition -> async { processPartition(partition, records.records(partition), deadline) } }
                .awaitAll()
        }
        progress
            .filterNot { it.isComplete }
            .forEachReturning { consumer.seek(it.partition, it.nextOffset) }
            .also {
                val offsets = progress.associate { it.partition to OffsetAndMetadata(it.nextOffset) }
                consumer.commitSync(offsets)
            }
            .onNotEmpty { delay(RETRY_DELAY) }
    }

    private suspend fun processPartition(
        partition: TopicPartition,
        records: List<ConsumerRecord<String, ByteArray>>,
        deadline: TimeMark,
    ): PartitionProgress {
        records.forEach { record ->
            val isSettled = deadline.hasNotPassedNow() && withContext(traceOf(record)) { isSettled(record) }
            if (!isSettled) return PartitionProgress(partition, nextOffset = record.offset(), isComplete = false)
        }
        return PartitionProgress(partition, nextOffset = records.last().offset() + 1, isComplete = true)
    }

    private fun traceOf(record: ConsumerRecord<String, ByteArray>): Trace {
        return record.headers().trace()
            ?: Trace.start("event:${record.topic()}-${record.partition()}-${record.offset()}")
    }

    private suspend fun isSettled(record: ConsumerRecord<String, ByteArray>): Boolean {
        return runCatchingUnlessCancelled { receiverOf(record.topic())?.receive(record) }
            .onFailure { error -> logger.logUnsettled(record, error) }
            .isSuccess
    }

    private fun receiverOf(topic: String): KafkaEventReceiver<*>? {
        return receivers.values.find { topic == it.topic || topic == it.dltTopic }
    }

    private fun Logger.logUnsettled(record: ConsumerRecord<String, ByteArray>, error: Throwable) {
        error(
            "Could neither handle nor hand over an event, delivering it again in {}, topic: {}, offset: {}. Error: {}",
            RETRY_DELAY,
            record.topic(),
            record.offset(),
            error.causeTypes(),
        )
    }

    private class PartitionProgress(
        val partition: TopicPartition,
        val nextOffset: Long,
        val isComplete: Boolean,
    )

    private companion object {
        val POLL_TIMEOUT: Duration = Duration.ofSeconds(1)
        val CLOSE_TIMEOUT: Duration = Duration.ofSeconds(5)
        val RETRY_DELAY = 1.seconds
        val MAX_BATCH_TIME = 1.minutes
    }
}
