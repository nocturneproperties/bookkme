package com.bookk.appointments.microservice.route.api

import com.bookk.appointments.domain.api.entity.AppointmentErrorCodes
import com.bookk.appointments.domain.api.entity.AppointmentRequestDraft
import com.bookk.appointments.domain.api.entity.BookingQuoteError
import com.bookk.appointments.domain.api.entity.BookingScheduleError
import com.bookk.appointments.domain.api.operation.CreateAppointmentRequest
import com.bookk.appointments.microservice.route.AppointmentsRouting.Api
import com.bookk.appointments.microservice.route.api.BookingErrorFixtures.assertBusyWithConflicts
import com.bookk.appointments.microservice.route.api.BookingErrorFixtures.assertOutsideWorkingHours
import com.bookk.business.domain.api.appointment.operation.GetAppointmentBookingContext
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
import kotlin.uuid.Uuid

internal class CreateAppointmentRequestTest {

    @Test
    fun `should create appointment request successfully`() = routeTest {
        given()
        val useCase: CreateAppointmentRequest = mockk()
        val userId = Uuid.random()
        val draft = AppointmentRequestDraft.stub()
        coEvery { useCase.invoke(userId, any(), false) } returns Result.success(Unit)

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

        whenn()
        val client = createTestClient()
        val response = client.post(Api.Appointment.Request()) {
            setBody(draft)
        }

        then()
        assertEquals(HttpStatusCode.NoContent, response.status)
    }

    @Test
    fun `should answer APPOINTMENTS_DEMO_RESTRICTED to a demo account`() =
        routeTest {
            given()
            val useCase: CreateAppointmentRequest = mockk()
            val userId = Uuid.random()
            coEvery { useCase.invoke(userId, any(), true) } returns
                Result.failure(CreateAppointmentRequest.Error.DemoRestricted())

            setupApplication(
                extension = {
                    install(Authentication) {
                        provider {
                            authenticate { context ->
                                context.principal(AppPrincipal(Uuid.random(), userId, Uuid.random(), isDemo = true))
                            }
                        }
                    }
                },
                diModule = module { single { useCase } },
                routeUnderTest = { requests() },
            )

            whenn()
            val response = createTestClient().post(Api.Appointment.Request()) {
                setBody(AppointmentRequestDraft.stub())
            }

            then()
            assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
            assertEquals(
                AppointmentErrorCodes.APPOINTMENTS_DEMO_RESTRICTED,
                response.body<SimpleServerError>().errorCode,
            )
        }

    @Test
    fun `should return unprocessable entity when the time is outside the business working hours`() = routeTest {
        given()
        val useCase: CreateAppointmentRequest = mockk()
        val userId = Uuid.random()
        val draft = AppointmentRequestDraft.stub()
        coEvery { useCase.invoke(userId, any(), false) } returns
            Result.failure(BookingErrorFixtures.businessTimeNotAllowed())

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

        whenn()
        val client = createTestClient()
        val response = client.post(Api.Appointment.Request()) {
            setBody(draft)
        }

        then()
        response.assertOutsideWorkingHours(AppointmentErrorCodes.BUSINESS_TIME_NOT_ALLOWED)
    }

    @Test
    fun `should return unprocessable entity when the time is outside the employee working hours`() = routeTest {
        given()
        val useCase: CreateAppointmentRequest = mockk()
        val userId = Uuid.random()
        val draft = AppointmentRequestDraft.stub()
        coEvery { useCase.invoke(userId, any(), false) } returns
            Result.failure(BookingErrorFixtures.employeeTimeNotAllowed())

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

        whenn()
        val client = createTestClient()
        val response = client.post(Api.Appointment.Request()) {
            setBody(draft)
        }

        then()
        response.assertOutsideWorkingHours(AppointmentErrorCodes.EMPLOYEE_TIME_NOT_ALLOWED)
    }

    @Test
    fun `should return unprocessable entity when the business does not work on the date`() = routeTest {
        given()
        val useCase: CreateAppointmentRequest = mockk()
        val userId = Uuid.random()
        val draft = AppointmentRequestDraft.stub()
        coEvery { useCase.invoke(userId, any(), false) } returns
            Result.failure(BookingScheduleError.BusinessDateNotAllowed())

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

        whenn()
        val client = createTestClient()
        val response = client.post(Api.Appointment.Request()) {
            setBody(draft)
        }

        then()
        assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
        assertEquals(AppointmentErrorCodes.BUSINESS_DATE_NOT_ALLOWED, response.body<SimpleServerError>().errorCode)
    }

