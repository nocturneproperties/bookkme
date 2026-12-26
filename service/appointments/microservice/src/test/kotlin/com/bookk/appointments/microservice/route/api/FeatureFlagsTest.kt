package com.bookk.appointments.microservice.route.api

import com.bookk.appointments.microservice.route.AppointmentsRouting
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
import library.featureflag.FeatureFlagState
import library.featureflag.GetAppFeatureFlags
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.koin.dsl.module

internal class FeatureFlagsTest {

    @Test
    fun `should return the flags without authentication`() = routeTest {
        given()
        val useCase: GetAppFeatureFlags = mockk()
        val flags = listOf(FeatureFlagState.stub(enabled = true), FeatureFlagState.stub(name = "another"))
        coEvery { useCase.invoke() } returns Result.success(flags)
        setupApplication(
            extension = { install(Authentication) { bearer { authenticate { null } } } },
            diModule = module { single { useCase } },
            routeUnderTest = { featureFlags() },
        )

        whenn()
        val response = createTestClient().get(AppointmentsRouting.Api.Appointment.Flags())

        then()
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(flags, response.body<List<FeatureFlagState>>())
    }

    @Test
    fun `should return an empty list when no flag is visible to the apps`() = routeTest {
        given()
        val useCase: GetAppFeatureFlags = mockk()
        coEvery { useCase.invoke() } returns Result.success(emptyList())
        setupApplication(diModule = module { single { useCase } }, routeUnderTest = { featureFlags() })

        whenn()
        val response = createTestClient().get(AppointmentsRouting.Api.Appointment.Flags())

        then()
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(emptyList<FeatureFlagState>(), response.body<List<FeatureFlagState>>())
    }
}
