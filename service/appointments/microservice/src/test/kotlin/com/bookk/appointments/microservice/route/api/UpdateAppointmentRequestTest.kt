package com.bookk.appointments.microservice.route.api

import com.bookk.appointments.domain.api.entity.AppointmentErrorCodes
import com.bookk.appointments.domain.api.entity.AppointmentRequest
import com.bookk.appointments.domain.api.entity.AppointmentRequestStatusError
import com.bookk.appointments.domain.api.entity.AppointmentRequestUpdate
import com.bookk.appointments.domain.api.entity.BookingConflictError
import com.bookk.appointments.domain.api.entity.BookingScheduleError
import com.bookk.appointments.domain.api.operation.UpdateAppointmentRequest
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
import io.ktor.client.plugins.resources.put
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

internal class UpdateAppointmentRequestTest {

    private fun ApplicationTestBuilder.signedInAs(userId: Uuid, useCase: UpdateAppointmentRequest) {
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
            routeUnderTest = { requests() },
        )
    }

    private suspend fun ApplicationTestBuilder.putUpdate(update: AppointmentRequestUpdate): HttpResponse {
        return createTestClient().put(Api.Appointment.RequestId(id = update.id)) { setBody(update) }
    }

    private suspend fun ApplicationTestBuilder.answerFor(failure: Throwable): HttpResponse {
        val useCase: UpdateAppointmentRequest = mockk()
        val userId = Uuid.random()
        val update = AppointmentRequestUpdate.stub()
        coEvery { useCase.invoke(userId, update) } returns Result.failure(failure)
        signedInAs(userId, useCase)
        return putUpdate(update)
    }

    @Test
    fun `should return the edited request`() = routeTest {
        given()
        val useCase: UpdateAppointmentRequest = mockk()
        val userId = Uuid.random()
        val edited = AppointmentRequest.stub()
        val update = AppointmentRequestUpdate.stub(id = edited.id)
        coEvery { useCase.invoke(userId, update) } returns Result.success(edited)
        signedInAs(userId, useCase)

        whenn()
        val response = putUpdate(update)

        then()
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(edited, response.body<AppointmentRequest>())
    }

    @Test
    fun `should return bad request when the path id differs from the body id`() = routeTest {
        given()
        val useCase: UpdateAppointmentRequest = mockk()
        signedInAs(Uuid.random(), useCase)

        whenn()
        val response = createTestClient().put(Api.Appointment.RequestId(id = Uuid.random())) {
            setBody(AppointmentRequestUpdate.stub())
        }

        then()
        assertEquals(HttpStatusCode.BadRequest, response.status)
        coVerify(exactly = 0) { useCase.invoke(any(), any()) }
    }

    @Test
    fun `should return unauthorized without authentication`() = routeTest {
        given()
        val useCase: UpdateAppointmentRequest = mockk()
        setupApplication(
            extension = { install(Authentication) { bearer { authenticate { null } } } },
            diModule = module { single { useCase } },
            routeUnderTest = { requests() },
        )

        whenn()
        val response = putUpdate(AppointmentRequestUpdate.stub())

        then()
        assertEquals(HttpStatusCode.Unauthorized, response.status)
    }

    @Test
    fun `should return not found when the request does not exist`() = routeTest {
        given()

        whenn()
        val response = answerFor(Error.NotFound())

        then()
        assertEquals(HttpStatusCode.NotFound, response.status)
    }

    @Test
    fun `should return not found when the caller may not edit the request`() = routeTest {
        given()

        whenn()
        val response = answerFor(Error.OperationNotAllowed())

        then()
        assertEquals(HttpStatusCode.NotFound, response.status)
    }

    @Test
    fun `should return forbidden for a suspended employee`() = routeTest {
        given()

        whenn()
        val response = answerFor(EmployeeAccessSuspended())

        then()
        assertEquals(HttpStatusCode.Forbidden, response.status)
        assertEquals(PermissionErrorCodes.EMPLOYEE_ACCESS_SUSPENDED, response.body<SimpleServerError>().errorCode)
    }

    @Test
    fun `should return conflict when the request changed meanwhile`() = routeTest {
        given()

        whenn()
        val response = answerFor(Error.TransactionConflict("changed", ConcurrentModificationException()))

        then()
        assertEquals(HttpStatusCode.Conflict, response.status)
        assertEquals(CoreErrorCodes.TRANSACTION_CONFLICT, response.body<SimpleServerError>().errorCode)
    }

    @Test
    fun `should answer SERVICE_SELECTION_INVALID`() = routeTest {
        given()

        whenn()
        val response = answerFor(UpdateAppointmentRequest.Error.InvalidServiceSelection())

        then()
        assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
        assertEquals(AppointmentErrorCodes.SERVICE_SELECTION_INVALID, response.body<SimpleServerError>().errorCode)
    }

    @Test
    fun `should answer DATE_IN_PAST`() = routeTest {
        given()

        whenn()
        val response = answerFor(UpdateAppointmentRequest.Error.DateInThePastNotAllowed())

        then()
        assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
        assertEquals(AppointmentErrorCodes.DATE_IN_PAST, response.body<SimpleServerError>().errorCode)
    }

    @Test
    fun `should answer EMPLOYEE_LEAVING`() = routeTest {
        given()

        whenn()
        val response = answerFor(UpdateAppointmentRequest.Error.EmployeeLeaving())

        then()
        assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
        assertEquals(AppointmentErrorCodes.EMPLOYEE_LEAVING, response.body<SimpleServerError>().errorCode)
    }

    @Test
    fun `should answer REQUEST_ALREADY_APPROVED`() = routeTest {
        given()

        whenn()
        val response = answerFor(AppointmentRequestStatusError.AlreadyApproved())

        then()
        assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
        assertEquals(AppointmentErrorCodes.REQUEST_ALREADY_APPROVED, response.body<SimpleServerError>().errorCode)
    }

    @Test
    fun `should answer REQUEST_ALREADY_DECLINED`() = routeTest {
        given()

        whenn()
        val response = answerFor(AppointmentRequestStatusError.AlreadyDeclined())

        then()
        assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
        assertEquals(AppointmentErrorCodes.REQUEST_ALREADY_DECLINED, response.body<SimpleServerError>().errorCode)
    }

    @Test
    fun `should answer BUSINESS_DATE_NOT_ALLOWED`() = routeTest {
        given()

        whenn()
        val response = answerFor(BookingScheduleError.BusinessDateNotAllowed())

        then()
        assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
        assertEquals(AppointmentErrorCodes.BUSINESS_DATE_NOT_ALLOWED, response.body<SimpleServerError>().errorCode)
    }

    @Test
    fun `should answer BUSINESS_TIME_NOT_ALLOWED`() = routeTest {
        given()

        whenn()
        val response = answerFor(BookingScheduleError.BusinessTimeNotAllowed())

        then()
        assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
        assertEquals(AppointmentErrorCodes.BUSINESS_TIME_NOT_ALLOWED, response.body<SimpleServerError>().errorCode)
    }

    @Test
    fun `should answer EMPLOYEE_DATE_NOT_ALLOWED`() = routeTest {
        given()

        whenn()
        val response = answerFor(BookingScheduleError.EmployeeDateNotAllowed())

        then()
        assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
        assertEquals(AppointmentErrorCodes.EMPLOYEE_DATE_NOT_ALLOWED, response.body<SimpleServerError>().errorCode)
    }

    @Test
    fun `should answer EMPLOYEE_TIME_NOT_ALLOWED`() = routeTest {
        given()

        whenn()
        val response = answerFor(BookingScheduleError.EmployeeTimeNotAllowed())

        then()
        assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
        assertEquals(AppointmentErrorCodes.EMPLOYEE_TIME_NOT_ALLOWED, response.body<SimpleServerError>().errorCode)
    }

    @Test
    fun `should answer EMPLOYEE_BUSY`() = routeTest {
        given()

        whenn()
        val response = answerFor(BookingConflictError.EmployeeBusy())

        then()
        assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
        assertEquals(AppointmentErrorCodes.EMPLOYEE_BUSY, response.body<SimpleServerError>().errorCode)
    }

    @Test
    fun `should pass on the business answer for a missing employee`() = routeTest {
        given()

        whenn()
        val response =
            answerFor(BusinessError(HttpStatusCode.NotFound.value, 200024, "Employee with this id is missing"))

        then()
        assertEquals(HttpStatusCode.NotFound, response.status)
        assertEquals(200024, response.body<SimpleServerError>().errorCode)
    }
}
