package com.bookk.billing.microservice.route.api

import com.bookk.billing.microservice.route.BillingRouting
import com.bookk.core.service.test.createTestClient
import com.bookk.core.service.test.routeTest
import com.bookk.core.service.test.setupApplication
import com.bookk.core.test.given
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import io.ktor.client.plugins.resources.get
import io.ktor.http.HttpStatusCode
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.koin.dsl.module

internal class HealthCheckTest {

    @Test
    fun `should return OK when health check is called`() = routeTest {
        given()
        setupApplication(
            diModule = module {},
            routeUnderTest = { getHealthCheck() },
        )

        whenn()
        val client = createTestClient()
        val response = client.get(BillingRouting.Api.Billing.HealthCheck())

        then()
        assertEquals(HttpStatusCode.OK, response.status)
    }
}
