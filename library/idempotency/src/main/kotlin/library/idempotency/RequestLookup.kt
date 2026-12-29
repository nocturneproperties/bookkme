package library.idempotency

import com.bookk.core.domain.entity.SimpleServerError
import com.bookk.core.domain.hash.sha256Hex
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.isHandled
import io.ktor.server.request.httpMethod
import io.ktor.server.request.uri
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondText
import io.ktor.util.logging.KtorSimpleLogger
import io.ktor.util.logging.debug
import io.ktor.utils.io.toByteArray
import kotlinx.serialization.json.Json
import java.time.OffsetDateTime
import kotlin.uuid.Uuid

private val logger = KtorSimpleLogger("IdempotencyPlugin")

internal class RequestLookup(
    private val config: PluginConfiguration,
    private val responseRepository: IdempotentResponseRepository,
    private val callerIdentity: (ApplicationCall) -> String?,
) {
    suspend fun answerOrLock(call: ApplicationCall) {
        val request = readRequest(call) ?: return
        val record = responseRepository.getResponseOrLock(request.identity, request.idempotencyKey, request.lock)

        when {
            record == null -> passToRoute(call, request)
            record.requestHash != request.lock.requestHash -> refuseOtherBody(call)
            record.isInProgress -> refuseWhileRunning(call)
            else -> replayUnlessExpired(call, request, record)
        }
    }

    private suspend fun readRequest(call: ApplicationCall): IdempotentRequest? {
        if (call.isHandled || call.request.httpMethod !in config.idempotentHttpMethods) return null
        val idempotencyKey = call.request.headers[IDEMPOTENCY_KEY_HEADER]?.let(::IdempotencyKey) ?: return null
        val caller = callerIdentity(call) ?: return null

        logger.debug { "Idempotency key: $idempotencyKey" }
        val identity = "$caller ${call.request.httpMethod.value} ${call.request.uri}"
        val lock = IdempotencyLock(id = Uuid.random().toString(), requestHash = readBody(call).sha256Hex())
        return IdempotentRequest(identity, idempotencyKey, lock)
    }

    private suspend fun readBody(call: ApplicationCall): ByteArray {
        val body = call.request.receiveChannel().toByteArray()
        call.attributes.put(readBodyKey, body)
        return body
    }

    private fun passToRoute(call: ApplicationCall, request: IdempotentRequest) {
        call.attributes.put(lockedRequestKey, request)
    }

    private suspend fun refuseOtherBody(call: ApplicationCall) {
        call.respond(
            status = HttpStatusCode.UnprocessableEntity,
            message = SimpleServerError(
                errorCode = IdempotencyErrorCodes.IDEMPOTENCY_KEY_REUSED,
                message = "This Idempotency Key was already used with another request body",
            ),
        )
    }

    private suspend fun refuseWhileRunning(call: ApplicationCall) {
        call.respondText(
            text = "There is currently another in-progress request with this Idempotency Key.",
            contentType = ContentType.Text.Plain,
            status = HttpStatusCode.Conflict,
        )
    }

    private suspend fun replayUnlessExpired(
        call: ApplicationCall,
        request: IdempotentRequest,
        record: IdempotencyResponse,
    ) {
        val storedResponse = Json.decodeFromString<IdempotentResponse>(String(record.response))

        if (storedResponse.validUntil.isBefore(OffsetDateTime.now())) {
            passToRoute(call, request)
            announce(EventType.STORED_RESPONSE_EXPIRED, request)
        } else {
            replay(call, request, storedResponse)
            announce(EventType.STORED_RESPONSE_USED, request)
        }
    }

    private suspend fun replay(call: ApplicationCall, request: IdempotentRequest, storedResponse: IdempotentResponse) {
        logger.debug { "Returning stored response for idempotent request: ${request.idempotencyKey}" }
        val status = HttpStatusCode.fromValue(storedResponse.status)
        storedResponse.headers.forEach { (name, values) ->
            values.forEach { value -> call.response.headers.append(name, value) }
        }

        when (storedResponse.responseType) {
            SupportedResponseTypes.TextContent,
            SupportedResponseTypes.ReadChannelContent,
            SupportedResponseTypes.ByteArrayContent,
            -> {
                call.respondBytes(
                    bytes = storedResponse.content!!,
                    contentType = storedResponse.contentType?.let(ContentType::parse),
                    status = status,
                )
            }

            SupportedResponseTypes.HttpStatusCodeContent -> call.respond(status)
        }
    }

    private fun announce(eventType: EventType, request: IdempotentRequest) {
        config.eventListener?.onEvent(
            Event(eventType = eventType, resource = request.identity, idempotencyKey = request.idempotencyKey),
        )
    }

    private companion object {
        const val IDEMPOTENCY_KEY_HEADER = "Idempotency-Key"
    }
}
