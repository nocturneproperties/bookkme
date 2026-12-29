package library.idempotency

import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.Hook
import io.ktor.server.application.createApplicationPlugin
import io.ktor.server.application.hooks.ReceiveRequestBytes
import io.ktor.server.application.hooks.ResponseBodyReadyForSend
import io.ktor.server.auth.AuthenticationChecked
import io.ktor.server.routing.routing
import io.ktor.util.AttributeKey
import io.ktor.util.logging.KtorSimpleLogger
import io.ktor.utils.io.ByteReadChannel
import kotlinx.coroutines.CancellationException

private val logger = KtorSimpleLogger("IdempotencyPlugin")

val IdempotencyPlugin = createApplicationPlugin(
    name = "IdempotencyPlugin",
    createConfiguration = ::PluginConfiguration,
) {
    val responseRepository = requireNotNull(pluginConfig.idempotentResponseRepository) {
        "IdempotentResponseRepository must be provided"
    }
    val callerIdentity = requireNotNull(pluginConfig.callerIdentity) { "callerIdentity must be provided" }
    val requestLookup = RequestLookup(pluginConfig, responseRepository, callerIdentity)
    val responseKeeper = ResponseKeeper(pluginConfig, responseRepository)

    on(RoutedCallAuthenticated) { call ->
        reportFailure("Cannot look up the idempotency key", pluginConfig.failOnError) {
            requestLookup.answerOrLock(call)
        }
    }

    on(ReceiveRequestBytes) { call, body ->
        call.attributes.getOrNull(readBodyKey)?.let { ByteReadChannel(it) } ?: body
    }

    on(ResponseBodyReadyForSend) { call, content ->
        reportFailure("Cannot store the idempotent response", pluginConfig.failOnError) {
            responseKeeper.storeOrRelease(call, content)
        }
    }

    if (pluginConfig.cleanUpWorkerEnabled) {
        CleanUpWorker(
            scope = pluginConfig.cleanUpWorkerScope,
            jitter = pluginConfig.cleanUpWorkerJitter,
            interval = pluginConfig.cleanUpWorkerInterval,
            idempotentResponseRepository = responseRepository,
            storedResponseTTL = pluginConfig.storedResponseTTL,
        ).start()
    }
}

private object RoutedCallAuthenticated : Hook<suspend (ApplicationCall) -> Unit> {
    override fun install(pipeline: ApplicationCallPipeline, handler: suspend (ApplicationCall) -> Unit) {
        val application = pipeline as Application
        AuthenticationChecked.install(application.routing { }, handler)
    }
}

private suspend fun reportFailure(message: String, failOnError: Boolean, step: suspend () -> Unit) {
    try {
        step()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        logger.error("$message: $e")
        if (failOnError) throw e
    }
}

internal class IdempotentRequest(
    val identity: String,
    val idempotencyKey: IdempotencyKey,
    val lock: IdempotencyLock,
)

internal val readBodyKey = AttributeKey<ByteArray>("idempotentRequestBody")
internal val lockedRequestKey = AttributeKey<IdempotentRequest>("lockedIdempotentRequest")
internal val skippedResponseKey = AttributeKey<Unit>("skippedIdempotentResponse")

fun ApplicationCall.skipIdempotentResponse() {
    attributes.put(skippedResponseKey, Unit)
}
