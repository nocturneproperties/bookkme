package com.bookk.appointments.microservice.route.api

import com.bookk.appointments.domain.api.entity.Appointment
import com.bookk.appointments.domain.api.entity.AppointmentRequest
import com.bookk.appointments.domain.api.entity.BookingByReference
import com.bookk.appointments.domain.api.operation.GetBookingByReference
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
import kotlin.uuid.Uuid

internal class GetBookingByReferenceTest {

    private fun ApplicationTestBuilder.signedInAs(userId: Uuid, useCase: GetBookingByReference) {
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

    private suspend fun ApplicationTestBuilder.answerFor(failure: Throwable): HttpResponse {
        val useCase: GetBookingByReference = mockk()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        coEvery { useCase.invoke(userId, businessId, 4_829_137) } returns Result.failure(failure)
        signedInAs(userId, useCase)
        return createTestClient().get(Api.Appointment.Reference(businessId = businessId, reference = 4_829_137))
    }

    @Test
    fun `should return the appointment and the request with the reference`() = routeTest {
        given()
        val useCase: GetBookingByReference = mockk()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val booking = BookingByReference(
            appointments = listOf(Appointment.stub(businessId = businessId, reference = 4_829_137)),
            requests = listOf(AppointmentRequest.stub(businessId = businessId, reference = 4_829_137)),
        )
        coEvery { useCase.invoke(userId, businessId, 4_829_137) } returns Result.success(booking)
        signedInAs(userId, useCase)

        whenn()
        val response = createTestClient().get(Api.Appointment.Reference(businessId = businessId, reference = 4_829_137))

        then()
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(booking, response.body<BookingByReference>())
    }

    @Test
    fun `should return only the request when the reference belongs to a request that was never approved`() =
        routeTest {
            given()
            val useCase: GetBookingByReference = mockk()
            val userId = Uuid.random()
            val businessId = Uuid.random()
            val booking = BookingByReference.stub(
                appointments = emptyList(),
                requests = listOf(AppointmentRequest.stub(reference = 4_829_137)),
            )
            coEvery { useCase.invoke(userId, businessId, 4_829_137) } returns Result.success(booking)
            signedInAs(userId, useCase)

            whenn()
            val response = createTestClient().get(
                Api.Appointment.Reference(businessId = businessId, reference = 4_829_137),
            )

            then()
            assertEquals(HttpStatusCode.OK, response.status)
            assertEquals(booking, response.body<BookingByReference>())
        }

    @Test
    fun `should return not found when no booking has the reference`() = routeTest {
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
        assertEquals(PermissionErrorCodes.EMPLOYEE_ACCESS_SUSPENDED, response.body<SimpleServerError>().errorCode)
    }

    @Test
    fun `should return unauthorized without authentication`() = routeTest {
        given()
        val useCase: GetBookingByReference = mockk()
        setupApplication(
            extension = {
                install(Authentication) {
                    bearer { authenticate { null } }
                }
            },
            diModule = module { single { useCase } },
            routeUnderTest = { appointment() },
        )

        whenn()
        val response = createTestClient().get(
            Api.Appointment.Reference(businessId = Uuid.random(), reference = 4_829_137),
        )

        then()
        assertEquals(HttpStatusCode.Unauthorized, response.status)
        coVerify(exactly = 0) { useCase(any(), any(), any()) }
    }
}
