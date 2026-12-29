package library.outbox

import com.bookk.core.data.eventstreaming.EventRelay
import com.bookk.core.data.eventstreaming.EventStreaming
import com.bookk.core.data.eventstreaming.EventStreaming.RawRecord
import com.bookk.core.data.eventstreaming.Publication
import com.bookk.core.data.eventstreaming.RunningPublications
import com.bookk.core.data.eventstreaming.RunningPublications.Finished
import com.bookk.core.data.eventstreaming.TakenMark
import com.bookk.core.domain.datasource.transaction.TransactionIsolation
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.transactionOrThrow
import com.bookk.core.domain.entity.runSuspendCatching
import com.bookk.core.log.causeTypes
import com.bookk.core.trace.Trace
import io.ktor.util.logging.KtorSimpleLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import library.outbox.datasource.OutboxEvent
import library.outbox.datasource.OutboxEventDataSource
import library.outbox.personal.PersonalDataCipher
import library.outbox.personal.StoredPayload
import library.outbox.personal.UnreadableSealedPayload
import library.outbox.personal.readablePayload
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

class OutboxRelay(
    private val outboxEventDataSource: OutboxEventDataSource,
    private val transactionManager: TransactionManager,
    private val rawProducer: EventStreaming.RawProducer<String>,
    private val personalDataCipher: PersonalDataCipher,
    private val batchSize: Int = DEFAULT_BATCH_SIZE,
    private val idleDelay: Duration = DEFAULT_IDLE_DELAY,
    private val maxRunning: Int = DEFAULT_MAX_RUNNING,
    private val clock: Clock = Clock.System,
) : EventRelay {

    private val logger = KtorSimpleLogger("OutboxRelay")
    private val publications = RunningPublications<Long>()

    override fun start(scope: CoroutineScope) {
        scope.launch {
            while (isActive) {
                val taken = relayBatchOrZero()
                if (isDrained(taken)) delay(idleDelay)
            }
        }
    }

    suspend fun relayBatch(): Result<Int> = runSuspendCatching {
        val finished = publications.finished()
        val batch = transactionManager.transactionOrThrow(TransactionIsolation.READ_COMMITTED) {
            settle(finished)
            takeBatch()
        }
        publications.forget(finished)
        publish(batch.recordsById)
        batch.size
    }

    private suspend fun settle(finished: Finished<Long>) {
        outboxEventDataSource.delete(finished.settled)
        outboxEventDataSource.release(finished.undelivered)
        logUndelivered(finished.undelivered.size)
    }

    private fun logUndelivered(count: Int) {
        if (count > 0) logger.warn("Delivering {} outbox events again, since nobody could settle them", count)
    }

    private suspend fun takeBatch(): TakenBatch {
        val now = clock.now()
        val until = TakenMark.until(now)
        val running = publications.running()
        outboxEventDataSource.renew(running, TakenMark.renewedWhenExpiringBefore(now), until)
        val taken = outboxEventDataSource.take(minOf(batchSize, maxRunning - running.size), now, until)
        val recordsById = taken
            .filterNot { publications.isRunning(it.id) }
            .associate { event -> event.id to withContext(event.traceOrNew()) { event.toPublishedRecord() } }

        deleteUnsendable(recordsById)
        return TakenBatch(size = taken.size, recordsById = recordsById.filterValuesNotNull())
    }

    private suspend fun deleteUnsendable(recordsById: Map<Long, RawRecord<String>?>) {
        outboxEventDataSource.delete(recordsById.filterValues { it == null }.keys.toList())
    }

    private suspend fun publish(recordsById: Map<Long, RawRecord<String>>) {
        val published = runSuspendCatching { rawProducer.publishAll(recordsById.values.toList()) }
            .onFailure { recordsById.keys.forEach { id -> publications.start(id, Publication.Undelivered) } }
            .getOrThrow()
        recordsById.entries.zip(published).forEach { (sent, publication) ->
            withContext(sent.value.trace ?: EmptyCoroutineContext) {
                track(sent.key, sent.value.topic, publication)
            }
        }
    }

    private fun track(id: Long, topic: String, publication: Publication) {
        if (publication is Publication.Rejected) {
            logRejected(id, topic, publication.error)
        } else {
            publications.start(id, publication)
            logger.info("Sent outbox event {}, id {}", topic, id)
        }
    }

    private fun logRejected(id: Long, topic: String, error: Throwable) {
        logger.error(
            "Could not send outbox event {}, id {}, trying again within {}. Error: {}",
            topic,
            id,
            TakenMark.DURATION,
            error.causeTypes(),
        )
    }

    private suspend fun relayBatchOrZero(): Int = relayBatch()
        .onFailure {
            logger.error("Failed to relay outbox events, retrying in {}. Error: {}", idleDelay, it.causeTypes())
        }
        .getOrDefault(0)

    private fun isDrained(taken: Int) = taken < batchSize

    private suspend fun OutboxEvent.toPublishedRecord(): RawRecord<String>? {
        val opened = try {
            personalDataCipher.readablePayload(topic, StoredPayload(payload, personalDataEncrypted))
        } catch (unreadable: UnreadableSealedPayload) {
            logger.error("Dropped unreadable outbox event {}, id {}. Error: {}", topic, id, unreadable.message)
            return null
        }
        if (opened == null) {
            logger.info("Dropped outbox event {}, id {}, because its data subject was erased", topic, id)
            return null
        }
        return RawRecord(topic, partitionKey, opened.payload, opened.dataSubject, Trace.current())
    }

    private fun OutboxEvent.traceOrNew(): Trace {
        return trace ?: Trace.start("event:outbox-$id")
    }

    private class TakenBatch(val size: Int, val recordsById: Map<Long, RawRecord<String>>)

    companion object {
        const val DEFAULT_BATCH_SIZE = 100
        const val DEFAULT_MAX_RUNNING = 1_000
        val DEFAULT_IDLE_DELAY = 500.milliseconds
    }
}

private fun Map<Long, RawRecord<String>?>.filterValuesNotNull(): Map<Long, RawRecord<String>> {
    return mapNotNull { (id, record) -> record?.let { id to it } }.toMap()
}
