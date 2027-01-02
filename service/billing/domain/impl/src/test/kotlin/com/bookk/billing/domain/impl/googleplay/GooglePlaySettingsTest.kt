package com.bookk.billing.domain.impl.googleplay

import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import kotlin.io.path.writeText

internal class GooglePlaySettingsTest {

    @Test
    fun `should read the settings`() = runUnitTest {
        given()
        val environment = GooglePlayTestSettings.ENVIRONMENT

        whenn()
        val settings = googlePlaySettings(environment::get)

        then()
        assertEquals(GooglePlayTestSettings.PACKAGE_NAME, settings?.packageName)
        assertEquals("billing@example.iam.gserviceaccount.com", settings?.serviceAccount?.clientEmail)
    }

    @Test
    fun `should read the service account from a secret file`() = runUnitTest {
        given()
        val file = Files.createTempFile("account", ".json").apply { writeText(GooglePlayTestSettings.SERVICE_ACCOUNT) }
        val environment = GooglePlayTestSettings.ENVIRONMENT - SERVICE_ACCOUNT + ("${SERVICE_ACCOUNT}_FILE" to "$file")

        whenn()
        val settings = googlePlaySettings(environment::get)

        then()
        assertNotNull(settings)
    }

    @Test
    fun `should leave Google Play off when nothing is set or every value is blank`() = runUnitTest {
        given()
        val environments = listOf(emptyMap(), GooglePlayTestSettings.ENVIRONMENT.mapValues { " " })

        whenn()
        val settings = environments.map { googlePlaySettings(it::get) }

        then()
        assertEquals(listOf(null, null), settings)
    }

    @Test
    fun `should name the missing setting when only some are given`() = runUnitTest {
        given()
        val names = GooglePlayTestSettings.ENVIRONMENT.keys

        whenn()
        val errors = names.associateWith { missing ->
            val environment = GooglePlayTestSettings.ENVIRONMENT - missing
            runCatching { googlePlaySettings(environment::get) }.exceptionOrNull()?.message.orEmpty()
        }

        then()
        errors.forEach { (missing, message) -> assertTrue(message.endsWith("missing: $missing")) }
    }

    @Test
    fun `should refuse a service account that is not one without repeating it`() = runUnitTest {
        given()
        val environment = GooglePlayTestSettings.ENVIRONMENT + (SERVICE_ACCOUNT to """{"type":"my-secret"}""")

        whenn()
        val error = runCatching { googlePlaySettings(environment::get) }.exceptionOrNull()

        then()
        assertTrue(SERVICE_ACCOUNT in error?.message.orEmpty())
        assertFalse("my-secret" in error?.stackTraceToString().orEmpty())
    }

    private companion object {
        const val SERVICE_ACCOUNT = "APPLICATION_GOOGLE_PLAY_SERVICE_ACCOUNT"
    }
}
