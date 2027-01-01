package com.bookk.billing.microservice.route.api

import com.bookk.billing.domain.api.error.BillingErrorCodes
import com.bookk.billing.domain.api.operation.HandleAppStoreNotification
import com.bookk.billing.microservice.route.BillingRouting.Api
import com.bookk.core.domain.entity.SimpleServerError
import com.bookk.core.service.test.createTestClient
import com.bookk.core.service.test.routeTest
import com.bookk.core.service.test.setupApplication
import com.bookk.core.test.given
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import io.ktor.client.call.body
import io.ktor.client.plugins.resources.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.koin.dsl.module

internal class AppStoreNotificationsTest {

    @Test
    fun `should handle a notification without signing in`() = routeTest {
        given()
        val useCase: HandleAppStoreNotification = mockk()
        coEvery { useCase.invoke("signed") } returns Result.success(Unit)
        setupApplication(
            diModule = module { single { useCase } },
            routeUnderTest = { handleAppStoreNotification() },
        )

        whenn()
        val response = createTestClient().post(Api.Billing.AppStore.Notifications()) {
            contentType(ContentType.Application.Json)
            setBody("""{"signedPayload":"signed","addedLater":1}""")
        }

        then()
        assertEquals(HttpStatusCode.NoContent, response.status)
        coVerify(exactly = 1) { useCase.invoke("signed") }
    }

    @Test
    fun `should answer with a status that tells Apple to try again`() = routeTest {
        given()
        val useCase: HandleAppStoreNotification = mockk()
        coEvery { useCase.invoke(any()) } returnsMany listOf(
            Result.failure(HandleAppStoreNotification.Error.NotificationInvalid()),
            Result.failure(HandleAppStoreNotification.Error.StoreUnavailable()),
        )
        setupApplication(
            diModule = module { single { useCase } },
            routeUnderTest = { handleAppStoreNotification() },
        )

        whenn()
        val client = createTestClient()
        val responses = List(2) {
            client.post(Api.Billing.AppStore.Notifications()) {
                contentType(ContentType.Application.Json)
                setBody("""{"signedPayload":"signed"}""")
            }
        }

        then()
        assertEquals(
            listOf(HttpStatusCode.BadRequest, HttpStatusCode.ServiceUnavailable),
            responses.map { it.status },
        )
        assertEquals(
            listOf(BillingErrorCodes.BILLING_NOTIFICATION_INVALID, BillingErrorCodes.BILLING_STORE_UNAVAILABLE),
            responses.map { it.body<SimpleServerError>().errorCode },
        )
    }

    @Test
    fun `should refuse a body that is not a notification`() = routeTest {
        given()
        val useCase: HandleAppStoreNotification = mockk()
        setupApplication(
            diModule = module { single { useCase } },
            routeUnderTest = { handleAppStoreNotification() },
        )

        whenn()
        val client = createTestClient()
        val responses = listOf("", "not json", "[]", """{"signedPayload":null}""", """{"other":"signed"}""").map {
            client.post(Api.Billing.AppStore.Notifications()) {
                contentType(ContentType.Application.Json)
                setBody(it)
            }
        }

        then()
        responses.forEach { assertEquals(HttpStatusCode.BadRequest, it.status) }
        coVerify(exactly = 0) { useCase.invoke(any()) }
    }
}
