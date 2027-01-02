package com.bookk.billing.microservice.route.api

import com.bookk.billing.domain.api.error.BillingErrorCodes
import com.bookk.billing.domain.api.operation.HandleGooglePlayNotification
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
import io.ktor.client.request.header
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.koin.dsl.module

internal class GooglePlayNotificationsTest {

    @Test
    fun `should hand over the token and the data Google sent`() = routeTest {
        given()
        val useCase: HandleGooglePlayNotification = mockk()
        coEvery { useCase.invoke(any(), any()) } returns Result.success(Unit)
        setupApplication(
            diModule = module { single { useCase } },
            routeUnderTest = { handleGooglePlayNotification() },
        )

        whenn()
        val response = createTestClient().post(Api.Billing.GooglePlay.Notifications()) {
            header(HttpHeaders.Authorization, "Bearer signed")
            contentType(ContentType.Application.Json)
            setBody("""{"message":{"data":"ZGF0YQ==","messageId":"1"},"subscription":"projects/a/subscriptions/b"}""")
        }

        then()
        assertEquals(HttpStatusCode.NoContent, response.status)
        coVerify(exactly = 1) { useCase.invoke(pushToken = "signed", data = "ZGF0YQ==") }
    }

    @Test
    fun `should answer with a status that tells Google to try again`() = routeTest {
        given()
        val useCase: HandleGooglePlayNotification = mockk()
        coEvery { useCase.invoke(any(), any()) } returnsMany listOf(
            Result.failure(HandleGooglePlayNotification.Error.NotificationInvalid()),
            Result.failure(HandleGooglePlayNotification.Error.StoreUnavailable()),
        )
        setupApplication(
            diModule = module { single { useCase } },
            routeUnderTest = { handleGooglePlayNotification() },
        )

        whenn()
        val client = createTestClient()
        val responses = List(2) {
            client.post(Api.Billing.GooglePlay.Notifications()) {
                contentType(ContentType.Application.Json)
                setBody("""{"message":{"data":"ZGF0YQ=="}}""")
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
        coVerify(exactly = 2) { useCase.invoke(pushToken = "", data = any()) }
    }

    @Test
    fun `should refuse a body that is not a Pub Sub message`() = routeTest {
        given()
        val useCase: HandleGooglePlayNotification = mockk()
        setupApplication(
            diModule = module { single { useCase } },
            routeUnderTest = { handleGooglePlayNotification() },
        )

        whenn()
        val client = createTestClient()
        val responses = listOf("", "not json", "[]", """{"message":null}""", """{"message":{}}""").map {
            client.post(Api.Billing.GooglePlay.Notifications()) {
                contentType(ContentType.Application.Json)
                setBody(it)
            }
        }

        then()
        responses.forEach { assertEquals(HttpStatusCode.BadRequest, it.status) }
        coVerify(exactly = 0) { useCase.invoke(any(), any()) }
    }
}
