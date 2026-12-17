package com.bookk.appointments.domain.impl.operation

import com.bookk.appointments.domain.api.entity.AppointmentSettings
import com.bookk.appointments.domain.api.entity.AppointmentSettingsUpdate
import com.bookk.appointments.domain.api.entity.ClientReminders
import com.bookk.appointments.domain.api.entity.ReminderOffset
import com.bookk.appointments.domain.api.operation.EditSettings
import com.bookk.appointments.domain.datasource.AppointmentPermissionDataSource
import com.bookk.appointments.domain.datasource.AppointmentSettingsDataSource
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.mockTransaction
import com.bookk.core.domain.entity.Error
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import library.permissions.ResourcePermission
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.uuid.Uuid

internal class EditSettingsImplTest {

    private class SutFixture {
        val settingsSource = mockk<AppointmentSettingsDataSource>()
        val permissionsSource = mockk<AppointmentPermissionDataSource>()
        val transactionManager = mockk<TransactionManager>()
        val sut = EditSettingsImpl(settingsSource, permissionsSource, transactionManager)
    }

    @Test
    fun `should update settings successfully when valid settings provided`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val permission = ResourcePermission(view = false, update = true, delete = false)
        val update = AppointmentSettingsUpdate.stub(businessId = businessId, inBetweenBreakInMinutes = 20)
        val settings = AppointmentSettings.stub(businessId = businessId)
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { permissionsSource.getPermission(userId, businessId) } returns permission
            coEvery { settingsSource.update(update) } returns settings
        }

        whenn()
        val result = fixture.sut.invoke(userId, update)

        then()
        assertTrue(result.isSuccess)
        assertEquals(settings.copy(permissions = permission), result.getOrNull())
    }

    @Test
    fun `should return operation not allowed when invalid permissions`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val update = AppointmentSettingsUpdate.stub(businessId = businessId)
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { permissionsSource.getPermission(userId, businessId) } returns
                ResourcePermission(view = true, update = false, delete = false)
        }

        whenn()
        val result = fixture.sut.invoke(userId, update)

        then()
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is Error.OperationNotAllowed)
        coVerify(exactly = 0) { fixture.settingsSource.update(any()) }
    }

    @Test
    fun `should return failure on any exception from datasource`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val update = AppointmentSettingsUpdate.stub(businessId = businessId)
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { permissionsSource.getPermission(userId, businessId) } returns
                ResourcePermission(view = false, update = true, delete = false)
            coEvery { settingsSource.update(update) } answers { throw IllegalStateException() }
        }

        whenn()
        val result = fixture.sut.invoke(userId, update)

        then()
        assertTrue(result.isFailure)
    }

    @Test
    fun `should refuse more than two client reminders before opening a transaction`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val update = AppointmentSettingsUpdate.stub(
            clientReminders = ClientReminders(
                offsets = listOf(ReminderOffset.ONE_HOUR, ReminderOffset.TWO_HOURS, ReminderOffset.ONE_DAY),
            ),
        )

        whenn()
        val result = fixture.sut.invoke(Uuid.random(), update)

        then()
        assertTrue(result.exceptionOrNull() is EditSettings.Error.ClientRemindersInvalid)
        coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
    }

    @Test
    fun `should refuse a client reminder given twice before opening a transaction`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val update = AppointmentSettingsUpdate.stub(
            clientReminders = ClientReminders(offsets = listOf(ReminderOffset.ONE_DAY, ReminderOffset.ONE_DAY)),
        )

        whenn()
        val result = fixture.sut.invoke(Uuid.random(), update)

        then()
        assertTrue(result.exceptionOrNull() is EditSettings.Error.ClientRemindersInvalid)
        coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
    }

    @Test
    fun `should save valid client reminders`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val reminders = ClientReminders(offsets = listOf(ReminderOffset.ONE_DAY, ReminderOffset.TWO_HOURS))
        val update = AppointmentSettingsUpdate.stub(businessId = businessId, clientReminders = reminders)
        val settings = AppointmentSettings.stub(businessId = businessId).copy(clientReminders = reminders)
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { permissionsSource.getPermission(userId, businessId) } returns
                ResourcePermission(view = false, update = true, delete = false)
            coEvery { settingsSource.update(update) } returns settings
        }

        whenn()
        val result = fixture.sut.invoke(userId, update)

        then()
        assertEquals(reminders, result.getOrNull()?.clientReminders)
    }

    @Test
    fun `should pause online booking for a caller who may update the settings`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val update = AppointmentSettingsUpdate.stub(businessId = businessId, onlineBookingPaused = true)
        val paused = AppointmentSettings.stub(businessId = businessId, onlineBookingPaused = true)
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { permissionsSource.getPermission(userId, businessId) } returns
                ResourcePermission(view = true, update = true, delete = false)
            coEvery { settingsSource.update(update) } returns paused
        }

        whenn()
        val result = fixture.sut.invoke(userId, update)

        then()
        assertEquals(true, result.getOrThrow().onlineBookingPaused)
        coVerify(exactly = 1) { fixture.settingsSource.update(update) }
    }

    @Test
    fun `should not let a caller who may only view the settings pause online booking`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val update = AppointmentSettingsUpdate.stub(businessId = businessId, onlineBookingPaused = true)
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { permissionsSource.getPermission(userId, businessId) } returns
                ResourcePermission(view = true, update = false, delete = true)
        }

        whenn()
        val result = fixture.sut.invoke(userId, update)

        then()
        assertTrue(result.exceptionOrNull() is Error.OperationNotAllowed)
        coVerify(exactly = 0) { fixture.settingsSource.update(any()) }
    }

    @Test
    fun `should store the booking limit for a caller who may update the settings`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val update = AppointmentSettingsUpdate.stub(businessId = businessId, maxBookingDaysAhead = 60)
        val limited = AppointmentSettings.stub(businessId = businessId, maxBookingDaysAhead = 60)
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { permissionsSource.getPermission(userId, businessId) } returns
                ResourcePermission(view = true, update = true, delete = false)
            coEvery { settingsSource.update(update) } returns limited
        }

        whenn()
        val result = fixture.sut.invoke(userId, update)

        then()
        assertEquals(60, result.getOrThrow().maxBookingDaysAhead)
        coVerify(exactly = 1) { fixture.settingsSource.update(update) }
    }

    @Test
    fun `should refuse a booking limit over two years without opening a transaction`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val update = AppointmentSettingsUpdate.stub(
            maxBookingDaysAhead = AppointmentSettings.MAX_BOOKING_DAYS_AHEAD + 1,
        )

        whenn()
        val result = fixture.sut.invoke(Uuid.random(), update)

        then()
        assertTrue(result.exceptionOrNull() is EditSettings.Error.MaxBookingDaysAheadInvalid)
        coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
    }

    @Test
    fun `should refuse a negative booking limit without opening a transaction`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val update = AppointmentSettingsUpdate.stub(maxBookingDaysAhead = -1)

        whenn()
        val result = fixture.sut.invoke(Uuid.random(), update)

        then()
        assertTrue(result.exceptionOrNull() is EditSettings.Error.MaxBookingDaysAheadInvalid)
        coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
    }

    @Test
    fun `should refuse a booking limit of zero days without opening a transaction`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val update = AppointmentSettingsUpdate.stub(maxBookingDaysAhead = 0)

        whenn()
        val result = fixture.sut.invoke(Uuid.random(), update)

        then()
        assertTrue(result.exceptionOrNull() is EditSettings.Error.MaxBookingDaysAheadInvalid)
        coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
    }

    @Test
    fun `should not let a caller who may only view the settings change the booking limit`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val update = AppointmentSettingsUpdate.stub(businessId = businessId, maxBookingDaysAhead = 60)
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { permissionsSource.getPermission(userId, businessId) } returns
                ResourcePermission(view = true, update = false, delete = true)
        }

        whenn()
        val result = fixture.sut.invoke(userId, update)

        then()
        assertTrue(result.exceptionOrNull() is Error.OperationNotAllowed)
        coVerify(exactly = 0) { fixture.settingsSource.update(any()) }
    }
}
