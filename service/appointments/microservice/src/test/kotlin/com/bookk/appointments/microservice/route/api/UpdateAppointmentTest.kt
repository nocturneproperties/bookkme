package com.bookk.appointments.microservice.route.api

import com.bookk.appointments.domain.api.entity.Appointment
import com.bookk.appointments.domain.api.entity.AppointmentErrorCodes
import com.bookk.appointments.domain.api.entity.AppointmentStatus
import com.bookk.appointments.domain.api.entity.AppointmentStatusError
import com.bookk.appointments.domain.api.entity.AppointmentUpdate
import com.bookk.appointments.domain.api.entity.BookingConflictError
import com.bookk.appointments.domain.api.entity.BookingScheduleError
import com.bookk.appointments.domain.api.entity.ClientSnapshot
import com.bookk.appointments.domain.api.entity.EmployeeSnapshot
import com.bookk.appointments.domain.api.entity.ServiceSnapshot
import com.bookk.appointments.domain.api.operation.UpdateAppointment
import com.bookk.appointments.microservice.route.AppointmentsRouting.Api
import com.bookk.core.domain.entity.BusinessError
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
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.install
import io.ktor.server.auth.Authentication
import io.ktor.server.auth.bearer
import io.mockk.coEvery
import io.mockk.mockk
import org.joda.money.Money
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.koin.dsl.module
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class UpdateAppointmentTest {

    private val testAppointment = Appointment(
        id = Uuid.random(),
        initiatorUserId = Uuid.random(),
        businessId = Uuid.random(),
        employee = EmployeeSnapshot.stub(),
        client = ClientSnapshot(Uuid.random(), "Name", "123", "a@b.com", Uuid.random()),
        services = listOf(ServiceSnapshot.stub(price = Money.parse("USD 100"), duration = 30.minutes)),
        date = Instant.fromEpochMilliseconds(0),
        note = "Note",
        status = AppointmentStatus.SCHEDULED,
        cancellationReason = "",
        completedBy = null,
        priceAdjustment = null,
        createdAt = Instant.parse("2026-12-01T09:00:00Z"),
        requestedAt = Instant.parse("2026-11-30T18:30:00Z"),
        resolvedAt = Instant.parse("2026-12-02T10:00:00Z"),
    )

    private val testUpdate = AppointmentUpdate.stub(id = testAppointment.id)

    @Test
    fun `should update appointment successfully`() = routeTest {
        given()
        val useCase: UpdateAppointment = mockk()
        val userId = Uuid.random()

        coEvery { useCase.invoke(userId, any()) } returns Result.success(testAppointment)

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
        val response = client.put(Api.Appointment.Id(id = testAppointment.id)) {
            setBody(testUpdate)
        }

        then()
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(testAppointment, response.body<Appointment>())
    }

    @Test
    fun `should return unauthorized when updating appointment without authentication`() = routeTest {
        given()
        val useCase: UpdateAppointment = mockk()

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
        val response = client.put(Api.Appointment.Id(id = testAppointment.id)) {
            setBody(testUpdate)
        }

        then()
        assertEquals(HttpStatusCode.Unauthorized, response.status)
    }

    @Test
    fun `should return unprocessable entity when the time is outside the business working hours`() = routeTest {
        given()
        val useCase: UpdateAppointment = mockk()
        val userId = Uuid.random()

        coEvery {
            useCase.invoke(
                userId,
                any(),
            )
        } returns Result.failure(BookingScheduleError.BusinessTimeNotAllowed())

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
        val response = client.put(Api.Appointment.Id(id = testAppointment.id)) {
            setBody(testUpdate)
        }

        then()
        assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
        val body = response.body<SimpleServerError>()
        assertEquals(AppointmentErrorCodes.BUSINESS_TIME_NOT_ALLOWED, body.errorCode)
    }

    @Test
    fun `should return unprocessable entity when the time is outside the employee working hours`() = routeTest {
        given()
        val useCase: UpdateAppointment = mockk()
        val userId = Uuid.random()

        coEvery {
            useCase.invoke(
                userId,
                any(),
            )
        } returns Result.failure(BookingScheduleError.EmployeeTimeNotAllowed())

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
        val response = client.put(Api.Appointment.Id(id = testAppointment.id)) {
            setBody(testUpdate)
        }

        then()
        assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
        val body = response.body<SimpleServerError>()
        assertEquals(AppointmentErrorCodes.EMPLOYEE_TIME_NOT_ALLOWED, body.errorCode)
    }

    @Test
    fun `should return unprocessable entity when appointment is cancelled`() = routeTest {
        given()
        val useCase: UpdateAppointment = mockk()
        val userId = Uuid.random()

        coEvery {
            useCase.invoke(
                userId,
                any(),
            )
        } returns Result.failure(AppointmentStatusError.AlreadyCancelled())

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
        val response = client.put(Api.Appointment.Id(id = testAppointment.id)) {
            setBody(testUpdate)
        }

        then()
        assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
        val body = response.body<SimpleServerError>()
        assertEquals(AppointmentErrorCodes.APPOINTMENT_ALREADY_CANCELED, body.errorCode)
    }

    @Test
    fun `should return the preserved completed outcome after editing details`() = routeTest {
        given()
        val useCase: UpdateAppointment = mockk()
        val userId = Uuid.random()

        coEvery {
            useCase.invoke(
                userId,
                any(),
            )
        } returns Result.success(testAppointment.copy(status = AppointmentStatus.COMPLETED))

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
        val response = client.put(Api.Appointment.Id(id = testAppointment.id)) {
            setBody(testUpdate)
        }

        then()
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(AppointmentStatus.COMPLETED, response.body<Appointment>().status)
    }

    @Test
    fun `should return the preserved no-show outcome after editing details`() = routeTest {
        given()
        val useCase: UpdateAppointment = mockk()
        val userId = Uuid.random()

        coEvery {
            useCase.invoke(
                userId,
                any(),
            )
        } returns Result.success(testAppointment.copy(status = AppointmentStatus.NO_SHOW))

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
        val response = client.put(Api.Appointment.Id(id = testAppointment.id)) {
            setBody(testUpdate)
        }

        then()
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(AppointmentStatus.NO_SHOW, response.body<Appointment>().status)
    }

    @Test
    fun `should return unprocessable entity when the business does not work on the date`() = routeTest {
        given()
        val useCase: UpdateAppointment = mockk()
        val userId = Uuid.random()

        coEvery {
            useCase.invoke(
                userId,
                any(),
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
        val response = client.put(Api.Appointment.Id(id = testAppointment.id)) {
            setBody(testUpdate)
        }

        then()
        assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
        val body = response.body<SimpleServerError>()
        assertEquals(AppointmentErrorCodes.BUSINESS_DATE_NOT_ALLOWED, body.errorCode)
    }

    @Test
    fun `should return unprocessable entity when the employee does not work on the date`() = routeTest {
        given()
        val useCase: UpdateAppointment = mockk()
        val userId = Uuid.random()

        coEvery {
            useCase.invoke(
                userId,
                any(),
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
        val response = client.put(Api.Appointment.Id(id = testAppointment.id)) {
            setBody(testUpdate)
        }

        then()
        assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
        val body = response.body<SimpleServerError>()
        assertEquals(AppointmentErrorCodes.EMPLOYEE_DATE_NOT_ALLOWED, body.errorCode)
    }

    @Test
    fun `should return unprocessable entity when the service selection is invalid`() = routeTest {
        given()
        val useCase: UpdateAppointment = mockk()
        val userId = Uuid.random()
        coEvery { useCase.invoke(userId, testUpdate) } returns
            Result.failure(UpdateAppointment.Error.InvalidServiceSelection())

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
        val response = client.put(Api.Appointment.Id(id = testAppointment.id)) {
            setBody(testUpdate)
        }

        then()
        assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
        assertEquals(AppointmentErrorCodes.SERVICE_SELECTION_INVALID, response.body<SimpleServerError>().errorCode)
    }

    @Test
    fun `should return not found when the new employee does not exist`() = routeTest {
        given()
        val useCase: UpdateAppointment = mockk()
        val userId = Uuid.random()
        coEvery { useCase.invoke(userId, testUpdate) } returns
            Result.failure(BusinessError(HttpStatusCode.NotFound.value, 200024, "Employee with this id is missing"))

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
        val response = client.put(Api.Appointment.Id(id = testAppointment.id)) {
            setBody(testUpdate)
        }

        then()
        assertEquals(HttpStatusCode.NotFound, response.status)
        assertEquals(200024, response.body<SimpleServerError>().errorCode)
    }

    @Test
    fun `should return unprocessable entity when the new employee is suspended`() = routeTest {
        given()
        val useCase: UpdateAppointment = mockk()
        val userId = Uuid.random()
        coEvery { useCase.invoke(userId, testUpdate) } returns
            Result.failure(
                BusinessError(
                    HttpStatusCode.UnprocessableEntity.value,
                    200033,
                    "Employee is suspended and cannot be booked",
                ),
            )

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
        val response = client.put(Api.Appointment.Id(id = testAppointment.id)) {
            setBody(testUpdate)
        }

        then()
        assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
        assertEquals(200033, response.body<SimpleServerError>().errorCode)
    }

    @Test
    fun `should return unprocessable entity when an added service is not found`() = routeTest {
        given()
        val useCase: UpdateAppointment = mockk()
        val userId = Uuid.random()
        coEvery { useCase.invoke(userId, testUpdate) } returns
            Result.failure(
                BusinessError(HttpStatusCode.UnprocessableEntity.value, 200013, "One or more services not found"),
            )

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
        val response = client.put(Api.Appointment.Id(id = testAppointment.id)) {
            setBody(testUpdate)
        }

        then()
        assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
        assertEquals(200013, response.body<SimpleServerError>().errorCode)
    }

    @Test
    fun `should return bad request when the path id differs from the body id`() = routeTest {
        given()
        val useCase: UpdateAppointment = mockk()
        val userId = Uuid.random()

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
        val response = client.put(Api.Appointment.Id(id = Uuid.random())) {
            setBody(testUpdate)
        }

        then()
        assertEquals(HttpStatusCode.BadRequest, response.status)
    }

    @Test
    fun `should return unprocessable entity when the appointment ended more than a week ago`() = routeTest {
        given()
        val useCase: UpdateAppointment = mockk()
        val userId = Uuid.random()

        coEvery {
            useCase.invoke(
                userId,
                any(),
            )
        } returns Result.failure(AppointmentStatusError.EditWindowClosed())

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
        val response = client.put(Api.Appointment.Id(id = testAppointment.id)) {
            setBody(testUpdate)
        }

        then()
        assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
        val body = response.body<SimpleServerError>()
        assertEquals(AppointmentErrorCodes.APPOINTMENT_EDIT_WINDOW_CLOSED, body.errorCode)
    }

    @Test
    fun `should return unprocessable entity when the employee already has a booking at that time`() = routeTest {
        given()
        val useCase: UpdateAppointment = mockk()
        val userId = Uuid.random()
        coEvery { useCase.invoke(userId, any()) } returns Result.failure(BookingConflictError.EmployeeBusy())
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
        val response = createTestClient().put(Api.Appointment.Id(id = testAppointment.id)) { setBody(testUpdate) }

        then()
        assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
        assertEquals(AppointmentErrorCodes.EMPLOYEE_BUSY, response.body<SimpleServerError>().errorCode)
    }

    @Test
    fun `should return unprocessable entity when the employee leaves before the appointment ends`() = routeTest {
        given()
        val useCase: UpdateAppointment = mockk()
        val userId = Uuid.random()
        coEvery { useCase.invoke(userId, any()) } returns Result.failure(UpdateAppointment.Error.EmployeeLeaving())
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
        val response = createTestClient().put(Api.Appointment.Id(id = testAppointment.id)) { setBody(testUpdate) }

        then()
        assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
        assertEquals(AppointmentErrorCodes.EMPLOYEE_LEAVING, response.body<SimpleServerError>().errorCode)
    }
}
