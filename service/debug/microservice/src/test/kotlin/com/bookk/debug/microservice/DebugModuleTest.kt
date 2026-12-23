package com.bookk.debug.microservice

import com.bookk.auth.domain.impl.di.AuthScope
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.debug.microservice.signin.SignInWithoutPasskey
import library.outbox.test.serviceScopeWithMockedInfrastructure
import org.junit.jupiter.api.Assertions.assertDoesNotThrow
import org.junit.jupiter.api.Test

internal class DebugModuleTest {

    @Test
    fun `should wire the sign-in without a passkey on top of auth`() = runUnitTest {
        given()
        val scope = serviceScopeWithMockedInfrastructure(AuthScope, debugModule(KEY_ENVIRONMENT::get))

        whenn()
        val resolve = { scope.get<SignInWithoutPasskey>() }

        then()
        assertDoesNotThrow(resolve)
    }

    private companion object {
        val KEY_ENVIRONMENT = mapOf(
            "APPLICATION_SUBJECT_MASTER_KEY" to "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=",
            "APPLICATION_BLIND_INDEX_KEY" to "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=",
        )
    }
}
