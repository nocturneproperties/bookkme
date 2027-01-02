package com.bookk.billing.microservice.route.api

import com.bookk.billing.domain.api.entity.Subscription
import com.bookk.billing.domain.api.entity.SubscriptionOverview
import com.bookk.billing.domain.api.error.BillingErrorCodes
import com.bookk.billing.domain.api.operation.RecordGooglePlayPurchase
import com.bookk.billing.domain.api.operation.RecordPurchase
import com.bookk.billing.microservice.route.BillingRouting.Api
import com.bookk.billing.microservice.route.api.model.GooglePlayPurchaseRequest
import com.bookk.core.domain.entity.Error
import com.bookk.core.domain.entity.SimpleServerError
import com.bookk.core.service.test.createTestClient
import com.bookk.core.service.test.routeTest
import com.bookk.core.service.test.setupApplication
import com.bookk.core.test.given
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.server.auth.client.AppPrincipal
import io.ktor.client.call.body
import io.ktor.client.plugins.resources.post
import io.ktor.client.request.setBody
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.install
import io.ktor.server.auth.Authentication
import io.ktor.server.auth.bearer
import io.mockk.coEvery
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.koin.dsl.module
import kotlin.uuid.Uuid

internal class GooglePlayPurchasesTest {

    @Test
    fun `should record the caller's purchase and return their subscription`() = routeTest {
        given()
        val useCase: RecordGooglePlayPurchase = mockk()
        val userId = Uuid.random()
        val overview = SubscriptionOverview.stub(subscriptions = listOf(Subscription.stub()))
        coEvery { useCase.invoke(userId, isDemo = false, "token") } returns Result.success(overview)
        setupApplication(
            extension = {
                install(Authentication) {
                    provider {
                        authenticate { context ->
                            context.principal(AppPrincipal(Uuid.random(), userId, Uuid.random()))
                        }
                    }
                }
            },
            diModule = module { single { useCase } },
            routeUnderTest = { recordGooglePlayPurchase() },
        )

        whenn()
        val response = createTestClient().post(Api.Billing.GooglePlay.Purchases()) {
            setBody(GooglePlayPurchaseRequest(purchaseToken = "token"))
        }

        then()
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(overview, response.body<SubscriptionOverview>())
    }

    @Test
    fun `should answer every refusal with its own code`() = routeTest {
        given()
        val useCase: RecordGooglePlayPurchase = mockk()
        val userId = Uuid.random()
        val refusals = listOf(
            RecordPurchase.Error.DemoRestricted(),
            RecordPurchase.Error.PurchaseUsedByAnotherAccount(),
            RecordPurchase.Error.PurchaseNotFound(),
            RecordPurchase.Error.PurchasePending(),
            RecordPurchase.Error.ProductUnknown(),
            RecordPurchase.Error.StoreUnavailable(),
        )
        coEvery { useCase.invoke(userId, isDemo = true, any()) } returnsMany refusals.map { Result.failure(it) }
        setupApplication(
            extension = {
                install(Authentication) {
                    provider {
                        authenticate { context ->
                            context.principal(AppPrincipal(Uuid.random(), userId, Uuid.random(), isDemo = true))
                        }
                    }
                }
            },
            diModule = module { single { useCase } },
            routeUnderTest = { recordGooglePlayPurchase() },
        )

        whenn()
        val client = createTestClient()
        val responses = refusals.map {
            client.post(Api.Billing.GooglePlay.Purchases()) { setBody(GooglePlayPurchaseRequest("token")) }
        }

        then()
        assertEquals(
            List(5) { HttpStatusCode.UnprocessableEntity } + HttpStatusCode.ServiceUnavailable,
            responses.map { it.status },
        )
        assertEquals(
            listOf(
                BillingErrorCodes.BILLING_DEMO_RESTRICTED,
                BillingErrorCodes.BILLING_PURCHASE_USED_BY_ANOTHER_ACCOUNT,
                BillingErrorCodes.BILLING_PURCHASE_NOT_FOUND,
                BillingErrorCodes.BILLING_PURCHASE_PENDING,
                BillingErrorCodes.BILLING_PRODUCT_UNKNOWN,
                BillingErrorCodes.BILLING_STORE_UNAVAILABLE,
            ),
            responses.map { it.body<SimpleServerError>().errorCode },
        )
    }

    @Test
    fun `should answer not found to a deleted account`() = routeTest {
        given()
        val useCase: RecordGooglePlayPurchase = mockk()
        coEvery { useCase.invoke(any(), any(), any()) } returns Result.failure(Error.OperationNotAllowed())
        setupApplication(
            extension = {
                install(Authentication) {
                    provider {
                        authenticate { context ->
                            context.principal(AppPrincipal(Uuid.random(), Uuid.random(), Uuid.random()))
                        }
                    }
                }
            },
            diModule = module { single { useCase } },
            routeUnderTest = { recordGooglePlayPurchase() },
        )

        whenn()
        val response = createTestClient().post(Api.Billing.GooglePlay.Purchases()) {
            setBody(GooglePlayPurchaseRequest("token"))
        }

        then()
        assertEquals(HttpStatusCode.NotFound, response.status)
    }

    @Test
    fun `should return unauthorized without a valid token`() = routeTest {
        given()
        setupApplication(
            extension = { install(Authentication) { bearer { authenticate { null } } } },
            diModule = module { single<RecordGooglePlayPurchase> { mockk() } },
            routeUnderTest = { recordGooglePlayPurchase() },
        )

        whenn()
        val response = createTestClient().post(Api.Billing.GooglePlay.Purchases()) {
            setBody(GooglePlayPurchaseRequest("token"))
        }

        then()
        assertEquals(HttpStatusCode.Unauthorized, response.status)
    }
}
