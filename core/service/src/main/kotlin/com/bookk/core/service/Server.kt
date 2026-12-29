package com.bookk.core.service

import com.bookk.core.AppLevelConstants
import com.bookk.core.AppLevelConstants.SupportedSerializers
import com.bookk.core.data.repository.CacheIdempotentResponseRepository
import com.bookk.core.service.di.commonModule
import com.bookk.core.trace.TraceHeaders
import com.bookk.server.auth.client.AppPrincipal
import com.bookk.server.auth.client.authTokenValidator
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.serialization.kotlinx.protobuf.protobuf
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.install
import io.ktor.server.auth.Authentication
import io.ktor.server.auth.jwt.jwt
import io.ktor.server.auth.principal
import io.ktor.server.cio.CIO
import io.ktor.server.engine.connector
import io.ktor.server.engine.embeddedServer
import io.ktor.server.metrics.micrometer.MicrometerMetrics
import io.ktor.server.plugins.calllogging.CallLogging
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.server.resources.Resources
import io.ktor.server.response.respond
import io.ktor.server.routing.Routing
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.micrometer.core.instrument.MeterRegistry
import io.micrometer.core.instrument.distribution.DistributionStatisticConfig
import io.micrometer.prometheusmetrics.PrometheusConfig
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry
import kotlinx.serialization.json.Json
import kotlinx.serialization.protobuf.ProtoBuf
import library.idempotency.IdempotencyPlugin
import library.idempotency.IdempotentResponseRepository
import library.signing.TokenValidatorFactory
import library.signing.ValidationType
import library.signing.impl.di.tokenValidatorModule
import org.koin.core.module.Module
import org.koin.dsl.module
import org.koin.ktor.ext.get
import org.koin.ktor.plugin.Koin
import org.slf4j.event.Level
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.toJavaDuration

fun startServer(
    diModules: List<Module> = emptyList(),
    config: ServiceConfig = ServiceConfig(),
    modules: (Routing) -> Unit,
) {
    embeddedServer(
        factory = CIO,
        configure = {
            connector {
                port = AppLevelConstants.servicePort
            }
        },
        module = {
            installRequestTracing()
            val prometheusRegistry = PrometheusMeterRegistry(PrometheusConfig.DEFAULT)
            installRequestMetrics(prometheusRegistry)
            install(Koin) {
                modules(
                    *diModules.toTypedArray(),
                    commonModule(),
                    tokenValidatorModule(),
                    meterRegistryModule(prometheusRegistry),
                )
            }
            installRequestLogging()
            install(Resources)
            installIdempotency(get())
            installResponseSizeMetrics(prometheusRegistry)
            installAuthPlugin()
            routing {
                get(METRICS_PATH) {
                    call.respond(prometheusRegistry.scrape())
                }
                installSwagger(config)
                modules(this)
            }
        },
    ).start(wait = true)
}

private const val INTERNAL_CALLER = "internal"
private const val METRICS_PATH = "/metrics"

private val requestDurationBuckets = listOf(5, 10, 25, 50, 100, 250, 500, 1_000, 2_500, 5_000, 10_000)
    .map { millis -> millis.milliseconds.inWholeNanoseconds.toDouble() }
    .toDoubleArray()

internal fun Application.installRequestMetrics(registry: PrometheusMeterRegistry) {
    install(MicrometerMetrics) {
        this.registry = registry
        distributionStatisticConfig = DistributionStatisticConfig.builder()
            .serviceLevelObjectives(*requestDurationBuckets)
            .build()
    }
}

internal fun meterRegistryModule(registry: PrometheusMeterRegistry) = module {
    single<MeterRegistry> { registry }
}

internal fun Application.installRequestLogging() {
    install(CallLogging) {
        level = Level.INFO
        format { call ->
            val status = call.response.status()
            val httpMethod = call.request.httpMethod.value
            val path = call.request.path()
            val request = "[$status], $httpMethod $path"
            if (path == METRICS_PATH) request else "$request, by ${call.initiator()}"
        }
    }
}

internal fun Application.installIdempotency(responseRepository: IdempotentResponseRepository) {
    install(IdempotencyPlugin) {
        idempotentResponseRepository = responseRepository
        callerIdentity = { call -> idempotentCaller(call) }
        storedResponseTTL = CacheIdempotentResponseRepository.RESPONSE_TTL.toJavaDuration()
        headersOfEachAnswer = setOf(TraceHeaders.TRACE_ID)
        cleanUpWorkerEnabled = false // We use Redis expiration time for cache management
    }
}

private fun idempotentCaller(call: ApplicationCall): String? {
    return if (call.isInternal()) INTERNAL_CALLER else call.principal<AppPrincipal>()?.userId?.toString()
}

private fun Application.installAuthPlugin() {
    val validatorFactory: TokenValidatorFactory = get()
    install(Authentication) {
        jwt {
            challenge { _, _ ->
                call.respond(HttpStatusCode.Unauthorized, "Unauthorized")
            }
            verifier(validatorFactory.forType(ValidationType.AUTH_TOKEN).verifier)
            validate(authTokenValidator)
        }
    }
}

@Suppress("KotlinConstantConditions")
fun Routing.installNegotiation() {
    install(ContentNegotiation) {
        when (AppLevelConstants.SERIALIZER) {
            SupportedSerializers.JSON.STR -> {
                json(
                    Json {
                        prettyPrint = true
                        encodeDefaults = true
                        explicitNulls = false
                    },
                )
            }

            SupportedSerializers.PROTOBUF.STR -> {
                protobuf(ProtoBuf { encodeDefaults = true })
            }
        }
    }
}
