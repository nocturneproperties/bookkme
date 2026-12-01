package com.bookk.appointments.microservice.route.api

import com.bookk.appointments.domain.api.entity.ClientAppointmentStats
import com.bookk.appointments.domain.api.operation.GetClientAppointmentStats
import com.bookk.appointments.microservice.route.AppointmentsRouting.Api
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
import io.ktor.client.plugins.resources.get
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.install
import io.ktor.server.auth.Authentication
import io.ktor.server.auth.bearer
import io.ktor.server.testing.ApplicationTestBuilder
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import library.permissions.EmployeeAccessSuspended
import library.permissions.PermissionErrorCodes
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.koin.dsl.module
import kotlin.uuid.Uuid

internal class GetClientAppointmentStatsTest {

    private fun ApplicationTestBuilder.serve(useCase: GetClientAppointmentStats, userId: Uuid?) {
        setupApplication(
            extension = {
                install(Authentication) {
                    if (userId == null) {
                        bearer { authenticate { null } }
                    } else {
                        provider {
                            authenticate { context ->
                                context.principal(AppPrincipal(Uuid.random(), userId, Uuid.random()))
                            }
                        }
                    }
                }
            },
            diModule = module { single { useCase } },
            routeUnderTest = { appointment() },
        )
    }

    @Test
    fun `should return the client's appointment and no-show counts`() = routeTest {
        given()
        val useCase: GetClientAppointmentStats = mockk()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val clientId = Uuid.random()
        val stats = ClientAppointmentStats.stub(clientId = clientId, appointmentCount = 12, noShowCount = 3)
        coEvery { useCase.invoke(userId, businessId, clientId) } returns Result.success(stats)
        serve(useCase, userId)

        whenn()
        val response = createTestClient().get(Api.Appointment.ClientStats(businessId = businessId, clientId = clientId))

        then()
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(stats, response.body<ClientAppointmentStats>())
    }

    @Test
    fun `should return zero counts for a client without appointments`() = routeTest {
        given()
        val useCase: GetClientAppointmentStats = mockk()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val clientId = Uuid.random()
        coEvery { useCase.invoke(userId, businessId, clientId) } returns
            Result.success(ClientAppointmentStats.none(clientId))
        serve(useCase, userId)

        whenn()
        val response = createTestClient().get(Api.Appointment.ClientStats(businessId = businessId, clientId = clientId))

        then()
        assertEquals(HttpStatusCode.OK, response.status)
        val expected = ClientAppointmentStats(clientId, appointmentCount = 0, noShowCount = 0)
        assertEquals(expected, response.body<ClientAppointmentStats>())
    }

    @Test
    fun `should return not found when the caller can't view the business appointments`() = routeTest {
        given()
        val useCase: GetClientAppointmentStats = mockk()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val clientId = Uuid.random()
        coEvery { useCase.invoke(userId, businessId, clientId) } returns Result.failure(Error.OperationNotAllowed())
        serve(useCase, userId)

        whenn()
        val response = createTestClient().get(Api.Appointment.ClientStats(businessId = businessId, clientId = clientId))

        then()
        assertEquals(HttpStatusCode.NotFound, response.status)
    }

    @Test
    fun `should return forbidden when the caller is a suspended employee`() = routeTest {
        given()
        val useCase: GetClientAppointmentStats = mockk()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val clientId = Uuid.random()
        coEvery { useCase.invoke(userId, businessId, clientId) } returns Result.failure(EmployeeAccessSuspended())
        serve(useCase, userId)

        whenn()
        val response = createTestClient().get(Api.Appointment.ClientStats(businessId = businessId, clientId = clientId))

        then()
        assertEquals(HttpStatusCode.Forbidden, response.status)
        assertEquals(PermissionErrorCodes.EMPLOYEE_ACCESS_SUSPENDED, response.body<SimpleServerError>().errorCode)
    }

    @Test
    fun `should return unauthorized without a signed-in caller`() = routeTest {
        given()
        val useCase: GetClientAppointmentStats = mockk()
        serve(useCase, userId = null)

        whenn()
        val response = createTestClient().get(
            Api.Appointment.ClientStats(businessId = Uuid.random(), clientId = Uuid.random()),
        )

        then()
        assertEquals(HttpStatusCode.Unauthorized, response.status)
        coVerify(exactly = 0) { useCase.invoke(any(), any(), any()) }
    }
}
