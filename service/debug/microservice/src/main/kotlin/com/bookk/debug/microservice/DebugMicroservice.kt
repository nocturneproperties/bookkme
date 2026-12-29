package com.bookk.debug.microservice

import com.bookk.auth.data.di.authDataModule
import com.bookk.auth.domain.api.AUTH_SERVICE_NAME
import com.bookk.auth.domain.impl.di.AuthScope
import com.bookk.auth.domain.impl.di.authDomainModule
import com.bookk.core.data.cache.impl.di.cacheModule
import com.bookk.core.service.di.installServiceScope
import com.bookk.core.service.installNegotiation
import com.bookk.core.service.startServer
import com.bookk.debug.microservice.route.signIn
import com.bookk.debug.microservice.signin.SignInWithoutPasskey
import com.bookk.debug.microservice.signin.SignInWithoutPasskeyImpl
import io.ktor.server.routing.application
import library.outbox.di.outboxModule
import library.signing.impl.di.signingModule
import org.koin.core.module.Module
import org.koin.core.module.dsl.scopedOf
import org.koin.dsl.bind
import org.koin.dsl.module

fun debugModule(environment: (String) -> String? = System::getenv): Module {
    return module {
        includes(
            authDomainModule(environment),
            authDataModule(environment),
            signingModule(AuthScope),
            outboxModule(AuthScope, AUTH_SERVICE_NAME),
            cacheModule(),
        )
        scope(AuthScope) {
            scopedOf(::SignInWithoutPasskeyImpl) bind SignInWithoutPasskey::class
        }
    }
}

fun main() {
    startServer(diModules = listOf(debugModule())) { routing ->
        routing.application.installServiceScope(AuthScope)
        with(routing) {
            installNegotiation()
            signIn()
        }
    }
}
