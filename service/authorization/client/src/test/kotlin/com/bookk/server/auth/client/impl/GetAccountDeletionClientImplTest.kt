package com.bookk.server.auth.client.impl

import com.bookk.core.client.internalHttpClient
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.server.auth.client.deletion.AccountDeletionStatus
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.serialization.encodeToByteArray
import kotlinx.serialization.protobuf.ProtoBuf
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class GetAccountDeletionClientImplTest {

    private class SutFixture(
        status: HttpStatusCode = HttpStatusCode.OK,
        val deletion: AccountDeletionStatus = AccountDeletionStatus.stub(Instant.parse("2026-12-20T10:00:00Z")),
    ) {
        val requestedPaths = mutableListOf<String>()
        val sut = GetAccountDeletionClientImpl(
            internalHttpClient(
                engineFactory = MockEngine,
                hostnameVariable = "SERVICE_HOSTNAME",
                clientTag = "business",
                environment = { "auth.service" },
            ) {
                addHandler { request ->
                    requestedPaths += request.url.encodedPath
                    respond(
                        content = ProtoBuf.encodeToByteArray(deletion),
                        status = status,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.ProtoBuf.toString()),
                    )
                }
            },
        )
    }

    @Test
    fun `should read the user's scheduled deletion from auth's internal route`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()

        whenn()
        val result = fixture.sut(userId)

        then()
        assertEquals(fixture.deletion, result.getOrNull())
        assertEquals(listOf("/api/internal/account-deletion/$userId"), fixture.requestedPaths)
    }

    @Test
    fun `should read no date when no deletion is scheduled`() = runUnitTest {
        given()
        val fixture = SutFixture(deletion = AccountDeletionStatus.stub(deletesAt = null))

        whenn()
        val result = fixture.sut(Uuid.random())

        then()
        assertEquals(AccountDeletionStatus(deletesAt = null), result.getOrNull())
    }

    @Test
    fun `should fail when auth can't answer`() = runUnitTest {
        given()
        val fixture = SutFixture(status = HttpStatusCode.InternalServerError)

        whenn()
        val result = fixture.sut(Uuid.random())

        then()
        assertTrue(result.isFailure)
    }
}
