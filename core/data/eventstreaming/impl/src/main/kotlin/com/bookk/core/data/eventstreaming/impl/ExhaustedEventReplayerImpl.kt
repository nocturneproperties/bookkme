package com.bookk.core.data.eventstreaming.impl

import com.bookk.core.coroutines.ticks
import com.bookk.core.data.eventstreaming.ExhaustedEvent
import com.bookk.core.data.eventstreaming.ExhaustedEventDataSource
import com.bookk.core.data.eventstreaming.ExhaustedEventReplayer
import com.bookk.core.data.eventstreaming.StandardEventConsumer
import com.bookk.core.domain.datasource.transaction.TransactionIsolation
import com.bookk.core.domain.datasource.transaction.TransactionManager
import io.ktor.util.logging.KtorSimpleLogger
import io.micrometer.core.instrument.MeterRegistry
import io.micrometer.core.instrument.MultiGauge
import io.micrometer.core.instrument.Tags
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.runningFold
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes

class ExhaustedEventReplayerImpl(
    private val consumer: StandardEventConsumer,
    private val exhaustedEventDataSource: ExhaustedEventDataSource,
    private val transactionManager: TransactionManager,
    meterRegistry: MeterRegistry,
    private val consumerGroup: String,
    private val interval: Duration = DEFAULT_INTERVAL,
    private val batchSize: Int = DEFAULT_BATCH_SIZE,
    private val retention: Duration = DEFAULT_RETENTION,
    private val clock: Clock = Clock.System,
) : ExhaustedEventReplayer {

    private val logger = KtorSimpleLogger("ExhaustedEventReplayer")
    private val parkedEvents = MultiGauge.builder(PARKED_EVENTS_METRIC)
        .description("Events given up after every delivery attempt and kept in exhausted_event")
        .register(meterRegistry)

    override fun start(scope: CoroutineScope): Job = ticks(interval)
        .runningFold(false) { parkedRequested, _ -> parkedRequested || requestReplayOfParked() }
        .drop(1)
        .onEach {
            deleteExpired()
            replayDue()
            exportParkedEvents()
        }
        .launchIn(scope)

    private suspend fun requestReplayOfParked(): Boolean = transactionManager.transaction {
        exhaustedEventDataSource.requestReplayOfGivenUp()
    }.onFailure {
        logger.error(
            "Failed to request a replay of the events parked by {}, retrying in {}. Error: {}",
            consumerGroup,
            interval,
            it.message,
        )
    }.isSuccess

    private suspend fun deleteExpired() {
        transactionManager.transaction { exhaustedEventDataSource.deleteParkedBefore(clock.now() - retention) }
            .onSuccess { deleted ->
                if (deleted > 0) {
                    logger.warn("Deleted {} events parked by {} for longer than {}", deleted, consumerGroup, retention)
                }
            }
            .onFailure {
                logger.error(
                    "Failed to delete the expired events parked by {}, retrying in {}. Error: {}",
                    consumerGroup,
                    interval,
                    it.message,
                )
            }
    }

    private suspend fun replayDue() {
        do {
            val locked = transactionManager.transaction(TransactionIsolation.READ_COMMITTED) { replayBatch() }
                .onFailure {
                    logger.error(
                        "Failed to replay the events parked by {}, retrying in {}. Error: {}",
                        consumerGroup,
                        interval,
                        it.message,
                    )
                }
                .getOrDefault(0)
        } while (locked == batchSize)
    }

    private suspend fun replayBatch(): Int {
        val due = exhaustedEventDataSource.lockDue(clock.now(), batchSize)
        val isReplayed = replayAtOnce(due)
        val (replayed, unreplayable) = due.partition(isReplayed::getValue)
        exhaustedEventDataSource.delete(replayed.map(ExhaustedEvent::id))
        exhaustedEventDataSource.giveUp(unreplayable.map(ExhaustedEvent::id))
        replayed.forEach {
            logger.info("Replayed a parked event, topic: {}, consumer group: {}", it.originalTopic, consumerGroup)
        }
        unreplayable.forEach {
            logger.warn(
                "Cannot replay a parked event, kept in exhausted_event, id: {}, topic: {}, consumer group: {}",
                it.id,
                it.originalTopic,
                consumerGroup,
            )
        }
        return due.size
    }

    private suspend fun replayAtOnce(events: List<ExhaustedEvent>): Map<ExhaustedEvent, Boolean> = coroutineScope {
        events
            .map { event -> async(start = CoroutineStart.UNDISPATCHED) { event to consumer.replay(event) } }
            .awaitAll()
            .toMap()
    }

    private suspend fun exportParkedEvents() {
        transactionManager.transaction { exhaustedEventDataSource.countGivenUpByOriginalTopic() }
            .onSuccess { counts ->
                parkedEvents.register(counts.map { (topic, count) -> parkedRow(topic, count) }, true)
            }
            .onFailure { logger.error("Failed to count the events parked by {}. Error: {}", consumerGroup, it.message) }
    }

    private fun parkedRow(topic: String, count: Long) = MultiGauge.Row.of(
        Tags.of(CONSUMER_GROUP_TAG, consumerGroup, TOPIC_TAG, topic),
        count,
    )

    companion object {
        val DEFAULT_INTERVAL = 1.minutes
        val DEFAULT_RETENTION = 30.days
        const val DEFAULT_BATCH_SIZE = 100
        const val PARKED_EVENTS_METRIC = "events.exhausted"
        private const val CONSUMER_GROUP_TAG = "consumer_group"
        private const val TOPIC_TAG = "topic"
    }
}
