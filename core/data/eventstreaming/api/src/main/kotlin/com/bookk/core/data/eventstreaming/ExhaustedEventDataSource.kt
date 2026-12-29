package com.bookk.core.data.eventstreaming

import com.bookk.core.data.eventstreaming.EventStreaming.Event
import kotlin.time.Instant
import kotlin.uuid.Uuid

interface ExhaustedEventDataSource {
    suspend fun save(event: Event<String>, dltEvent: DltEvent): Parked
    suspend fun saveUndecodable(dltEvent: DltEvent): Parked
    suspend fun requestReplayOfGivenUp()
    suspend fun takeDue(now: Instant, until: Instant, limit: Int): List<ExhaustedEvent>
    suspend fun renew(ids: List<Uuid>, expiringBefore: Instant, until: Instant)
    suspend fun release(ids: List<Uuid>)
    suspend fun delete(ids: List<Uuid>)
    suspend fun giveUp(ids: List<Uuid>)
    suspend fun countGivenUpByOriginalTopic(): Map<String, Long>
    suspend fun deleteParkedBefore(cutoff: Instant): Int
}

sealed interface Parked {
    data object Stored : Parked

    data object SubjectErased : Parked
}
