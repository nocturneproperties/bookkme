package com.bookk.appointments.microservice.route.api

import com.bookk.appointments.domain.api.entity.Appointment
import com.bookk.appointments.domain.api.entity.AppointmentErrorCodes
import com.bookk.appointments.domain.api.entity.AppointmentRequestStatusError
import com.bookk.appointments.domain.api.entity.BookingScheduleError
import com.bookk.appointments.domain.api.operation.CreateAppointment
import com.bookk.appointments.microservice.route.AppointmentsRouting
import com.bookk.appointments.microservice.route.api.BookingErrorFixtures.assertBusyWithConflicts
import com.bookk.appointments.microservice.route.api.BookingErrorFixtures.assertOutsideWorkingHours
import com.bookk.appointments.microservice.route.api.model.AppointmentRequestId
import com.bookk.business.domain.api.appointment.operation.GetAppointmentRescheduleContext
import com.bookk.business.domain.api.error.BusinessErrorCodes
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
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.install
import io.ktor.server.auth.Authentication
import io.ktor.server.auth.bearer
import io.mockk.coEvery
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.koin.dsl.module
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class CreateAppointmentTest {

    @Test
    fun `should create appointment successfully`() = routeTest {
        given()
        val useCase: CreateAppointment = mockk()
        val requestId = Uuid.random()
        val userId = Uuid.random()
        val appointment = Appointment.stub(
            initiatorUserId = userId,
            createdAt = Instant.parse("2026-12-01T09:00:00Z"),
            requestedAt = Instant.parse("2026-11-30T18:30:00Z"),
        )

        coEvery { useCase.invoke(userId, requestId) } returns Result.success(appointment)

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
            diModule = module {
                single { useCase }
            },
            routeUnderTest = {
                appointment()
            },
        )

        whenn()
        val client = createTestClient()
        val response = client.post(AppointmentsRouting.Api.Appointment()) {
            setBody(AppointmentRequestId(requestId))
        }

        then()
        assertEquals(HttpStatusCode.OK, response.status, "Response status: ${response.status}")
        assertEquals(appointment, response.body<Appointment>())
    }

    @Test
    fun `should return unprocessable entity when the time is outside the business working hours`() = routeTest {
        given()
        val useCase: CreateAppointment = mockk()
        val requestId = Uuid.random()
        val userId = Uuid.random()

        coEvery {
            useCase.invoke(
                userId,
                requestId,
            )
        } returns Result.failure(BookingErrorFixtures.businessTimeNotAllowed())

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
            diModule = module {
                single { useCase }
            },
            routeUnderTest = {
                appointment()
            },
        )

        whenn()
        val client = createTestClient()
        val response = client.post(AppointmentsRouting.Api.Appointment()) {
            setBody(AppointmentRequestId(requestId))
        }

        then()
        response.assertOutsideWorkingHours(AppointmentErrorCodes.BUSINESS_TIME_NOT_ALLOWED)
    }

    @Test
    fun `should return unprocessable entity when the time is outside the employee working hours`() = routeTest {
        given()
        val useCase: CreateAppointment = mockk()
        val requestId = Uuid.random()
        val userId = Uuid.random()

        coEvery {
            useCase.invoke(
                userId,
                requestId,
            )
        } returns Result.failure(BookingErrorFixtures.employeeTimeNotAllowed())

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
            diModule = module {
                single { useCase }
            },
            routeUnderTest = {
                appointment()
            },
        )

        whenn()
        val client = createTestClient()
        val response = client.post(AppointmentsRouting.Api.Appointment()) {
            setBody(AppointmentRequestId(requestId))
        }

        then()
        response.assertOutsideWorkingHours(AppointmentErrorCodes.EMPLOYEE_TIME_NOT_ALLOWED)
    }

    @Test
    fun `should return unprocessable entity when the business does not work on the date`() = routeTest {
        given()
        val useCase: CreateAppointment = mockk()
        val requestId = Uuid.random()
        val userId = Uuid.random()

        coEvery {
            useCase.invoke(
                userId,
                requestId,
            )
        } returns Result.failure(BookingScheduleError.BusinessDateNotAllowed())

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
            diModule = module {
                single { useCase }
            },
            routeUnderTest = {
                appointment()
            },
        )

        whenn()
        val client = createTestClient()
        val response = client.post(AppointmentsRouting.Api.Appointment()) {
            setBody(AppointmentRequestId(requestId))
        }

        then()
        assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
        val body = response.body<SimpleServerError>()
        assertEquals(AppointmentErrorCodes.BUSINESS_DATE_NOT_ALLOWED, body.errorCode)
    }

    @Test
    fun `should return unprocessable entity when the employee does not work on the date`() = routeTest {
        given()
        val useCase: CreateAppointment = mockk()
        val requestId = Uuid.random()
        val userId = Uuid.random()

        coEvery {
            useCase.invoke(
                userId,
                requestId,
            )
        } returns Result.failure(BookingScheduleError.EmployeeDateNotAllowed())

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
            diModule = module {
                single { useCase }
            },
            routeUnderTest = {
                appointment()
            },
        )

        whenn()
        val client = createTestClient()
        val response = client.post(AppointmentsRouting.Api.Appointment()) {
            setBody(AppointmentRequestId(requestId))
        }

        then()
        assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
        val body = response.body<SimpleServerError>()
        assertEquals(AppointmentErrorCodes.EMPLOYEE_DATE_NOT_ALLOWED, body.errorCode)
    }

    @Test
    fun `should return unauthorized when creating appointment without authentication`() = routeTest {
        given()
        val useCase: CreateAppointment = mockk()

        setupApplication(
            extension = {
                install(Authentication) {
                    bearer { authenticate { null } }
                }
            },
            diModule = module {
                single { useCase }
            },
            routeUnderTest = {
                appointment()
            },
        )

        whenn()
        val client = createTestClient()
        val response = client.post(AppointmentsRouting.Api.Appointment()) {
            setBody(AppointmentRequestId(Uuid.random()))
        }

        then()
        assertEquals(HttpStatusCode.Unauthorized, response.status)
    }

    @Test
    fun `should return unprocessable entity when request is already declined`() = routeTest {
        given()
        val useCase: CreateAppointment = mockk()
        val requestId = Uuid.random()
        val userId = Uuid.random()
        coEvery { useCase.invoke(userId, requestId) } returns
            Result.failure(AppointmentRequestStatusError.AlreadyDeclined())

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

        whenn()
        val client = createTestClient()
        val response = client.post(AppointmentsRouting.Api.Appointment()) {
            setBody(AppointmentRequestId(requestId))
        }

        then()
        assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
        assertEquals(AppointmentErrorCodes.REQUEST_ALREADY_DECLINED, response.body<SimpleServerError>().errorCode)
    }

    @Test
    fun `should return unprocessable entity when request is already approved`() = routeTest {
        given()
        val useCase: CreateAppointment = mockk()
        val requestId = Uuid.random()
        val userId = Uuid.random()
        coEvery { useCase.invoke(userId, requestId) } returns
            Result.failure(AppointmentRequestStatusError.AlreadyApproved())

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

        whenn()
        val client = createTestClient()
        val response = client.post(AppointmentsRouting.Api.Appointment()) {
            setBody(AppointmentRequestId(requestId))
        }

        then()
        assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
        assertEquals(AppointmentErrorCodes.REQUEST_ALREADY_APPROVED, response.body<SimpleServerError>().errorCode)
    }

    @Test
    fun `should return unprocessable entity when the requested employee is suspended`() = routeTest {
        given()
        val useCase: CreateAppointment = mockk()
        val requestId = Uuid.random()
        val userId = Uuid.random()
        coEvery { useCase.invoke(userId, requestId) } returns
            Result.failure(GetAppointmentRescheduleContext.Error.EmployeeSuspended())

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

        whenn()
        val client = createTestClient()
        val response = client.post(AppointmentsRouting.Api.Appointment()) {
            setBody(AppointmentRequestId(requestId))
        }

        then()
        assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
        assertEquals(BusinessErrorCodes.BUSINESS_EMPLOYEE_SUSPENDED, response.body<SimpleServerError>().errorCode)
    }

    @Test
    fun `should return unprocessable entity when the employee leaves before the appointment ends`() = routeTest {
        given()
        val useCase: CreateAppointment = mockk()
        val requestId = Uuid.random()
        val userId = Uuid.random()
        coEvery { useCase.invoke(userId, requestId) } returns
            Result.failure(CreateAppointment.Error.EmployeeLeaving())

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

        whenn()
        val client = createTestClient()
        val response = client.post(AppointmentsRouting.Api.Appointment()) {
            setBody(AppointmentRequestId(requestId))
        }

        then()
        assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
        assertEquals(AppointmentErrorCodes.EMPLOYEE_LEAVING, response.body<SimpleServerError>().errorCode)
    }

    @Test
    fun `should return not found when the requested employee no longer exists`() = routeTest {
        given()
        val useCase: CreateAppointment = mockk()
        val requestId = Uuid.random()
        val userId = Uuid.random()
        coEvery { useCase.invoke(userId, requestId) } returns
            Result.failure(GetAppointmentRescheduleContext.Error.EmployeeNotFound())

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

        whenn()
        val client = createTestClient()
        val response = client.post(AppointmentsRouting.Api.Appointment()) {
            setBody(AppointmentRequestId(requestId))
        }

        then()
        assertEquals(HttpStatusCode.NotFound, response.status)
        assertEquals(BusinessErrorCodes.BUSINESS_EMPLOYEE_NOT_EXISTS, response.body<SimpleServerError>().errorCode)
    }

    @Test
    fun `should return unprocessable entity when the employee already has a booking at that time`() = routeTest {
        given()
        val useCase: CreateAppointment = mockk()
        val requestId = Uuid.random()
        val userId = Uuid.random()
        coEvery { useCase.invoke(userId, requestId) } returns Result.failure(BookingErrorFixtures.employeeBusy())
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

        whenn()
        val response = createTestClient().post(AppointmentsRouting.Api.Appointment()) {
            setBody(AppointmentRequestId(requestId))
        }

        then()
        response.assertBusyWithConflicts()
    }

    @Test
    fun `should keep the error code and message readable for apps that decode the plain error`() = routeTest {
        given()
        val useCase: CreateAppointment = mockk()
        val requestId = Uuid.random()
        val userId = Uuid.random()
        val error = BookingErrorFixtures.employeeBusy()
        coEvery { useCase.invoke(userId, requestId) } returns Result.failure(error)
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

        whenn()
        val response = createTestClient().post(AppointmentsRouting.Api.Appointment()) {
            setBody(AppointmentRequestId(requestId))
        }

        then()
        assertEquals(
            SimpleServerError(AppointmentErrorCodes.EMPLOYEE_BUSY, error.message),
            response.body<SimpleServerError>(),
        )
    }
}
