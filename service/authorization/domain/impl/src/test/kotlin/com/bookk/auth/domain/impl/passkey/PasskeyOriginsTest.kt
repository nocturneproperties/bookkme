package com.bookk.auth.domain.impl.passkey

import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

internal class PasskeyOriginsTest {

    @Test
    fun `should accept exactly the listed origins`() = runUnitTest {
        given()
        val environment = mapOf(
            "APPLICATION_DOMAIN_NAME" to "bookkme.com",
            "APPLICATION_PASSKEY_ORIGINS" to " https://app.bookkme.com, android:apk-key-hash:K_bH0FhX-hx ,",
        )

        whenn()
        val origins = PasskeyOrigins.from(environment::get)

        then()
        assertEquals(setOf("https://app.bookkme.com", "android:apk-key-hash:K_bH0FhX-hx"), origins.values)
    }

    @Test
    fun `should refuse to start without any origin and name the variable`() = runUnitTest {
        given()
        val environments = listOf(null, "", " , ").map { list -> { _: String -> list } }

        whenn()
        val refusals = environments.map { runCatching { requirePasskeyOrigins(it) }.exceptionOrNull() }

        then()
        refusals.forEach { refusal ->
            assertTrue(refusal is IllegalStateException)
            assertTrue("APPLICATION_PASSKEY_ORIGINS" in refusal?.message.orEmpty())
        }
    }
}
