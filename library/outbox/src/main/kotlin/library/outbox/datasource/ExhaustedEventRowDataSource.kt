package library.outbox.datasource

import com.bookk.core.data.eventstreaming.DltEvent
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal interface ExhaustedEventRowDataSource {
    suspend fun save(dltEvent: DltEvent, personalDataEncrypted: Boolean, nextAttemptAt: Instant?)
    suspend fun findByOriginalTopic(originalTopic: String): List<DltEvent>
    suspend fun requestReplayOfGivenUp()
    suspend fun lockDue(now: Instant, limit: Int): List<ExhaustedEventRow>
    suspend fun delete(ids: List<Uuid>)
    suspend fun giveUp(ids: List<Uuid>)
    suspend fun countGivenUpByOriginalTopic(): Map<String, Long>
    suspend fun deleteParkedBefore(cutoff: Instant): Int
}

internal data class ExhaustedEventRow(
    val id: Uuid,
    val event: DltEvent,
    val personalDataEncrypted: Boolean,
)
