package com.bookk.billing.microservice.route.api

import com.bookk.billing.domain.api.entity.Benefits
import com.bookk.billing.domain.api.entity.SubscriptionPlans
import com.bookk.billing.domain.api.entity.SubscriptionTier
import com.bookk.billing.domain.api.operation.GetSubscriptionPlans
import com.bookk.billing.microservice.route.BillingRouting
import com.bookk.core.service.test.createTestClient
import com.bookk.core.service.test.routeTest
import com.bookk.core.service.test.setupApplication
import com.bookk.core.test.given
import com.bookk.core.test.then
import com.bookk.core.test.whenn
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

internal class SubscriptionPlansTest {

    @Test
    fun `should return the plans without authentication`() = routeTest {
        given()
        val useCase: GetSubscriptionPlans = mockk()
        val plans = SubscriptionPlans.stub(
            subscriptionNeeded = true,
            tiers = listOf(1, null).map { SubscriptionTier.stub(benefits = Benefits.stub(maxEmployees = it)) },
        )
        coEvery { useCase.invoke() } returns Result.success(plans)
        setupApplication(
            extension = { install(Authentication) { bearer { authenticate { null } } } },
            diModule = module { single { useCase } },
            routeUnderTest = { getSubscriptionPlans() },
        )

        whenn()
        val response = createTestClient().get(BillingRouting.Api.Billing.Plans())

        then()
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(plans, response.body<SubscriptionPlans>())
    }
}
