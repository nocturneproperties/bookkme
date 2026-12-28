package com.bookk.appointments.microservice.route.api

import com.bookk.appointments.domain.api.entity.AppointmentErrorCodes
import com.bookk.appointments.domain.api.entity.AppointmentSettings
import com.bookk.appointments.domain.api.entity.AppointmentSettingsUpdate
import com.bookk.appointments.domain.api.entity.ClientReminders
import com.bookk.appointments.domain.api.entity.ReminderOffset
import com.bookk.appointments.domain.api.operation.EditSettings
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
import io.ktor.client.plugins.resources.put
import io.ktor.client.request.setBody
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.install
import io.ktor.server.auth.Authentication
import io.ktor.server.auth.bearer
import io.mockk.coEvery
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import org.koin.dsl.module
import kotlin.uuid.Uuid

internal class EditSettingsTest {

    private val testBusinessId = Uuid.random()

    @Test
    fun `should update settings successfully`() = routeTest {
        given()
        val useCase: EditSettings = mockk()
        val userId = Uuid.random()
        val update = AppointmentSettingsUpdate.stub(businessId = testBusinessId, inBetweenBreakInMinutes = 20)
        val appointmentSettings = AppointmentSettings.stub(businessId = testBusinessId)
        coEvery { useCase.invoke(userId, update) } returns Result.success(appointmentSettings)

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
            routeUnderTest = { settings() },
        )

        whenn()
        val client = createTestClient()
        val response = client.put(Api.Appointment.Settings(businessId = testBusinessId)) {
            setBody(update)
        }

