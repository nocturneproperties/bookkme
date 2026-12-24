package com.bookk.appointments.microservice.route.api

import com.bookk.appointments.domain.api.entity.Appointment
import com.bookk.appointments.domain.api.entity.AppointmentRequest
import com.bookk.appointments.domain.api.operation.GetAppointmentRequest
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
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class GetAppointmentRequestTest {

    private fun ApplicationTestBuilder.signedInAs(userId: Uuid, useCase: GetAppointmentRequest) {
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

    private suspend fun ApplicationTestBuilder.answerFor(failure: Throwable): HttpResponse {
        val useCase: GetAppointmentRequest = mockk()
        val userId = Uuid.random()
        val requestId = Uuid.random()
        coEvery { useCase.invoke(userId, requestId) } returns Result.failure(failure)
        signedInAs(userId, useCase)
        return createTestClient().get(Api.Appointment.RequestId(id = requestId))
    }

    @Test
    fun `should return the request with its edit time`() = routeTest {
        given()
        val useCase: GetAppointmentRequest = mockk()
        val userId = Uuid.random()
        val request = AppointmentRequest.stub(editedAt = Instant.parse("2099-01-01T10:00:00Z"))
        coEvery { useCase.invoke(userId, request.id) } returns Result.success(request)
        signedInAs(userId, useCase)

        whenn()
        val response = createTestClient().get(Api.Appointment.RequestId(id = request.id))

        then()
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(request, response.body<AppointmentRequest>())
    }

    @Test
    fun `should return the appointments blocking the request`() = routeTest {
        given()
        val useCase: GetAppointmentRequest = mockk()
        val userId = Uuid.random()
        val request = AppointmentRequest.stub().copy(conflicts = listOf(Appointment.stub(), Appointment.stub()))
        coEvery { useCase.invoke(userId, request.id) } returns Result.success(request)
        signedInAs(userId, useCase)

        whenn()
        val response = createTestClient().get(Api.Appointment.RequestId(id = request.id))

        then()
        assertEquals(request.conflicts, response.body<AppointmentRequest>().conflicts)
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
    fun `should return not found when the caller lacks the view permission`() = routeTest {
        given()

        whenn()
        val response = answerFor(Error.OperationNotAllowed())

        then()
        assertEquals(HttpStatusCode.NotFound, response.status)
    }

    @Test
    fun `should return forbidden when the caller is a suspended employee`() = routeTest {
        given()

        whenn()
        val response = answerFor(EmployeeAccessSuspended())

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
        val useCase: GetAppointmentRequest = mockk()
        setupApplication(
            extension = {
                install(Authentication) {
                    bearer { authenticate { null } }
                }
            },
            diModule = module { single { useCase } },
            routeUnderTest = { requests() },
        )

        whenn()
        val response = createTestClient().get(Api.Appointment.RequestId(id = Uuid.random()))

        then()
        assertEquals(HttpStatusCode.Unauthorized, response.status)
        coVerify(exactly = 0) { useCase(any(), any()) }
    }
}