    @Test
    fun `should return unprocessable entity when the employee does not work on the date`() = routeTest {
        given()
        val useCase: CreateAppointmentRequest = mockk()
        val userId = Uuid.random()
        val draft = AppointmentRequestDraft.stub()
        coEvery { useCase.invoke(userId, any(), false) } returns
            Result.failure(BookingScheduleError.EmployeeDateNotAllowed())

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

        whenn()
        val client = createTestClient()
        val response = client.post(Api.Appointment.Request()) {
            setBody(draft)
        }

        then()
        assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
        assertEquals(AppointmentErrorCodes.EMPLOYEE_DATE_NOT_ALLOWED, response.body<SimpleServerError>().errorCode)
    }

    @Test
    fun `should return unprocessable entity when date is in the past`() = routeTest {
        given()
        val useCase: CreateAppointmentRequest = mockk()
        val userId = Uuid.random()
        val draft = AppointmentRequestDraft.stub()
        coEvery { useCase.invoke(userId, any(), false) } returns
            Result.failure(CreateAppointmentRequest.Error.DateInThePastNotAllowed())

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

        whenn()
        val client = createTestClient()
        val response = client.post(Api.Appointment.Request()) {
            setBody(draft)
        }

        then()
        assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
        assertEquals(AppointmentErrorCodes.DATE_IN_PAST, response.body<SimpleServerError>().errorCode)
    }

    @Test
    fun `should return unprocessable entity when the client has too many pending requests`() = routeTest {
        given()
        val useCase: CreateAppointmentRequest = mockk()
        val userId = Uuid.random()
        val draft = AppointmentRequestDraft.stub()
        coEvery { useCase.invoke(userId, any(), false) } returns
            Result.failure(CreateAppointmentRequest.Error.PendingRequestsLimitReached())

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

        whenn()
        val client = createTestClient()
        val response = client.post(Api.Appointment.Request()) {
            setBody(draft)
        }

        then()
        assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
        assertEquals(
            AppointmentErrorCodes.PENDING_REQUESTS_LIMIT_REACHED,
            response.body<SimpleServerError>().errorCode,
        )
    }

    @Test
    fun `should return bad request when price changed`() = routeTest {
        given()
        val useCase: CreateAppointmentRequest = mockk()
        val userId = Uuid.random()
        val draft = AppointmentRequestDraft.stub()
        coEvery { useCase.invoke(userId, any(), false) } returns Result.failure(BookingQuoteError.PriceChanged())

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

        whenn()
        val client = createTestClient()
        val response = client.post(Api.Appointment.Request()) {
            setBody(draft)
        }

        then()
        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertEquals(AppointmentErrorCodes.PRICE_CHANGED, response.body<SimpleServerError>().errorCode)
    }

    @Test
    fun `should return bad request when duration changed`() = routeTest {
        given()
        val useCase: CreateAppointmentRequest = mockk()
        val userId = Uuid.random()
        val draft = AppointmentRequestDraft.stub()
        coEvery { useCase.invoke(userId, any(), false) } returns Result.failure(BookingQuoteError.DurationChanged())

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

        whenn()
        val client = createTestClient()
        val response = client.post(Api.Appointment.Request()) {
            setBody(draft)
        }

        then()
        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertEquals(AppointmentErrorCodes.DURATION_CHANGED, response.body<SimpleServerError>().errorCode)
    }

    @Test
    fun `should return bad request when services signature does not match`() = routeTest {
        given()
        val useCase: CreateAppointmentRequest = mockk()
        val userId = Uuid.random()
        val draft = AppointmentRequestDraft.stub()
        coEvery { useCase.invoke(userId, any(), false) } returns
            Result.failure(BookingQuoteError.ServicesSignatureMiss())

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

        whenn()
        val client = createTestClient()
        val response = client.post(Api.Appointment.Request()) {
            setBody(draft)
        }

        then()
        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertEquals(AppointmentErrorCodes.SERVICES_VALIDATION_FAILED, response.body<SimpleServerError>().errorCode)
    }

    @Test
    fun `should return unprocessable entity when token already used`() = routeTest {
        given()
        val useCase: CreateAppointmentRequest = mockk()
        val userId = Uuid.random()
        val draft = AppointmentRequestDraft.stub()
        coEvery { useCase.invoke(userId, any(), false) } returns Result.failure(BookingQuoteError.TokenAlreadyUsed())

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

        whenn()
        val client = createTestClient()
        val response = client.post(Api.Appointment.Request()) {
            setBody(draft)
        }

        then()
        assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
        assertEquals(AppointmentErrorCodes.QUOTE_TOKEN_ALREADY_USED, response.body<SimpleServerError>().errorCode)
    }