        then()
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(appointmentSettings, response.body<AppointmentSettings>())
    }

    @Test
    fun `should pass disabled automatic completion to the operation`() = routeTest {
        given()
        val useCase: EditSettings = mockk()
        val userId = Uuid.random()
        val update = AppointmentSettingsUpdate.stub(businessId = testBusinessId, automaticCompletion = false)
        val appointmentSettings = AppointmentSettings.stub(
            businessId = testBusinessId,
        ).copy(automaticCompletion = false)
        coEvery { useCase.invoke(userId, update) } returns Result.success(appointmentSettings)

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
            routeUnderTest = { settings() },
        )

        whenn()
        val client = createTestClient()
        val response = client.put(Api.Appointment.Settings(businessId = testBusinessId)) {
            setBody(update)
        }

        then()
        assertEquals(HttpStatusCode.OK, response.status)
        assertFalse(response.body<AppointmentSettings>().automaticCompletion)
    }

    @Test
    fun `should return bad request when path business id does not match body`() = routeTest {
        given()
        val useCase: EditSettings = mockk()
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
            routeUnderTest = { settings() },
        )

        whenn()
        val client = createTestClient()
        val response = client.put(Api.Appointment.Settings(businessId = testBusinessId)) {
            setBody(AppointmentSettingsUpdate.stub(businessId = Uuid.random()))
        }

        then()
        assertEquals(HttpStatusCode.BadRequest, response.status)
    }

    @Test
    fun `should return not found when user has no permissions`() = routeTest {
        given()
        val useCase: EditSettings = mockk()
        val userId = Uuid.random()
        val update = AppointmentSettingsUpdate.stub(businessId = testBusinessId)
        coEvery { useCase.invoke(userId, update) } returns Result.failure(Error.OperationNotAllowed())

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
            routeUnderTest = { settings() },
        )

        whenn()
        val client = createTestClient()
        val response = client.put(Api.Appointment.Settings(businessId = testBusinessId)) {
            setBody(update)
        }

        then()
        assertEquals(HttpStatusCode.NotFound, response.status)
    }

    @Test
    fun `should return unauthorized when updating settings without authentication`() = routeTest {
        given()
        val useCase: EditSettings = mockk()

        setupApplication(
            extension = { install(Authentication) { bearer { authenticate { null } } } },
            diModule = module { single { useCase } },
            routeUnderTest = { settings() },
        )

        whenn()
        val client = createTestClient()
        val response = client.put(Api.Appointment.Settings(businessId = testBusinessId)) {
            setBody(AppointmentSettingsUpdate.stub(businessId = testBusinessId))
        }

        then()
        assertEquals(HttpStatusCode.Unauthorized, response.status)
    }

    @Test
    fun `should pass client reminders to the operation and return them`() = routeTest {
        given()
        val useCase: EditSettings = mockk()
        val userId = Uuid.random()
        val reminders = ClientReminders(offsets = listOf(ReminderOffset.TWO_DAYS, ReminderOffset.ONE_HOUR))
        val update = AppointmentSettingsUpdate.stub(businessId = testBusinessId, clientReminders = reminders)
        val appointmentSettings = AppointmentSettings.stub(
            businessId = testBusinessId,
        ).copy(clientReminders = reminders)
        coEvery { useCase.invoke(userId, update) } returns Result.success(appointmentSettings)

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
            routeUnderTest = { settings() },
        )

        whenn()
        val client = createTestClient()
        val response = client.put(Api.Appointment.Settings(businessId = testBusinessId)) {
            setBody(update)
        }

        then()
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(reminders, response.body<AppointmentSettings>().clientReminders)
    }

    @Test
    fun `should keep no client reminders as an empty list on the wire`() = routeTest {
        given()
        val useCase: EditSettings = mockk()
        val userId = Uuid.random()
        val none = ClientReminders(offsets = emptyList())
        val update = AppointmentSettingsUpdate.stub(businessId = testBusinessId, clientReminders = none)
        val appointmentSettings = AppointmentSettings.stub(businessId = testBusinessId).copy(clientReminders = none)
        coEvery { useCase.invoke(userId, update) } returns Result.success(appointmentSettings)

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
            routeUnderTest = { settings() },
        )

        whenn()
        val client = createTestClient()
        val response = client.put(Api.Appointment.Settings(businessId = testBusinessId)) {
            setBody(update)
        }

        then()
        assertEquals(none, response.body<AppointmentSettings>().clientReminders)
    }

    @Test
    fun `should return unprocessable entity when client reminders are invalid`() = routeTest {
        given()
        val useCase: EditSettings = mockk()
        val userId = Uuid.random()
        val update = AppointmentSettingsUpdate.stub(businessId = testBusinessId)
        coEvery { useCase.invoke(userId, update) } returns Result.failure(EditSettings.Error.ClientRemindersInvalid())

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
            routeUnderTest = { settings() },
        )

        whenn()
        val client = createTestClient()
        val response = client.put(Api.Appointment.Settings(businessId = testBusinessId)) {
            setBody(update)
        }

        then()
        assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
        assertEquals(AppointmentErrorCodes.CLIENT_REMINDERS_INVALID, response.body<SimpleServerError>().errorCode)
    }

    @Test
    fun `should pass a pause of online booking to the settings update`() = routeTest {
        given()
        val useCase: EditSettings = mockk()
        val userId = Uuid.random()
        val update = AppointmentSettingsUpdate.stub(businessId = testBusinessId, onlineBookingPaused = true)
        val paused = AppointmentSettings.stub(businessId = testBusinessId, onlineBookingPaused = true)
        coEvery { useCase.invoke(userId, update) } returns Result.success(paused)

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
            routeUnderTest = { settings() },
        )

        whenn()
        val response = createTestClient().put(Api.Appointment.Settings(businessId = testBusinessId)) {
            setBody(update)
        }

        then()
        assertEquals(true, response.body<AppointmentSettings>().onlineBookingPaused)
    }

    @Test
    fun `should pass the booking limit to the settings update`() = routeTest {
        given()
        val useCase: EditSettings = mockk()
        val userId = Uuid.random()
        val update = AppointmentSettingsUpdate.stub(businessId = testBusinessId, maxBookingDaysAhead = 60)
        val limited = AppointmentSettings.stub(businessId = testBusinessId, maxBookingDaysAhead = 60)
        coEvery { useCase.invoke(userId, update) } returns Result.success(limited)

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
            routeUnderTest = { settings() },
        )

        whenn()
        val response = createTestClient().put(Api.Appointment.Settings(businessId = testBusinessId)) {
            setBody(update)
        }

        then()
        assertEquals(60, response.body<AppointmentSettings>().maxBookingDaysAhead)
    }

    @Test
    fun `should answer MAX_BOOKING_DAYS_AHEAD_INVALID for a booking limit out of range`() = routeTest {
        given()
        val useCase: EditSettings = mockk()
        val userId = Uuid.random()
        val update = AppointmentSettingsUpdate.stub(businessId = testBusinessId, maxBookingDaysAhead = 731)
        coEvery { useCase.invoke(userId, update) } returns
            Result.failure(EditSettings.Error.MaxBookingDaysAheadInvalid())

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
            routeUnderTest = { settings() },
        )

        whenn()
        val response = createTestClient().put(Api.Appointment.Settings(businessId = testBusinessId)) {
            setBody(update)
        }

        then()
        assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
        assertEquals(
            AppointmentErrorCodes.MAX_BOOKING_DAYS_AHEAD_INVALID,
            response.body<SimpleServerError>().errorCode,
        )
    }

    @Test
    fun `should pass the booking notice to the settings update`() = routeTest {
        given()
        val useCase: EditSettings = mockk()
        val userId = Uuid.random()
        val update = AppointmentSettingsUpdate.stub(businessId = testBusinessId, minBookingNoticeMinutes = 120)
        val limited = AppointmentSettings.stub(businessId = testBusinessId, minBookingNoticeMinutes = 120)
        coEvery { useCase.invoke(userId, update) } returns Result.success(limited)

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
            routeUnderTest = { settings() },
        )

        whenn()
        val response = createTestClient().put(Api.Appointment.Settings(businessId = testBusinessId)) {
            setBody(update)
        }

        then()
        assertEquals(120, response.body<AppointmentSettings>().minBookingNoticeMinutes)
    }

    @Test
    fun `should answer MIN_BOOKING_NOTICE_INVALID for a booking notice out of range`() = routeTest {
        given()
        val useCase: EditSettings = mockk()
        val userId = Uuid.random()
        val update = AppointmentSettingsUpdate.stub(businessId = testBusinessId, minBookingNoticeMinutes = 10_081)
        coEvery { useCase.invoke(userId, update) } returns
            Result.failure(EditSettings.Error.MinBookingNoticeInvalid())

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
            routeUnderTest = { settings() },
        )

        whenn()
        val response = createTestClient().put(Api.Appointment.Settings(businessId = testBusinessId)) {
            setBody(update)
        }

        then()
        assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
        assertEquals(
            AppointmentErrorCodes.MIN_BOOKING_NOTICE_INVALID,
            response.body<SimpleServerError>().errorCode,
        )
    }
}
