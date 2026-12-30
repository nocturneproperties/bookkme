package com.bookk.billing.microservice.route.api

import com.bookk.billing.domain.api.entity.Entitlement
import com.bookk.billing.domain.api.entity.Subscription
import com.bookk.billing.domain.api.entity.SubscriptionOverview
import com.bookk.billing.domain.api.error.BillingErrorCodes
import com.bookk.billing.domain.api.operation.GetSubscription
import com.bookk.billing.microservice.route.BillingRouting.Api
import com.bookk.core.domain.entity.SimpleServerError
import com.bookk.core.service.test.createTestClient
import com.bookk.core.service.test.routeTest
import com.bookk.core.service.test.setupApplication
import com.bookk.core.test.given
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.server.auth.client.AppPrincipal
import io.ktor.client.call.body
import io.ktor.client.plugins.resources.get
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

internal class OwnSubscriptionTest {

    @Test
    fun `should return the caller's own subscription`() = routeTest {
        given()
        val useCase: GetSubscription = mockk()
        val userId = Uuid.random()
        val overviews = listOf(
            SubscriptionOverview.stub(subscriptions = listOf(Subscription.stub()), purchaseAccountId = Uuid.random()),
            SubscriptionOverview(Entitlement.EVERYTHING, emptyList(), purchaseAccountId = null),
        )
        coEvery { useCase.invoke(userId, isDemo = false) } returnsMany overviews.map { Result.success(it) }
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
            routeUnderTest = { getOwnSubscription() },
        )

        whenn()
        val client = createTestClient()
        val responses = overviews.map { client.get(Api.Billing.Subscription()) }

        then()
        assertEquals(List(2) { HttpStatusCode.OK }, responses.map { it.status })
        assertEquals(overviews, responses.map { it.body<SubscriptionOverview>() })
    }

    @Test
    fun `should answer BILLING_DEMO_RESTRICTED to a demo account`() = routeTest {
        given()
        val useCase: GetSubscription = mockk()
        val userId = Uuid.random()
        coEvery { useCase.invoke(userId, isDemo = true) } returns
            Result.failure(GetSubscription.Error.DemoRestricted())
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
            routeUnderTest = { getOwnSubscription() },
        )

        whenn()
        val response = createTestClient().get(Api.Billing.Subscription())

        then()
        assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
        assertEquals(BillingErrorCodes.BILLING_DEMO_RESTRICTED, response.body<SimpleServerError>().errorCode)
    }

    @Test
    fun `should return unauthorized without a valid token`() = routeTest {
        given()
        setupApplication(
            extension = { install(Authentication) { bearer { authenticate { null } } } },
            diModule = module { single<GetSubscription> { mockk() } },
            routeUnderTest = { getOwnSubscription() },
        )

        whenn()
        val response = createTestClient().get(Api.Billing.Subscription())

        then()
        assertEquals(HttpStatusCode.Unauthorized, response.status)
    }
}