    @Test
    fun `should answer SERVICE_SELECTION_INVALID to an invalid service selection`() = routeTest {
        given()
        val useCase: CreateAppointmentRequest = mockk()
        val userId = Uuid.random()
        val draft = AppointmentRequestDraft.stub()
        coEvery { useCase.invoke(userId, any(), false) } returns
            Result.failure(CreateAppointmentRequest.Error.InvalidServiceSelection())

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

        whenn()
        val client = createTestClient()
        val response = client.post(Api.Appointment.Request()) {
            setBody(draft)
        }

        then()
        assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
        assertEquals(AppointmentErrorCodes.SERVICE_SELECTION_INVALID, response.body<SimpleServerError>().errorCode)
    }

    @Test
    fun `should answer OFFER_EXPIRED to an expired offer`() = routeTest {
        given()
        val useCase: CreateAppointmentRequest = mockk()
        val userId = Uuid.random()
        val draft = AppointmentRequestDraft.stub()
        coEvery { useCase.invoke(userId, any(), false) } returns Result.failure(BookingQuoteError.OfferExpired())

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

        whenn()
        val client = createTestClient()
        val response = client.post(Api.Appointment.Request()) {
            setBody(draft)
        }

        then()
        assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
        assertEquals(AppointmentErrorCodes.OFFER_EXPIRED, response.body<SimpleServerError>().errorCode)
    }

    @Test
    fun `should answer APPOINTMENTS_NOT_ENABLED when the business does not take appointments`() = routeTest {
        given()
        val useCase: CreateAppointmentRequest = mockk()
        val userId = Uuid.random()
        val draft = AppointmentRequestDraft.stub()
        coEvery { useCase.invoke(userId, any(), false) } returns
            Result.failure(CreateAppointmentRequest.Error.AppointmentsNotEnabled())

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

        whenn()
        val client = createTestClient()
        val response = client.post(Api.Appointment.Request()) {
            setBody(draft)
        }

        then()
        assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
        assertEquals(AppointmentErrorCodes.APPOINTMENTS_NOT_ENABLED, response.body<SimpleServerError>().errorCode)
    }

    @Test
    fun `should return not found when employee is not found in business`() = routeTest {
        given()
        val useCase: CreateAppointmentRequest = mockk()
        val userId = Uuid.random()
        val draft = AppointmentRequestDraft.stub()
        coEvery { useCase.invoke(userId, any(), false) } returns
            Result.failure(GetAppointmentBookingContext.Error.EmployeeNotFound())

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

        whenn()
        val client = createTestClient()
        val response = client.post(Api.Appointment.Request()) {
            setBody(draft)
        }

        then()
        assertEquals(HttpStatusCode.NotFound, response.status)
    }

    @Test
    fun `should return not found when the account booking was deleted`() = routeTest {
        given()
        val useCase: CreateAppointmentRequest = mockk()
        val userId = Uuid.random()
        val draft = AppointmentRequestDraft.stub()
        coEvery { useCase.invoke(userId, any(), false) } returns
            Result.failure(com.bookk.core.domain.entity.Error.OperationNotAllowed())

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

        whenn()
        val client = createTestClient()
        val response = client.post(Api.Appointment.Request()) {
            setBody(draft)
        }

        then()
        assertEquals(HttpStatusCode.NotFound, response.status)
    }

    @Test
    fun `should return unprocessable entity when a service is not found in business`() = routeTest {
        given()
        val useCase: CreateAppointmentRequest = mockk()
        val userId = Uuid.random()
        val draft = AppointmentRequestDraft.stub()
        coEvery { useCase.invoke(userId, any(), false) } returns
            Result.failure(GetAppointmentBookingContext.Error.ServiceNotFound())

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

        whenn()
        val client = createTestClient()
        val response = client.post(Api.Appointment.Request()) {
            setBody(draft)
        }

        then()
        assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
        assertEquals(BusinessErrorCodes.BUSINESS_QUOTE_SERVICE_NOT_FOUND, response.body<SimpleServerError>().errorCode)
    }

    @Test
    fun `should return unprocessable entity when the employee is suspended`() = routeTest {
        given()
        val useCase: CreateAppointmentRequest = mockk()
        val userId = Uuid.random()
        val draft = AppointmentRequestDraft.stub()
        coEvery { useCase.invoke(userId, any(), false) } returns
            Result.failure(GetAppointmentBookingContext.Error.EmployeeSuspended())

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

        whenn()
        val client = createTestClient()
        val response = client.post(Api.Appointment.Request()) {
            setBody(draft)
        }

        then()
        assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
        assertEquals(BusinessErrorCodes.BUSINESS_EMPLOYEE_SUSPENDED, response.body<SimpleServerError>().errorCode)
    }

