package com.bookk.core.data.repository

import com.bookk.core.data.cache.CacheClient
import com.bookk.core.data.cache.deleteIfEquals
import com.bookk.core.data.cache.get
import com.bookk.core.data.cache.set
import com.bookk.core.data.cache.setIfAbsent
import kotlinx.serialization.Serializable
import library.idempotency.IdempotencyKey
import library.idempotency.IdempotencyLock
import library.idempotency.IdempotencyResponse
import library.idempotency.IdempotentResponseRepository
import java.time.OffsetDateTime
import kotlin.time.Duration.Companion.minutes

@Serializable
private class SerializableIdempotencyResponse(
    val isInProgress: Boolean,
    val requestHash: String,
    val response: ByteArray,
    val lockId: String = "",
)

class CacheIdempotentResponseRepository(
    private val cacheClient: CacheClient<String>,
) : IdempotentResponseRepository {

    override suspend fun getResponseOrLock(
        resource: String,
        idempotencyKey: IdempotencyKey,
        lock: IdempotencyLock,
    ): IdempotencyResponse? {
        val key = "$resource:$idempotencyKey"
        repeat(LOCK_ATTEMPTS) {
            if (cacheClient.setIfAbsent(key, inProgress(lock), LOCK_TTL)) return null
            val response: SerializableIdempotencyResponse = cacheClient.get(key) ?: return@repeat
            return IdempotencyResponse(
                isInProgress = response.isInProgress,
                requestHash = response.requestHash,
                response = response.response,
            )
        }
        return IdempotencyResponse(isInProgress = true, lock.requestHash, response = ByteArray(0))
    }

    override suspend fun storeResponse(
        resource: String,
        idempotencyKey: IdempotencyKey,
        requestHash: String,
        response: ByteArray,
    ) {
        val key = "$resource:$idempotencyKey"
        val value = SerializableIdempotencyResponse(isInProgress = false, requestHash, response)
        cacheClient.set(key, value, RESPONSE_TTL)
    }

    override suspend fun release(resource: String, idempotencyKey: IdempotencyKey, lock: IdempotencyLock) {
        val key = "$resource:$idempotencyKey"
        cacheClient.deleteIfEquals(key, inProgress(lock))
    }

    override suspend fun deleteExpiredResponses(lastValidDate: OffsetDateTime) {
        // Responses are deleted automatically
    }

    private fun inProgress(lock: IdempotencyLock): SerializableIdempotencyResponse {
        return SerializableIdempotencyResponse(isInProgress = true, lock.requestHash, ByteArray(0), lock.id)
    }

    companion object {
        val RESPONSE_TTL = 5.minutes
        private val LOCK_TTL = 3.minutes
        private const val LOCK_ATTEMPTS = 3
    }
}
