package library.outbox.datasource

import com.bookk.core.data.eventstreaming.DataSubject
import com.bookk.core.data.eventstreaming.DltEvent
import com.bookk.core.data.eventstreaming.DltRetry
import com.bookk.core.data.eventstreaming.EventStreaming.Event
import com.bookk.core.data.eventstreaming.ExhaustedEvent
import com.bookk.core.data.eventstreaming.ExhaustedEventDataSource
import com.bookk.core.data.eventstreaming.Parked
import com.bookk.core.data.eventstreaming.ParkedPayload
import com.bookk.core.data.eventstreaming.dataSubjectOrNull
import com.bookk.core.trace.Trace
import library.outbox.personal.PersonalDataCipher
import library.outbox.personal.StoredPayload
import library.outbox.personal.UnreadableSealedPayload
import library.outbox.personal.readablePayload
import library.outbox.personal.storedPayload
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class SealingExhaustedEventDataSource(
    private val rows: ExhaustedEventRowDataSource,
    private val personalDataCipher: PersonalDataCipher,
    private val clock: Clock = Clock.System,
) : ExhaustedEventDataSource {

    override suspend fun save(event: Event<String>, dltEvent: DltEvent): Parked {
        val nextAttemptAt = DltRetry.nextDelayedAttemptAt(dltEvent.delayedAttempts, clock.now())
        return store(dltEvent, event.dataSubjectOrNull(), nextAttemptAt)
    }

    override suspend fun saveUndecodable(dltEvent: DltEvent): Parked {
        return store(dltEvent, dltEvent.dataSubject?.toDataSubject(), nextAttemptAt = null)
    }

    private suspend fun store(dltEvent: DltEvent, subject: DataSubject?, nextAttemptAt: Instant?): Parked {
        val stored = personalDataCipher.storedPayload(dltEvent.originalTopic, subject, dltEvent.payload)
            ?: return Parked.SubjectErased
        rows.save(
            dltEvent = dltEvent.copy(payload = stored.payload),
            personalDataEncrypted = stored.personalDataEncrypted,
            nextAttemptAt = nextAttemptAt,
            trace = Trace.current(),
        )
        return Parked.Stored
    }

    override suspend fun takeDue(now: Instant, until: Instant, limit: Int): List<ExhaustedEvent> {
        return rows.takeDue(now, until, limit).map { row ->
            ExhaustedEvent(
                id = row.id,
                originalTopic = row.event.originalTopic,
                payload = parkedPayloadOf(row),
                delayedAttempts = row.event.delayedAttempts,
                parkedAt = row.event.occurredAt,
                trace = row.trace,
            )
        }
    }

    override suspend fun renew(ids: List<Uuid>, expiringBefore: Instant, until: Instant) {
        rows.renew(ids, expiringBefore, until)
    }

    override suspend fun release(ids: List<Uuid>) {
        rows.release(ids)
    }

    override suspend fun requestReplayOfGivenUp() {
        rows.requestReplayOfGivenUp()
    }

    override suspend fun delete(ids: List<Uuid>) {
        rows.delete(ids)
    }

    override suspend fun giveUp(ids: List<Uuid>) {
        rows.giveUp(ids)
    }

    override suspend fun countGivenUpByOriginalTopic(): Map<String, Long> {
        return rows.countGivenUpByOriginalTopic()
    }

    override suspend fun deleteParkedBefore(cutoff: Instant): Int {
        return rows.deleteParkedBefore(cutoff)
    }

    private suspend fun parkedPayloadOf(row: ExhaustedEventRow): ParkedPayload {
        val stored = StoredPayload(row.event.payload, row.personalDataEncrypted)
        val opened = try {
            personalDataCipher.readablePayload(row.event.originalTopic, stored)
        } catch (unreadable: UnreadableSealedPayload) {
            return ParkedPayload.Unreadable(unreadable.message.orEmpty())
        }
        if (opened == null) return ParkedPayload.SubjectErased
        return ParkedPayload.Readable(opened.payload)
    }
}
