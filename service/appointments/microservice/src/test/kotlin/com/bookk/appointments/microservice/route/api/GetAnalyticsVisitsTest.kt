package com.bookk.appointments.microservice.route.api

import com.bookk.appointments.domain.api.entity.AnalyticsClientVisits
import com.bookk.appointments.domain.api.entity.AnalyticsSyncToken
import com.bookk.appointments.domain.api.entity.AnalyticsVisit
import com.bookk.appointments.domain.api.entity.AnalyticsVisits
import com.bookk.appointments.domain.api.entity.AppointmentErrorCodes
import com.bookk.appointments.domain.api.entity.AppointmentStatus
import com.bookk.appointments.domain.api.operation.GetAnalyticsVisits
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
import io.mockk.mockk
import kotlinx.datetime.LocalDate
import library.permissions.EmployeeAccessSuspended
import library.permissions.PermissionErrorCodes
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.koin.dsl.module
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class GetAnalyticsVisitsTest {

    private fun ApplicationTestBuilder.serve(useCase: GetAnalyticsVisits, userId: Uuid?) {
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
            routeUnderTest = { analytics() },
        )
    }

    @Test
    fun `should return the full visit history without a sync token`() = routeTest {
        given()
        val useCase: GetAnalyticsVisits = mockk()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val employeeId = Uuid.random()
        val visits = AnalyticsVisits.stub(
            employeeIds = listOf(employeeId),
            clients = listOf(
                AnalyticsClientVisits.stub(
                    visits = listOf(
                        AnalyticsVisit.stub(dayDelta = 20_500, finalPrice = 4500, hasAccount = true),
                        AnalyticsVisit.stub(dayDelta = 3, status = AppointmentStatus.NO_SHOW),
                    ),
                ),
            ),
            scheduledClientIds = listOf(Uuid.random()),
        )
        coEvery { useCase.invoke(userId, businessId, null) } returns Result.success(visits)
        serve(useCase, userId)

        whenn()
        val response = createTestClient().get(Api.Appointment.AnalyticsVisits(businessId = businessId))

        then()
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(visits, response.body<AnalyticsVisits>())
    }

    @Test
    fun `should pass the sync token and return the recent visits`() = routeTest {
        given()
        val useCase: GetAnalyticsVisits = mockk()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val since = AnalyticsSyncToken.stub(
            issuedAt = Instant.parse("2026-05-19T10:00:00Z"),
            businessId = businessId,
        ).encode()
        val visits = AnalyticsVisits.stub(full = false, visitsFrom = LocalDate(2026, 5, 11))
        coEvery { useCase.invoke(userId, businessId, since) } returns Result.success(visits)
        serve(useCase, userId)

        whenn()
        val response = createTestClient().get(Api.Appointment.AnalyticsVisits(businessId = businessId, since = since))

        then()
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(visits, response.body<AnalyticsVisits>())
    }

    @Test
    fun `should return unprocessable entity for a sync token the server did not give`() = routeTest {
        given()
        val useCase: GetAnalyticsVisits = mockk()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        coEvery { useCase.invoke(userId, businessId, "garbage") } returns
            Result.failure(GetAnalyticsVisits.Error.SyncTokenInvalid())
        serve(useCase, userId)

        whenn()
        val response = createTestClient().get(
            Api.Appointment.AnalyticsVisits(businessId = businessId, since = "garbage"),
        )

        then()
        assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
        assertEquals(AppointmentErrorCodes.ANALYTICS_SYNC_TOKEN_INVALID, response.body<SimpleServerError>().errorCode)
    }

    @Test
    fun `should return forbidden for a caller who is neither the owner nor an employee`() = routeTest {
        given()
        val useCase: GetAnalyticsVisits = mockk()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        coEvery { useCase.invoke(userId, businessId, null) } returns
            Result.failure(GetAnalyticsVisits.Error.AccessDenied())
        serve(useCase, userId)

        whenn()
        val response = createTestClient().get(Api.Appointment.AnalyticsVisits(businessId = businessId))

        then()
        assertEquals(HttpStatusCode.Forbidden, response.status)
        assertEquals(AppointmentErrorCodes.ANALYTICS_ACCESS_DENIED, response.body<SimpleServerError>().errorCode)
    }

    @Test
    fun `should return forbidden when the caller is a suspended employee`() = routeTest {
        given()
        val useCase: GetAnalyticsVisits = mockk()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        coEvery { useCase.invoke(userId, businessId, null) } returns Result.failure(EmployeeAccessSuspended())
        serve(useCase, userId)

        whenn()
        val response = createTestClient().get(Api.Appointment.AnalyticsVisits(businessId = businessId))

        then()
        assertEquals(HttpStatusCode.Forbidden, response.status)
        assertEquals(PermissionErrorCodes.EMPLOYEE_ACCESS_SUSPENDED, response.body<SimpleServerError>().errorCode)
    }

    @Test
    fun `should return not found for a business that doesn't take appointments`() = routeTest {
        given()
        val useCase: GetAnalyticsVisits = mockk()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        coEvery { useCase.invoke(userId, businessId, null) } returns Result.failure(Error.NotFound())
        serve(useCase, userId)

        whenn()
        val response = createTestClient().get(Api.Appointment.AnalyticsVisits(businessId = businessId))

        then()
        assertEquals(HttpStatusCode.NotFound, response.status)
    }

    @Test
    fun `should return unauthorized without a signed-in caller`() = routeTest {
        given()
        val useCase: GetAnalyticsVisits = mockk()
        serve(useCase, userId = null)

        whenn()
        val response = createTestClient().get(Api.Appointment.AnalyticsVisits(businessId = Uuid.random()))

        then()
        assertEquals(HttpStatusCode.Unauthorized, response.status)
    }
}
