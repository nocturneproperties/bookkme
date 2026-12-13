package com.bookk.appointments.domain.api.entity

import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.io.encoding.Base64
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class AnalyticsSyncTokenTest {

    @Test
    fun `should decode the token it encoded`() = runUnitTest {
        given()
        val token = AnalyticsSyncToken(
            issuedAt = Instant.fromEpochSeconds(1_800_000_000, 123_456_000),
            businessId = Uuid.random(),
            employeeUserId = Uuid.random(),
        )

        whenn()
        val decoded = AnalyticsSyncToken.decodeOrNull(token.encode())

        then()
        assertEquals(token, decoded)
    }

    @Test
    fun `should encode a token that is safe in a query string`() = runUnitTest {
        given()
        val token = AnalyticsSyncToken.stub(issuedAt = Instant.fromEpochSeconds(1_800_000_000))

        whenn()
        val encoded = token.encode()

        then()
        assertFalse(encoded.any { it == '+' || it == '/' || it == '=' })
    }

    @Test
    fun `should not decode text that is not base64`() = runUnitTest {
        given()
        val text = "not a token!"

        whenn()
        val decoded = AnalyticsSyncToken.decodeOrNull(text)

        then()
        assertNull(decoded)
    }

    @Test
    fun `should not decode base64 that does not hold a token`() = runUnitTest {
        given()
        val text = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT).encode(byteArrayOf(1, 2, 3, 4, 5))

        whenn()
        val decoded = AnalyticsSyncToken.decodeOrNull(text)

        then()
        assertNull(decoded)
    }

    @Test
    fun `should not decode an empty token`() = runUnitTest {
        given()
        val text = ""

        whenn()
        val decoded = AnalyticsSyncToken.decodeOrNull(text)

        then()
        assertNull(decoded)
    }

    @Test
    fun `should not decode text longer than any token the server encodes`() = runUnitTest {
        given()
        val text = "A".repeat(AnalyticsSyncToken.MAX_LENGTH + 1)

        whenn()
        val decoded = AnalyticsSyncToken.decodeOrNull(text)

        then()
        assertNull(decoded)
    }

    @Test
    fun `should decode an owner's token without an employee`() = runUnitTest {
        given()
        val token = AnalyticsSyncToken.stub(employeeUserId = null)

        whenn()
        val decoded = AnalyticsSyncToken.decodeOrNull(token.encode())

        then()
        assertEquals(token, decoded)
    }

    @Test
    fun `should be for the business and scope it was issued for`() = runUnitTest {
        given()
        val businessId = Uuid.random()
        val employeeUserId = Uuid.random()
        val token = AnalyticsSyncToken.stub(businessId = businessId, employeeUserId = employeeUserId)

        whenn()
        val isFor = token.isFor(businessId, employeeUserId)

        then()
        assertTrue(isFor)
    }

    @Test
    fun `should not be for another business or another scope`() = runUnitTest {
        given()
        val businessId = Uuid.random()
        val employeeUserId = Uuid.random()
        val token = AnalyticsSyncToken.stub(businessId = businessId, employeeUserId = employeeUserId)

        whenn()
        val otherBusiness = token.isFor(Uuid.random(), employeeUserId)
        val ownerScope = token.isFor(businessId, null)
        val otherEmployee = token.isFor(businessId, Uuid.random())

        then()
        assertFalse(otherBusiness)
        assertFalse(ownerScope)
        assertFalse(otherEmployee)
    }
}
