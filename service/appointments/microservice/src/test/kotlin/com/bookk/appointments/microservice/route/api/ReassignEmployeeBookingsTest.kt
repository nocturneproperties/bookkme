package com.bookk.appointments.microservice.route.api

import com.bookk.appointments.domain.api.entity.AppointmentErrorCodes
import com.bookk.appointments.domain.api.entity.EmployeeReassignment
import com.bookk.appointments.domain.api.entity.ReassignmentResult
import com.bookk.appointments.domain.api.entity.ReassignmentResult.NotMovedBooking
import com.bookk.appointments.domain.api.operation.ReassignEmployeeBookings
import com.bookk.appointments.microservice.route.AppointmentsRouting.Api
import com.bookk.core.domain.entity.BusinessError
import com.bookk.core.domain.entity.CoreErrorCodes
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
import io.ktor.client.statement.HttpResponse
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

internal class ReassignEmployeeBookingsTest {

    private fun ApplicationTestBuilder.signedInAs(userId: Uuid, useCase: ReassignEmployeeBookings) {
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
            routeUnderTest = { appointment() },
        )
    }

    private suspend fun ApplicationTestBuilder.postReassignment(
        businessId: Uuid,
        reassignment: EmployeeReassignment,
    ): HttpResponse {
        return createTestClient().post(Api.Appointment.Reassign(businessId = businessId)) { setBody(reassignment) }
    }

    private suspend fun ApplicationTestBuilder.answerFor(failure: Throwable): HttpResponse {
        val useCase: ReassignEmployeeBookings = mockk()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val reassignment = EmployeeReassignment.stub()
        coEvery { useCase.invoke(userId, businessId, reassignment) } returns Result.failure(failure)
        signedInAs(userId, useCase)
        return postReassignment(businessId, reassignment)
    }

    @Test
    fun `should return what was moved and what was not`() = routeTest {
        given()
        val useCase: ReassignEmployeeBookings = mockk()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val reassignment = EmployeeReassignment.stub()
        val result = ReassignmentResult.stub(
            movedAppointments = 3,
            movedRequests = 1,
            notMovedAppointments = listOf(NotMovedBooking.stub()),
        )
        coEvery { useCase.invoke(userId, businessId, reassignment) } returns Result.success(result)
        signedInAs(userId, useCase)

        whenn()
        val response = postReassignment(businessId, reassignment)

        then()
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(result, response.body<ReassignmentResult>())
    }

    @Test
    fun `should return unauthorized without authentication`() = routeTest {
        given()
        val useCase: ReassignEmployeeBookings = mockk()
        setupApplication(
            extension = { install(Authentication) { bearer { authenticate { null } } } },
            diModule = module { single { useCase } },
            routeUnderTest = { appointment() },
        )

        whenn()
        val response = postReassignment(Uuid.random(), EmployeeReassignment.stub())

        then()
        assertEquals(HttpStatusCode.Unauthorized, response.status)
        coVerify(exactly = 0) { useCase.invoke(any(), any(), any()) }
    }

    @Test
    fun `should return unprocessable entity when both employees are the same`() = routeTest {
        given()

        whenn()
        val response = answerFor(ReassignEmployeeBookings.Error.SameEmployee())

        then()
        assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
        assertEquals(AppointmentErrorCodes.REASSIGN_SAME_EMPLOYEE, response.body<SimpleServerError>().errorCode)
    }

    @Test
    fun `should return not found when the caller lacks the appointments update grant`() = routeTest {
        given()

        whenn()
        val response = answerFor(Error.OperationNotAllowed())

        then()
        assertEquals(HttpStatusCode.NotFound, response.status)
    }

    @Test
    fun `should return forbidden for a suspended caller`() = routeTest {
        given()

        whenn()
        val response = answerFor(EmployeeAccessSuspended())

        then()
        assertEquals(HttpStatusCode.Forbidden, response.status)
        assertEquals(PermissionErrorCodes.EMPLOYEE_ACCESS_SUSPENDED, response.body<SimpleServerError>().errorCode)
    }

    @Test
    fun `should pass on the business service's answer about the target employee`() = routeTest {
        given()

        whenn()
        val response =
            answerFor(BusinessError(HttpStatusCode.UnprocessableEntity.value, 200033, "Employee is suspended"))

        then()
        assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
        assertEquals(200033, response.body<SimpleServerError>().errorCode)
    }

    @Test
    fun `should return conflict when the transaction keeps conflicting`() = routeTest {
        given()

        whenn()
        val response = answerFor(Error.TransactionConflict("conflict", ConcurrentModificationException()))

        then()
        assertEquals(HttpStatusCode.Conflict, response.status)
        assertEquals(CoreErrorCodes.TRANSACTION_CONFLICT, response.body<SimpleServerError>().errorCode)
    }
}
