package com.bookk.auth.microservice.route.api.internal

import com.bookk.core.service.test.createTestClient
import com.bookk.core.service.test.routeTest
import com.bookk.core.service.test.setupApplication
import com.bookk.core.test.given
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.server.auth.client.deletion.AccountDeletionStatus
import com.bookk.server.auth.client.deletion.GetAccountDeletion
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.http.HttpStatusCode
import io.mockk.coEvery
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.koin.dsl.module
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class GetAccountDeletionOfUserTest {

    private val userId = Uuid.random()

    @Test
    fun `should answer the date the user's account is deleted on`() = routeTest {
        given()
        val useCase: GetAccountDeletion = mockk()
        val deletion = AccountDeletionStatus.stub(Instant.parse("2026-12-20T10:00:00Z"))
        coEvery { useCase.invoke(userId) } returns Result.success(deletion)
        setupApplication(diModule = module { single { useCase } }, routeUnderTest = { getAccountDeletionOfUser() })

        whenn()
        val response = createTestClient().get("/api/internal/account-deletion/$userId")

        then()
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(deletion, response.body<AccountDeletionStatus>())
    }

    @Test
    fun `should answer no date when no deletion is scheduled`() = routeTest {
        given()
        val useCase: GetAccountDeletion = mockk()
        coEvery { useCase.invoke(userId) } returns Result.success(AccountDeletionStatus.stub(deletesAt = null))
        setupApplication(diModule = module { single { useCase } }, routeUnderTest = { getAccountDeletionOfUser() })

        whenn()
        val response = createTestClient().get("/api/internal/account-deletion/$userId")

        then()
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(AccountDeletionStatus(deletesAt = null), response.body<AccountDeletionStatus>())
    }
}
