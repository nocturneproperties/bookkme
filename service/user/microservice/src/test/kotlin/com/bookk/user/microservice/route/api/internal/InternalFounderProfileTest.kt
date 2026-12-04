package com.bookk.user.microservice.route.api.internal

import com.bookk.core.domain.entity.SimpleServerError
import com.bookk.core.service.test.createTestClient
import com.bookk.core.service.test.routeTest
import com.bookk.core.service.test.setupApplication
import com.bookk.core.test.given
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.user.domain.api.entity.FounderProfile
import com.bookk.user.domain.api.error.UserErrorCodes
import com.bookk.user.domain.api.operation.GetFounderProfile
import com.bookk.user.microservice.route.UserRouting
import io.ktor.client.call.body
import io.ktor.client.plugins.resources.get
import io.ktor.http.HttpStatusCode
import io.mockk.coEvery
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.koin.dsl.module
import kotlin.uuid.Uuid

internal class InternalFounderProfileTest {

    @Test
    fun `should return the profile with the legal document acceptance to another service`() = routeTest {
        given()
        val useCase: GetFounderProfile = mockk()
        val profile = FounderProfile.stub(legalDocumentsAccepted = false)
        coEvery { useCase.invoke(profile.user.id) } returns Result.success(profile)
        setupApplication(diModule = module { single { useCase } }, routeUnderTest = { getFounderProfile() })

        whenn()
        val response = createTestClient().get(UserRouting.Api.Internal.User.Founder(id = profile.user.id))

        then()
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(profile, response.body<FounderProfile>())
    }

    @Test
    fun `should answer not found for an unknown user`() = routeTest {
        given()
        val useCase: GetFounderProfile = mockk()
        val userId = Uuid.random()
        coEvery { useCase.invoke(userId) } returns Result.failure(GetFounderProfile.Error.UserNotFound())
        setupApplication(diModule = module { single { useCase } }, routeUnderTest = { getFounderProfile() })

        whenn()
        val response = createTestClient().get(UserRouting.Api.Internal.User.Founder(id = userId))

        then()
        assertEquals(HttpStatusCode.NotFound, response.status)
        assertEquals(UserErrorCodes.USER_NOT_EXIST, response.body<SimpleServerError>().errorCode)
    }
}
