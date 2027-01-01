package com.bookk.billing.domain.impl.appstore

import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import kotlin.io.path.writeText

internal class AppStoreSettingsTest {

    @Test
    fun `should read the settings`() = runUnitTest {
        given()
        val environment = AppStoreTestSettings.ENVIRONMENT

        whenn()
        val settings = appStoreSettings(environment::get)

        then()
        assertEquals(AppStoreTestSettings.BUNDLE_ID, settings?.bundleId)
        assertEquals(1234567890, settings?.appId)
    }

    @Test
    fun `should read the private key from a secret file`() = runUnitTest {
        given()
        val file = Files.createTempFile("key", ".p8").apply { writeText(AppStoreTestSettings.PRIVATE_KEY + "\n") }
        val environment = AppStoreTestSettings.ENVIRONMENT - PRIVATE_KEY + ("${PRIVATE_KEY}_FILE" to "$file")

        whenn()
        val settings = appStoreSettings(environment::get)

        then()
        assertNotNull(settings)
    }

    @Test
    fun `should read the private key from one line`() = runUnitTest {
        given()
        val oneLine = AppStoreTestSettings.PRIVATE_KEY.replace("\n", "")
        val environment = AppStoreTestSettings.ENVIRONMENT + (PRIVATE_KEY to oneLine)

        whenn()
        val settings = appStoreSettings(environment::get)

        then()
        assertNotNull(settings)
    }

    @Test
    fun `should leave the App Store off when nothing is set or every value is blank`() = runUnitTest {
        given()
        val environments = listOf(emptyMap(), AppStoreTestSettings.ENVIRONMENT.mapValues { " " })

        whenn()
        val settings = environments.map { appStoreSettings(it::get) }

        then()
        settings.forEach { assertNull(it) }
    }

    @Test
    fun `should name every missing setting when only some are set`() = runUnitTest {
        given()
        val environment = AppStoreTestSettings.ENVIRONMENT - PRIVATE_KEY + (APP_ID to "")

        whenn()
        val message = runCatching { appStoreSettings(environment::get) }.exceptionOrNull()?.message.orEmpty()

        then()
        assertTrue(PRIVATE_KEY in message)
        assertTrue(APP_ID in message)
        assertFalse("APPLICATION_APP_STORE_BUNDLE_ID" in message)
    }

    @Test
    fun `should refuse an app id or a private key it can't use without showing the key`() = runUnitTest {
        given()
        val environments = listOf(APP_ID to "me.bookk.ios", PRIVATE_KEY to "not-a-private-key").map {
            AppStoreTestSettings.ENVIRONMENT + it
        }

        whenn()
        val failures = environments.map { runCatching { appStoreSettings(it::get) }.exceptionOrNull() }

        then()
        assertEquals("$APP_ID must be the app's numeric Apple ID", failures.first()?.message)
        assertEquals("$PRIVATE_KEY is not a private key from App Store Connect", failures.last()?.message)
        assertNull(failures.last()?.cause)
    }

    private companion object {
        const val APP_ID = "APPLICATION_APP_STORE_APP_ID"
        const val PRIVATE_KEY = "APPLICATION_APP_STORE_PRIVATE_KEY"
    }
}
