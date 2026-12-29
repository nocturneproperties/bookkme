package library.idempotency

import kotlinx.serialization.Serializable
import java.time.OffsetDateTime

interface IdempotentResponseRepository {
    suspend fun getResponseOrLock(
        resource: String,
        idempotencyKey: IdempotencyKey,
        lock: IdempotencyLock,
    ): IdempotencyResponse?

    suspend fun storeResponse(
        resource: String,
        idempotencyKey: IdempotencyKey,
        requestHash: String,
        response: ByteArray,
    )

    suspend fun release(
        resource: String,
        idempotencyKey: IdempotencyKey,
        lock: IdempotencyLock,
    )

    suspend fun deleteExpiredResponses(lastValidDate: OffsetDateTime)
}

data class IdempotencyLock(
    val id: String,
    val requestHash: String,
)

@Suppress("ArrayInDataClass")
data class IdempotencyResponse(
    val isInProgress: Boolean,
    val requestHash: String,
    val response: ByteArray,
)

@JvmInline
value class IdempotencyKey(val value: String) {
    override fun toString(): String = value
}

@Suppress("ArrayInDataClass")
@Serializable
data class IdempotentResponse(
    val status: Int,
    val headers: Map<String, List<String>>,
    val responseType: SupportedResponseTypes,
    val contentType: String?,
    @Serializable(with = OffsetDateTimeSerializer::class)
    val createdAt: OffsetDateTime,
    @Serializable(with = OffsetDateTimeSerializer::class)
    val validUntil: OffsetDateTime,
    val content: ByteArray?,
)

enum class SupportedResponseTypes {
    TextContent,
    ByteArrayContent,
    ReadChannelContent,
    HttpStatusCodeContent,
}
