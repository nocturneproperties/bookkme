package com.bookk.core.data.eventstreaming.impl

import com.bookk.core.coroutines.ticks
import com.bookk.core.data.eventstreaming.ExhaustedEvent
import com.bookk.core.data.eventstreaming.ExhaustedEventDataSource
import com.bookk.core.data.eventstreaming.ExhaustedEventReplayer
import com.bookk.core.data.eventstreaming.Publication
import com.bookk.core.data.eventstreaming.RunningPublications
import com.bookk.core.data.eventstreaming.RunningPublications.Finished
import com.bookk.core.data.eventstreaming.StandardEventConsumer
import com.bookk.core.data.eventstreaming.TakenMark
import com.bookk.core.domain.datasource.transaction.TransactionIsolation
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.entity.runSuspendCatching
import com.bookk.core.log.causeTypes
import com.bookk.core.trace.Trace
import io.ktor.util.logging.KtorSimpleLogger
import io.micrometer.core.instrument.MeterRegistry
import io.micrometer.core.instrument.MultiGauge
import io.micrometer.core.instrument.Tags
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.runningFold
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.uuid.Uuid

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
    private val publications = RunningPublications<Uuid>()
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
            it.causeTypes(),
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
                    it.causeTypes(),
                )
            }
    }

    private suspend fun replayDue() {
        do {
            val due = takeDue()
            val refused = replayAll(due)
            withTimeoutOrNull(SETTLE_WAIT) { publications.awaitFinished() }
            val undelivered = settle(refused)
        } while (due.size == batchSize && undelivered == 0)
    }

    private suspend fun takeDue(): List<ExhaustedEvent> {
        return transactionManager.transaction(TransactionIsolation.READ_COMMITTED) {
            val now = clock.now()
            val until = TakenMark.until(now)
            exhaustedEventDataSource.renew(publications.running(), TakenMark.renewedWhenExpiringBefore(now), until)
            exhaustedEventDataSource.takeDue(now, until, batchSize)
        }
            .onFailure { logReplayFailure(it) }
            .getOrDefault(emptyList())
    }

    private suspend fun replayAll(due: List<ExhaustedEvent>): List<ExhaustedEvent> {
        return due
            .filterNot { publications.isRunning(it.id) }
            .filterNot { withContext(traceOf(it)) { isReplayed(it) } }
    }

    private fun traceOf(event: ExhaustedEvent): Trace {
        return event.trace ?: Trace.start("event:${event.id}")
    }

    private suspend fun isReplayed(event: ExhaustedEvent): Boolean {
        val publication = runSuspendCatching { consumer.replay(event) }
            .onFailure { logReplayFailure(it) }
            .getOrDefault(Publication.Undelivered)
            ?: return false

        publications.start(event.id, publication)
        logger.info("Replaying a parked event, topic: {}, consumer group: {}", event.originalTopic, consumerGroup)
        return true
    }

    private suspend fun settle(refused: List<ExhaustedEvent>): Int {
        val finished = publications.finished()
        transactionManager.transaction(TransactionIsolation.READ_COMMITTED) {
            exhaustedEventDataSource.delete(finished.settled)
            exhaustedEventDataSource.release(finished.undelivered)
            exhaustedEventDataSource.giveUp(refused.map(ExhaustedEvent::id))
        }
            .onSuccess {
                publications.forget(finished)
                logSettled(finished, refused)
            }
            .onFailure { logReplayFailure(it) }
        return finished.undelivered.size
    }

    private suspend fun logSettled(finished: Finished<Uuid>, refused: List<ExhaustedEvent>) {
        if (finished.undelivered.isNotEmpty()) {
            logger.warn(
                "Could neither handle nor park {} replayed events of {}, retrying in {}",
                finished.undelivered.size,
                consumerGroup,
                interval,
            )
        }
        refused.forEach { withContext(traceOf(it)) { logRefused(it) } }
    }

    private fun logRefused(event: ExhaustedEvent) {
        logger.warn(
            "Cannot replay a parked event, kept in exhausted_event, id: {}, topic: {}, consumer group: {}",
            event.id,
            event.originalTopic,
            consumerGroup,
        )
    }

    private fun logReplayFailure(error: Throwable) {
        logger.error(
            "Failed to replay the events parked by {}, retrying in {}. Error: {}",
            consumerGroup,
            interval,
            error.causeTypes(),
        )
    }

    private suspend fun exportParkedEvents() {
        transactionManager.transaction { exhaustedEventDataSource.countGivenUpByOriginalTopic() }
            .onSuccess { counts ->
                parkedEvents.register(counts.map { (topic, count) -> parkedRow(topic, count) }, true)
            }
            .onFailure {
                logger.error("Failed to count the events parked by {}. Error: {}", consumerGroup, it.causeTypes())
            }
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
        private val SETTLE_WAIT = 10.seconds
        private const val CONSUMER_GROUP_TAG = "consumer_group"
        private const val TOPIC_TAG = "topic"
    }
}
