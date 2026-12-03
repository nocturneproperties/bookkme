package com.bookk.notifications.microservice.route.api

import com.bookk.core.domain.entity.Error
import com.bookk.core.service.test.createTestClient
import com.bookk.core.service.test.routeTest
import com.bookk.core.service.test.setupApplication
import com.bookk.core.test.given
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.notifications.domain.api.DeletePushNotificationToken
import com.bookk.notifications.microservice.route.NotificationsRouting.Api
import com.bookk.server.auth.client.AppPrincipal
import io.ktor.client.plugins.resources.delete
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.install
import io.ktor.server.auth.Authentication
import io.ktor.server.auth.bearer
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.koin.dsl.module
import kotlin.uuid.Uuid

internal class DeleteTokenTest {

    @Test
    fun `should remove push notification token successfully`() = routeTest {
        given()
        val useCase: DeletePushNotificationToken = mockk()
        val deviceUuid = Uuid.random()
        val authId = Uuid.random()
        coEvery { useCase.invoke(authId, deviceUuid) } returns Result.success(Unit)
        setupApplication(
            extension = {
                install(Authentication) {
                    provider {
                        authenticate { context ->
                            context.principal(AppPrincipal(authId, Uuid.random(), Uuid.random()))
                        }
                    }
                }
            },
            diModule = module { single { useCase } },
            routeUnderTest = { notificationToken() },
        )

        whenn()
        val client = createTestClient()
        val response = client.delete(Api.Notification.Token(deviceUuid = deviceUuid))

        then()
        assertEquals(HttpStatusCode.NoContent, response.status)
        coVerify(exactly = 1) { useCase.invoke(authId, deviceUuid) }
    }

    @Test
    fun `should return not found when removing the token of an unknown device`() = routeTest {
        given()
        val useCase: DeletePushNotificationToken = mockk()
        val deviceUuid = Uuid.random()
        val authId = Uuid.random()
        coEvery { useCase.invoke(authId, deviceUuid) } returns Result.failure(Error.NotFound())
        setupApplication(
            extension = {
                install(Authentication) {
                    provider {
                        authenticate { context ->
                            context.principal(AppPrincipal(authId, Uuid.random(), Uuid.random()))
                        }
                    }
                }
            },
            diModule = module { single { useCase } },
            routeUnderTest = { notificationToken() },
        )

        whenn()
        val client = createTestClient()
        val response = client.delete(Api.Notification.Token(deviceUuid = deviceUuid))

        then()
        assertEquals(HttpStatusCode.NotFound, response.status)
    }

    @Test
    fun `should return unauthorized when removing token without authentication`() = routeTest {
        given()
        val useCase: DeletePushNotificationToken = mockk()
        setupApplication(
            extension = {
                install(Authentication) {
                    bearer { authenticate { null } }
                }
            },
            diModule = module { single { useCase } },
            routeUnderTest = { notificationToken() },
        )

        whenn()
        val client = createTestClient()
        val response = client.delete(Api.Notification.Token(deviceUuid = Uuid.random()))

        then()
        assertEquals(HttpStatusCode.Unauthorized, response.status)
        coVerify(exactly = 0) { useCase.invoke(any(), any()) }
    }
}
