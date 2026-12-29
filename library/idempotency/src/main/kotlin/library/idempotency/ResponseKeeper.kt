package library.idempotency

import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.content.TextContent
import io.ktor.server.application.ApplicationCall
import io.ktor.server.http.content.HttpStatusCodeContent
import io.ktor.util.logging.KtorSimpleLogger
import io.ktor.util.logging.debug
import io.ktor.util.toMap
import io.ktor.utils.io.toByteArray
import kotlinx.serialization.json.Json
import java.time.OffsetDateTime

private val logger = KtorSimpleLogger("IdempotencyPlugin")

internal class ResponseKeeper(
    private val config: PluginConfiguration,
    private val responseRepository: IdempotentResponseRepository,
) {
    suspend fun storeOrRelease(call: ApplicationCall, content: OutgoingContent) {
        val request = call.attributes.getOrNull(lockedRequestKey) ?: return
        val status = content.status ?: call.response.status() ?: HttpStatusCode.OK

        if (shouldRunAgain(call, status)) {
            responseRepository.release(request.identity, request.idempotencyKey, request.lock)
        } else {
            store(request, responseOf(call, content, status))
        }
    }

    private fun shouldRunAgain(call: ApplicationCall, status: HttpStatusCode): Boolean {
        val isSkipped = call.attributes.contains(skippedResponseKey)
        val isServerError = status.value >= HttpStatusCode.InternalServerError.value
        return isSkipped || isServerError || status in config.ignoreHttpStatusCodes
    }

    private suspend fun responseOf(
        call: ApplicationCall,
        content: OutgoingContent,
        status: HttpStatusCode,
    ): IdempotentResponse {
        val now = OffsetDateTime.now()
        return IdempotentResponse(
            status = status.value,
            headers = call.response.headers.allValues().toMap() - config.headersOfEachAnswer,
            responseType = typeOf(content),
            contentType = content.contentType?.toString(),
            content = bytesOf(content),
            createdAt = now,
            validUntil = now.plus(config.storedResponseTTL),
        )
    }

    private fun typeOf(content: OutgoingContent): SupportedResponseTypes {
        return when (content) {
            is TextContent -> SupportedResponseTypes.TextContent
            is OutgoingContent.ByteArrayContent -> SupportedResponseTypes.ByteArrayContent
            is HttpStatusCodeContent -> SupportedResponseTypes.HttpStatusCodeContent
            is OutgoingContent.ReadChannelContent -> SupportedResponseTypes.ReadChannelContent
            else -> throw Exception("Unsupported content type")
        }
    }

    private suspend fun bytesOf(content: OutgoingContent): ByteArray? {
        return when (content) {
            is OutgoingContent.ByteArrayContent -> content.bytes()
            is OutgoingContent.ReadChannelContent -> content.readFrom().toByteArray()
            else -> null
        }
    }

    private suspend fun store(request: IdempotentRequest, response: IdempotentResponse) {
        logger.debug { "Storing response for idempotent request: ${request.idempotencyKey}" }
        responseRepository.storeResponse(
            resource = request.identity,
            idempotencyKey = request.idempotencyKey,
            requestHash = request.lock.requestHash,
            response = Json.encodeToString(response).toByteArray(),
        )
    }
}
