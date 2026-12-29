package com.bookk.core.data.eventstreaming.impl

import com.bookk.core.data.eventstreaming.DataSubject
import com.bookk.core.data.eventstreaming.DltEvent
import com.bookk.core.data.eventstreaming.DltRetry
import com.bookk.core.data.eventstreaming.EventStreaming.Event
import com.bookk.core.data.eventstreaming.ExhaustedEvent
import com.bookk.core.data.eventstreaming.ExhaustedEventDataSource
import com.bookk.core.data.eventstreaming.Parked
import com.bookk.core.data.eventstreaming.ParkedPayload
import com.bookk.core.data.eventstreaming.dataSubjectOrNull
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.trace.Trace
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.uuid.Uuid

open class InMemoryExhaustedEventDataSource(
    private val transactionManager: TransactionManager,
    private val clock: Clock = Clock.System,
) : ExhaustedEventDataSource {
    private class Row(
        val id: Uuid,
        val dltEvent: DltEvent,
        val payload: ParkedPayload,
        val trace: Trace?,
        @Volatile var replayRequested: Boolean = false,
        @Volatile var nextAttemptAt: Instant? = null,
        @Volatile var parkedAt: Instant = Clock.System.now(),
        @Volatile var takenUntil: Instant? = null,
    ) {
        fun exhausted(): ExhaustedEvent {
            return ExhaustedEvent(
                id = id,
                originalTopic = dltEvent.originalTopic,
                payload = payload,
                delayedAttempts = dltEvent.delayedAttempts,
                parkedAt = parkedAt,
                trace = trace,
            )
        }

        fun isDue(now: Instant): Boolean {
            return replayRequested || nextAttemptAt?.let { it <= now } ?: false
        }

        fun isFree(now: Instant): Boolean {
            return takenUntil?.let { it < now } ?: true
        }
    }

    private val rows = ConcurrentLinkedQueue<Row>()
    private val erased = ConcurrentHashMap.newKeySet<DataSubject>()

    fun erase(subject: DataSubject) {
        erased += subject
    }

    override suspend fun save(event: Event<String>, dltEvent: DltEvent): Parked {
        requireTransaction()
        val nextAttemptAt = DltRetry.nextDelayedAttemptAt(dltEvent.delayedAttempts, clock.now())
        return store(dltEvent, event.dataSubjectOrNull(), nextAttemptAt)
    }

    override suspend fun saveUndecodable(dltEvent: DltEvent): Parked {
        requireTransaction()
        return store(dltEvent, dltEvent.dataSubject?.toDataSubject(), nextAttemptAt = null)
    }

    private suspend fun store(dltEvent: DltEvent, subject: DataSubject?, nextAttemptAt: Instant?): Parked {
        if (subject != null && subject in erased) return Parked.SubjectErased
        if (rows.none { it.dltEvent.idempotencyKey == dltEvent.idempotencyKey }) {
            rows += Row(
                id = Uuid.random(),
                dltEvent = dltEvent,
                payload = ParkedPayload.Readable(dltEvent.payload),
                trace = Trace.current(),
                nextAttemptAt = nextAttemptAt,
            )
        }
        return Parked.Stored
    }

    override suspend fun requestReplayOfGivenUp() {
        requireTransaction()
        rows.filter { it.nextAttemptAt == null }.forEach { it.replayRequested = true }
    }

    override suspend fun takeDue(now: Instant, until: Instant, limit: Int): List<ExhaustedEvent> {
        requireTransaction()
        return rows
            .filter { it.isDue(now) && it.isFree(now) }
            .take(limit)
            .onEach { it.takenUntil = until }
            .map { it.exhausted() }
    }

    override suspend fun renew(ids: List<Uuid>, expiringBefore: Instant, until: Instant) {
        requireTransaction()
        rows.filter { row -> row.id in ids && row.takenUntil?.let { it < expiringBefore } == true }
            .forEach { it.takenUntil = until }
    }

    override suspend fun release(ids: List<Uuid>) {
        requireTransaction()
        rows.filter { it.id in ids }.forEach { it.takenUntil = null }
    }

    override suspend fun delete(ids: List<Uuid>) {
        requireTransaction()
        rows.removeIf { it.id in ids }
    }

    override suspend fun giveUp(ids: List<Uuid>) {
        requireTransaction()
        rows.filter { it.id in ids }.forEach {
            it.replayRequested = false
            it.nextAttemptAt = null
            it.takenUntil = null
        }
    }

    override suspend fun countGivenUpByOriginalTopic(): Map<String, Long> {
        requireTransaction()
        return rows
            .filter { it.nextAttemptAt == null }
            .groupingBy { it.dltEvent.originalTopic }
            .eachCount()
            .mapValues { it.value.toLong() }
    }

    override suspend fun deleteParkedBefore(cutoff: Instant): Int {
        requireTransaction()
        val expired = rows.filter { it.parkedAt < cutoff }
        rows.removeAll(expired.toSet())
        return expired.size
    }

    fun park(
        dltEvent: DltEvent,
        replayRequested: Boolean = false,
        parkedAt: Instant = Clock.System.now(),
        payload: ParkedPayload = ParkedPayload.Readable(dltEvent.payload),
        nextAttemptAt: Instant? = null,
        trace: Trace? = null,
    ): ExhaustedEvent {
        val row = Row(
            id = Uuid.random(),
            dltEvent = dltEvent,
            payload = payload,
            trace = trace,
            replayRequested = replayRequested,
            parkedAt = parkedAt,
            nextAttemptAt = nextAttemptAt,
        )
        rows += row
        return row.exhausted()
    }

    fun findByOriginalTopic(originalTopic: String): List<DltEvent> {
        return rows.map { it.dltEvent }.filter { it.originalTopic == originalTopic }
    }

    fun nextAttemptsAt(originalTopic: String): List<Instant?> {
        return rows.filter { it.dltEvent.originalTopic == originalTopic }.map { it.nextAttemptAt }
    }

    fun parked(): List<ExhaustedEvent> {
        return rows.map { it.exhausted() }
    }

    fun replayRequested(): List<ExhaustedEvent> {
        return rows.filter { it.replayRequested }.map { it.exhausted() }
    }

    private suspend fun requireTransaction() {
        check(transactionManager.isInTransaction()) { "No transaction in context." }
    }
}

class FlakyExhaustedEventDataSource(
    private val failuresBeforeSuccess: Int,
    transactionManager: TransactionManager,
) : InMemoryExhaustedEventDataSource(transactionManager) {

    private val attempts = AtomicInteger(0)

    override suspend fun save(event: Event<String>, dltEvent: DltEvent): Parked {
        failAtFirst()
        return super.save(event, dltEvent)
    }

    override suspend fun saveUndecodable(dltEvent: DltEvent): Parked {
        failAtFirst()
        return super.saveUndecodable(dltEvent)
    }

    private fun failAtFirst() {
        if (attempts.getAndIncrement() < failuresBeforeSuccess) throw RuntimeException("simulated db failure")
    }
}
