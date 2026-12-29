package com.bookk.notifications.microservice

import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.google.auth.oauth2.AccessToken
import com.google.auth.oauth2.GoogleCredentials
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

internal class FirebaseOptionsTest {

    @Test
    fun `should limit how long a push request may take`() = runUnitTest {
        given()
        val credentials = GoogleCredentials.create(AccessToken("token", null))

        whenn()
        val options = firebaseOptions(credentials)

        then()
        assertEquals(10_000, options.connectTimeout)
        assertEquals(10_000, options.readTimeout)
    }
}
