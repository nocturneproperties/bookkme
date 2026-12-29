package library.outbox.datasource

import com.bookk.core.data.eventstreaming.DltEvent
import com.bookk.core.trace.Trace
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal interface ExhaustedEventRowDataSource {
    suspend fun save(
        dltEvent: DltEvent,
        personalDataEncrypted: Boolean,
        nextAttemptAt: Instant?,
        trace: Trace? = null,
    )

    suspend fun findByOriginalTopic(originalTopic: String): List<DltEvent>
    suspend fun requestReplayOfGivenUp()
    suspend fun takeDue(now: Instant, until: Instant, limit: Int): List<ExhaustedEventRow>
    suspend fun renew(ids: List<Uuid>, expiringBefore: Instant, until: Instant)
    suspend fun release(ids: List<Uuid>)
    suspend fun delete(ids: List<Uuid>)
    suspend fun giveUp(ids: List<Uuid>)
    suspend fun countGivenUpByOriginalTopic(): Map<String, Long>
    suspend fun deleteParkedBefore(cutoff: Instant): Int
}

internal data class ExhaustedEventRow(
    val id: Uuid,
    val event: DltEvent,
    val personalDataEncrypted: Boolean,
    val trace: Trace?,
)
