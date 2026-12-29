package library.outbox.datasource

import kotlin.time.Instant

interface OutboxEventDataSource {
    suspend fun enqueue(topic: String, partitionKey: String?, payload: ByteArray, personalDataEncrypted: Boolean)
    suspend fun take(limit: Int, now: Instant, until: Instant): List<OutboxEvent>
    suspend fun renew(ids: List<Long>, expiringBefore: Instant, until: Instant)
    suspend fun release(ids: List<Long>)
    suspend fun delete(ids: List<Long>)
}
