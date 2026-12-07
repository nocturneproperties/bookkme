package com.bookk.appointments.microservice.route.api

import com.bookk.appointments.domain.api.entity.AnalyticsBucket
import com.bookk.appointments.domain.api.entity.AnalyticsDay
import com.bookk.appointments.domain.api.entity.AnalyticsDays
import com.bookk.appointments.domain.api.entity.AnalyticsFromNow
import com.bookk.appointments.domain.api.entity.AnalyticsRequestTotals
import com.bookk.appointments.domain.api.entity.AnalyticsServiceTotal
import com.bookk.appointments.domain.api.entity.AppointmentErrorCodes
import com.bookk.appointments.domain.api.operation.GetAnalyticsDays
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
import kotlin.uuid.Uuid

internal class GetAnalyticsDaysTest {

    private val from = LocalDate(2026, 5, 1)
    private val to = LocalDate(2026, 5, 31)

    private fun ApplicationTestBuilder.serve(useCase: GetAnalyticsDays, userId: Uuid?) {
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

    private fun analyticsDays(businessId: Uuid): Api.Appointment.AnalyticsDays {
        return Api.Appointment.AnalyticsDays(businessId = businessId, from = from, to = to)
    }

    @Test
    fun `should return the day totals of the range`() = routeTest {
        given()
        val useCase: GetAnalyticsDays = mockk()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val days = AnalyticsDays.stub(
            days = listOf(
                AnalyticsDay.stub(day = from, completed = 2, earned = 4500, fromNow = AnalyticsFromNow.stub(30, 900, 1))
                    .copy(
                        leadTimeDays = listOf(AnalyticsBucket.stub(start = 61, count = 2)),
                        services = listOf(AnalyticsServiceTotal.stub(revenue = 4500)),
                        requests = AnalyticsRequestTotals.stub(
                            created = 3,
                            responseMinutes = listOf(AnalyticsBucket.stub()),
                        ),
                    ),
            ),
        )
        coEvery { useCase.invoke(userId, businessId, from, to) } returns Result.success(days)
        serve(useCase, userId)

        whenn()
        val response = createTestClient().get(analyticsDays(businessId))

        then()
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(days, response.body<AnalyticsDays>())
    }

    @Test
    fun `should return unprocessable entity for an invalid range`() = routeTest {
        given()
        val useCase: GetAnalyticsDays = mockk()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        coEvery { useCase.invoke(userId, businessId, from, to) } returns
            Result.failure(GetAnalyticsDays.Error.RangeInvalid())
        serve(useCase, userId)

        whenn()
        val response = createTestClient().get(analyticsDays(businessId))

        then()
        assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
        assertEquals(AppointmentErrorCodes.ANALYTICS_RANGE_INVALID, response.body<SimpleServerError>().errorCode)
    }

    @Test
    fun `should return forbidden for a caller who is neither the owner nor an employee`() = routeTest {
        given()
        val useCase: GetAnalyticsDays = mockk()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        coEvery { useCase.invoke(userId, businessId, from, to) } returns
            Result.failure(GetAnalyticsDays.Error.AccessDenied())
        serve(useCase, userId)

        whenn()
        val response = createTestClient().get(analyticsDays(businessId))

        then()
        assertEquals(HttpStatusCode.Forbidden, response.status)
        assertEquals(AppointmentErrorCodes.ANALYTICS_ACCESS_DENIED, response.body<SimpleServerError>().errorCode)
    }

    @Test
    fun `should return forbidden when the caller is a suspended employee`() = routeTest {
        given()
        val useCase: GetAnalyticsDays = mockk()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        coEvery { useCase.invoke(userId, businessId, from, to) } returns Result.failure(EmployeeAccessSuspended())
        serve(useCase, userId)

        whenn()
        val response = createTestClient().get(analyticsDays(businessId))

        then()
        assertEquals(HttpStatusCode.Forbidden, response.status)
        assertEquals(PermissionErrorCodes.EMPLOYEE_ACCESS_SUSPENDED, response.body<SimpleServerError>().errorCode)
    }

    @Test
    fun `should return not found for a business that doesn't take appointments`() = routeTest {
        given()
        val useCase: GetAnalyticsDays = mockk()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        coEvery { useCase.invoke(userId, businessId, from, to) } returns Result.failure(Error.NotFound())
        serve(useCase, userId)

        whenn()
        val response = createTestClient().get(analyticsDays(businessId))

        then()
        assertEquals(HttpStatusCode.NotFound, response.status)
    }

    @Test
    fun `should return unauthorized without a signed-in caller`() = routeTest {
        given()
        val useCase: GetAnalyticsDays = mockk()
        serve(useCase, userId = null)

        whenn()
        val response = createTestClient().get(analyticsDays(Uuid.random()))

        then()
        assertEquals(HttpStatusCode.Unauthorized, response.status)
    }
}
