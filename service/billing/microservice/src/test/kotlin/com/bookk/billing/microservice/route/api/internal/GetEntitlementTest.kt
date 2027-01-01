package com.bookk.billing.microservice.route.api.internal

import com.bookk.billing.domain.api.entity.Entitlement
import com.bookk.billing.domain.api.operation.GetEntitlement
import com.bookk.billing.microservice.route.BillingRouting.Api
import com.bookk.core.service.test.createTestClient
import com.bookk.core.service.test.routeTest
import com.bookk.core.service.test.setupApplication
import com.bookk.core.test.given
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import io.ktor.client.call.body
import io.ktor.client.plugins.resources.get
import io.ktor.http.HttpStatusCode
import io.mockk.coEvery
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.koin.dsl.module
import kotlin.uuid.Uuid

internal class GetEntitlementTest {

    @Test
    fun `should return the user's entitlement`() = routeTest {
        given()
        val useCase: GetEntitlement = mockk()
        val entitlements = listOf(Entitlement.stub(), Entitlement.NONE, Entitlement.EVERYTHING)
        val userId = Uuid.random()
        coEvery { useCase.invoke(userId) } returnsMany entitlements.map { Result.success(it) }
        setupApplication(diModule = module { single { useCase } }, routeUnderTest = { getEntitlement() })

        whenn()
        val client = createTestClient()
        val responses = entitlements.map { client.get(Api.Internal.Billing.Entitlement(userId = userId)) }

        then()
        assertEquals(List(3) { HttpStatusCode.OK }, responses.map { it.status })
        assertEquals(entitlements, responses.map { it.body<Entitlement>() })
    }
}
