package com.bookk.appointments.microservice.route.api

import com.bookk.appointments.domain.api.entity.Appointment
import com.bookk.appointments.domain.api.entity.AppointmentRequest
import com.bookk.appointments.domain.api.entity.BookingConflict
import com.bookk.appointments.domain.api.entity.BookingConflictPage
import com.bookk.appointments.domain.api.operation.GetBookingConflicts
import com.bookk.appointments.microservice.route.AppointmentsRouting.Api
import com.bookk.core.domain.entity.CoreErrorCodes
import com.bookk.core.domain.entity.Error
import com.bookk.core.domain.entity.PageError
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

internal class GetBookingConflictsTest {

    private fun ApplicationTestBuilder.serve(useCase: GetBookingConflicts, userId: Uuid?) {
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
            routeUnderTest = { requests() },
        )
    }

    @Test
    fun `should return a page of booking conflicts`() = routeTest {
        given()
        val useCase: GetBookingConflicts = mockk()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val employeeId = Uuid.random()
        val conflicts = listOf(
            BookingConflict.stub(
                request = AppointmentRequest.stub(businessId = businessId),
                appointments = listOf(Appointment.stub(businessId = businessId)),
            ),
        )
        coEvery { useCase.invoke(userId, businessId, employeeId, 10, "next") } returns
            Result.success(BookingConflictPage(conflicts, nextCursor = "after"))
        serve(useCase, userId)

        whenn()
        val response = createTestClient().get(
            Api.Appointment.RequestConflicts(
                businessId = businessId,
                employeeId = employeeId,
                limit = 10,
                cursor = "next",
            ),
        )

        then()
        assertEquals(HttpStatusCode.OK, response.status)
        val page = response.body<BookingConflictPage>()
        assertEquals(conflicts, page.data)
        assertEquals("after", page.nextCursor)
    }

    @Test
    fun `should read the first page of every employee when no query is given`() = routeTest {
        given()
        val useCase: GetBookingConflicts = mockk()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        coEvery { useCase.invoke(userId, businessId, null, null, null) } returns
            Result.success(BookingConflictPage(emptyList(), nextCursor = null))
        serve(useCase, userId)

        whenn()
        val response = createTestClient().get(Api.Appointment.RequestConflicts(businessId = businessId))

        then()
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(null, response.body<BookingConflictPage>().nextCursor)
        coVerify(exactly = 1) { useCase.invoke(userId, businessId, null, null, null) }
    }

    @Test
    fun `should return unprocessable entity for an invalid limit`() = routeTest {
        given()
        val useCase: GetBookingConflicts = mockk()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        coEvery { useCase.invoke(userId, businessId, null, 101, null) } returns
            Result.failure(PageError.LimitInvalid())
        serve(useCase, userId)

        whenn()
        val response = createTestClient().get(Api.Appointment.RequestConflicts(businessId = businessId, limit = 101))

        then()
        assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
        assertEquals(CoreErrorCodes.PAGE_LIMIT_INVALID, response.body<SimpleServerError>().errorCode)
    }

    @Test
    fun `should return unprocessable entity for an invalid cursor`() = routeTest {
        given()
        val useCase: GetBookingConflicts = mockk()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        coEvery { useCase.invoke(userId, businessId, null, null, "bad") } returns
            Result.failure(PageError.CursorInvalid())
        serve(useCase, userId)

        whenn()
        val response = createTestClient().get(Api.Appointment.RequestConflicts(businessId = businessId, cursor = "bad"))

        then()
        assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
        assertEquals(CoreErrorCodes.PAGE_CURSOR_INVALID, response.body<SimpleServerError>().errorCode)
    }

    @Test
    fun `should return not found when the caller has no appointments view grant`() = routeTest {
        given()
        val useCase: GetBookingConflicts = mockk()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        coEvery { useCase.invoke(userId, businessId, null, null, null) } returns
            Result.failure(Error.OperationNotAllowed())
        serve(useCase, userId)

        whenn()
        val response = createTestClient().get(Api.Appointment.RequestConflicts(businessId = businessId))

        then()
        assertEquals(HttpStatusCode.NotFound, response.status)
    }

    @Test
    fun `should return forbidden for a suspended employee`() = routeTest {
        given()
        val useCase: GetBookingConflicts = mockk()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        coEvery { useCase.invoke(userId, businessId, null, null, null) } returns
            Result.failure(EmployeeAccessSuspended())
        serve(useCase, userId)

        whenn()
        val response = createTestClient().get(Api.Appointment.RequestConflicts(businessId = businessId))

        then()
        assertEquals(HttpStatusCode.Forbidden, response.status)
        assertEquals(
            PermissionErrorCodes.EMPLOYEE_ACCESS_SUSPENDED,
            response.body<SimpleServerError>().errorCode,
        )
    }

    @Test
    fun `should return unauthorized without authentication`() = routeTest {
        given()
        val useCase: GetBookingConflicts = mockk()
        serve(useCase, userId = null)

        whenn()
        val response = createTestClient().get(Api.Appointment.RequestConflicts(businessId = Uuid.random()))

        then()
        assertEquals(HttpStatusCode.Unauthorized, response.status)
        coVerify(exactly = 0) { useCase.invoke(any(), any(), any(), any(), any()) }
    }
}