    @Test
    fun `should return unprocessable entity when the employee is leaving`() = routeTest {
        given()
        val useCase: CreateAppointmentRequest = mockk()
        val userId = Uuid.random()
        val draft = AppointmentRequestDraft.stub()
        coEvery { useCase.invoke(userId, any(), false) } returns
            Result.failure(GetAppointmentBookingContext.Error.EmployeeLeaving())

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

        whenn()
        val client = createTestClient()
        val response = client.post(Api.Appointment.Request()) {
            setBody(draft)
        }

        then()
        assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
        assertEquals(BusinessErrorCodes.BUSINESS_EMPLOYEE_LEAVING, response.body<SimpleServerError>().errorCode)
    }

    @Test
    fun `should return unprocessable entity when the business suspended the client`() = routeTest {
        given()
        val useCase: CreateAppointmentRequest = mockk()
        val userId = Uuid.random()
        val draft = AppointmentRequestDraft.stub()
        coEvery { useCase.invoke(userId, any(), false) } returns
            Result.failure(GetAppointmentBookingContext.Error.ClientSuspended())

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

        whenn()
        val client = createTestClient()
        val response = client.post(Api.Appointment.Request()) {
            setBody(draft)
        }

        then()
        assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
        assertEquals(BusinessErrorCodes.BUSINESS_CLIENT_SUSPENDED, response.body<SimpleServerError>().errorCode)
    }

    @Test
    fun `should return unauthorized when creating appointment request without authentication`() = routeTest {
        given()
        val useCase: CreateAppointmentRequest = mockk()

        setupApplication(
            extension = { install(Authentication) { bearer { authenticate { null } } } },
            diModule = module { single { useCase } },
            routeUnderTest = { requests() },
        )

        whenn()
        val client = createTestClient()
        val response = client.post(Api.Appointment.Request()) {
            setBody(AppointmentRequestDraft.stub())
        }

        then()
        assertEquals(HttpStatusCode.Unauthorized, response.status)
    }

    @Test
    fun `should return unprocessable entity when the employee already has a booking at that time`() = routeTest {
        given()
        val useCase: CreateAppointmentRequest = mockk()
        val userId = Uuid.random()
        coEvery { useCase.invoke(userId, any(), false) } returns Result.failure(BookingErrorFixtures.employeeBusy())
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

        whenn()
        val response = createTestClient().post(Api.Appointment.Request()) { setBody(AppointmentRequestDraft.stub()) }

        then()
        response.assertBusyWithConflicts()
    }

    @Test
    fun `should answer ONLINE_BOOKING_PAUSED while the business has paused online booking`() = routeTest {
        given()
        val useCase: CreateAppointmentRequest = mockk()
        val userId = Uuid.random()
        coEvery { useCase.invoke(userId, any(), false) } returns
            Result.failure(CreateAppointmentRequest.Error.OnlineBookingPaused())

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

        whenn()
        val response = createTestClient().post(Api.Appointment.Request()) {
            setBody(AppointmentRequestDraft.stub())
        }

        then()
        assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
        assertEquals(AppointmentErrorCodes.ONLINE_BOOKING_PAUSED, response.body<SimpleServerError>().errorCode)
    }

    @Test
    fun `should answer BOOKING_TOO_FAR_AHEAD for a start after the last bookable date`() = routeTest {
        given()
        val useCase: CreateAppointmentRequest = mockk()
        val userId = Uuid.random()
        coEvery { useCase.invoke(userId, any(), false) } returns
            Result.failure(CreateAppointmentRequest.Error.BookingTooFarAhead())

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

        whenn()
        val response = createTestClient().post(Api.Appointment.Request()) {
            setBody(AppointmentRequestDraft.stub())
        }

        then()
        assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
        assertEquals(AppointmentErrorCodes.BOOKING_TOO_FAR_AHEAD, response.body<SimpleServerError>().errorCode)
    }

    @Test
    fun `should answer BOOKING_TOO_SOON for a start inside the booking notice`() = routeTest {
        given()
        val useCase: CreateAppointmentRequest = mockk()
        val userId = Uuid.random()
        coEvery { useCase.invoke(userId, any(), false) } returns
            Result.failure(CreateAppointmentRequest.Error.BookingTooSoon())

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

        whenn()
        val response = createTestClient().post(Api.Appointment.Request()) {
            setBody(AppointmentRequestDraft.stub())
        }

        then()
        assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
        assertEquals(AppointmentErrorCodes.BOOKING_TOO_SOON, response.body<SimpleServerError>().errorCode)
    }
}
