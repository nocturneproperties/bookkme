package com.bookk.appointments.domain.impl.operation

import com.bookk.appointments.domain.api.entity.Appointment
import com.bookk.appointments.domain.api.entity.AppointmentCancellation
import com.bookk.appointments.domain.api.entity.AppointmentCompletedBy
import com.bookk.appointments.domain.api.entity.AppointmentStatus
import com.bookk.appointments.domain.api.entity.AppointmentStatusChange
import com.bookk.appointments.domain.api.entity.AppointmentStatusError
import com.bookk.appointments.domain.api.entity.BusinessSnapshot
import com.bookk.appointments.domain.api.entity.EmployeeSnapshot
import com.bookk.appointments.domain.datasource.AppointmentDataSource
import com.bookk.appointments.domain.datasource.AppointmentPermissionDataSource
import com.bookk.appointments.domain.datasource.AppointmentSubscriptionDataSource
import com.bookk.appointments.domain.datasource.ClientAppointmentStatsDataSource
import com.bookk.core.data.eventstreaming.StandardEventProducer
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.mockTransaction
import com.bookk.core.domain.entity.Error
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.server.appointments.client.api.event.AppointmentEvent
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.mockk
import io.mockk.slot
import kotlinx.datetime.TimeZone
import library.permissions.EmployeeAccessSuspended
import library.permissions.ResourcePermission
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.uuid.Uuid

internal class CancelAppointmentImplTest {

    private class SutFixture {
        val appointmentDataSource = mockk<AppointmentDataSource>()
        val statsDataSource = mockk<ClientAppointmentStatsDataSource>(relaxUnitFun = true)
        val appointmentPermissionDataSource = mockk<AppointmentPermissionDataSource>()
        val subscriptionDataSource = mockk<AppointmentSubscriptionDataSource>()
        val eventProducer = mockk<StandardEventProducer>(relaxed = true)
        val transactionManager = mockk<TransactionManager>()

        val sut = CancelAppointmentImpl(
            appointmentDataSource,
            statsDataSource,
            appointmentPermissionDataSource,
            subscriptionDataSource,
            eventProducer,
            transactionManager,
        )
    }

    private val upcoming = Clock.System.now() + 1.hours
    private val testUserId = Uuid.random()
    private val testBusinessId = Uuid.random()
    private val testCancellation = AppointmentCancellation(
        id = Uuid.random(),
        reason = "User cancelled",
    )

    @Test
    fun `should cancel appointment successfully`() = runUnitTest {
        val fixture = SutFixture()
        given()
        fixture.transactionManager.mockTransaction()
        val appointment = Appointment.stub(id = testCancellation.id, businessId = testBusinessId, date = upcoming)
            .copy(status = AppointmentStatus.SCHEDULED)

        coEvery { fixture.appointmentPermissionDataSource.getPermission(testUserId, testBusinessId) } returns
            ResourcePermission(view = false, update = true, delete = false)
        coEvery { fixture.appointmentDataSource.getForUpdate(testCancellation.id) } returns appointment
        coEvery { fixture.appointmentDataSource.cancel(testCancellation.id, testCancellation.reason) } returns
            appointment.copy(status = AppointmentStatus.CANCELLED)
        coEvery { fixture.subscriptionDataSource.getBusinessSnapshot(testBusinessId) } returns mockk(relaxed = true)

        whenn()
        val result = fixture.sut.invoke(testUserId, testCancellation)

        then()
        assertTrue(result.isSuccess)
    }

    @Test
    fun `should return failure when appointment already cancelled`() = runUnitTest {
        val fixture = SutFixture()
        given()
        fixture.transactionManager.mockTransaction()
        val appointment = Appointment.stub(id = testCancellation.id, businessId = testBusinessId, date = upcoming)
            .copy(status = AppointmentStatus.CANCELLED)

        coEvery { fixture.appointmentPermissionDataSource.getPermission(testUserId, testBusinessId) } returns
            ResourcePermission(view = false, update = true, delete = false)
        coEvery { fixture.appointmentDataSource.getForUpdate(testCancellation.id) } returns appointment

        whenn()
        val result = fixture.sut.invoke(testUserId, testCancellation)

        then()
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is AppointmentStatusError.AlreadyCancelled)
    }

    @Test
    fun `should allow cancelling a completed appointment within its edit window`() = runUnitTest {
        val fixture = SutFixture()
        given()
        fixture.transactionManager.mockTransaction()
        val appointment = Appointment.stub(
            id = testCancellation.id,
            businessId = testBusinessId,
            date =
            Clock.System.now() - 1.days,
        )
            .copy(status = AppointmentStatus.COMPLETED)

        coEvery { fixture.appointmentPermissionDataSource.getPermission(testUserId, testBusinessId) } returns
            ResourcePermission(view = false, update = true, delete = false)
        coEvery { fixture.appointmentDataSource.getForUpdate(testCancellation.id) } returns appointment

        val cancelled = appointment.copy(
            status = AppointmentStatus.CANCELLED,
            completedBy = null,
            cancellationReason = testCancellation.reason,
        )
        coEvery { fixture.appointmentDataSource.cancel(testCancellation.id, testCancellation.reason) } returns cancelled
        coEvery { fixture.subscriptionDataSource.getBusinessSnapshot(testBusinessId) } returns
            BusinessSnapshot.stub(id = testBusinessId)

        whenn()
        val result = fixture.sut.invoke(testUserId, testCancellation)

        then()
        assertTrue(result.isSuccess)
        assertEquals(cancelled, result.getOrNull())
    }

    @Test
    fun `should allow cancelling a no-show appointment within its edit window`() = runUnitTest {
        val fixture = SutFixture()
        given()
        fixture.transactionManager.mockTransaction()
        val appointment = Appointment.stub(
            id = testCancellation.id,
            businessId = testBusinessId,
            date =
            Clock.System.now() - 1.days,
        )
            .copy(status = AppointmentStatus.NO_SHOW)

        coEvery { fixture.appointmentPermissionDataSource.getPermission(testUserId, testBusinessId) } returns
            ResourcePermission(view = false, update = true, delete = false)
        coEvery { fixture.appointmentDataSource.getForUpdate(testCancellation.id) } returns appointment

        val cancelled = appointment.copy(
            status = AppointmentStatus.CANCELLED,
            completedBy = null,
            cancellationReason = testCancellation.reason,
        )
        coEvery { fixture.appointmentDataSource.cancel(testCancellation.id, testCancellation.reason) } returns cancelled
        coEvery { fixture.subscriptionDataSource.getBusinessSnapshot(testBusinessId) } returns
            BusinessSnapshot.stub(id = testBusinessId)

        whenn()
        val result = fixture.sut.invoke(testUserId, testCancellation)

        then()
        assertEquals(cancelled, result.getOrNull())
        coVerify(exactly = 1) { fixture.eventProducer.send(any(AppointmentEvent.Cancelled::class), any()) }
    }

    @Test
    fun `should return failure when user has read permission on another employee's appointment`() = runUnitTest {
        val fixture = SutFixture()
        given()
        fixture.transactionManager.mockTransaction()
        val appointment = Appointment.stub(id = testCancellation.id, businessId = testBusinessId, date = upcoming)
            .copy(status = AppointmentStatus.SCHEDULED)

        coEvery { fixture.appointmentPermissionDataSource.getPermission(testUserId, testBusinessId) } returns
            ResourcePermission(view = true, update = false, delete = false)
        coEvery { fixture.appointmentDataSource.getForUpdate(testCancellation.id) } returns appointment

        whenn()
        val result = fixture.sut.invoke(testUserId, testCancellation)

        then()
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is com.bookk.core.domain.entity.Error.OperationNotAllowed)
    }

    @Test
    fun `should cancel own appointment successfully with read permission`() = runUnitTest {
        val fixture = SutFixture()
        given()
        fixture.transactionManager.mockTransaction()
        val appointment = Appointment.stub(id = testCancellation.id, businessId = testBusinessId, date = upcoming)
            .copy(status = AppointmentStatus.SCHEDULED, employee = EmployeeSnapshot.stub(userId = testUserId))

        coEvery { fixture.appointmentPermissionDataSource.getPermission(testUserId, testBusinessId) } returns
            ResourcePermission(view = true, update = false, delete = false)
        coEvery { fixture.appointmentDataSource.getForUpdate(testCancellation.id) } returns appointment
        coEvery { fixture.appointmentDataSource.cancel(testCancellation.id, testCancellation.reason) } returns
            appointment.copy(status = AppointmentStatus.CANCELLED)
        coEvery { fixture.subscriptionDataSource.getBusinessSnapshot(testBusinessId) } returns mockk(relaxed = true)

        whenn()
        val result = fixture.sut.invoke(testUserId, testCancellation)

        then()
        assertTrue(result.isSuccess)
    }

    @Test
    fun `should send appointment cancelled event successfully`() = runUnitTest {
        val fixture = SutFixture()
        given()
        fixture.transactionManager.mockTransaction()
        val appointment = Appointment.stub(id = testCancellation.id, businessId = testBusinessId, date = upcoming)
            .copy(status = AppointmentStatus.SCHEDULED)

        coEvery { fixture.appointmentPermissionDataSource.getPermission(testUserId, testBusinessId) } returns
            ResourcePermission(view = false, update = true, delete = false)
        coEvery { fixture.appointmentDataSource.getForUpdate(testCancellation.id) } returns appointment
        coEvery { fixture.appointmentDataSource.cancel(testCancellation.id, testCancellation.reason) } returns
            appointment.copy(status = AppointmentStatus.CANCELLED)
        coEvery { fixture.subscriptionDataSource.getBusinessSnapshot(testBusinessId) } returns mockk(relaxed = true)

        whenn()
        fixture.sut.invoke(testUserId, testCancellation)

        then()
        coVerify(exactly = 1) { fixture.eventProducer.send(any(AppointmentEvent.Cancelled::class), any()) }
    }

    @Test
    fun `should propagate business time zone onto the published event`() = runUnitTest {
        val fixture = SutFixture()
        given()
        fixture.transactionManager.mockTransaction()
        val appointment = Appointment.stub(id = testCancellation.id, businessId = testBusinessId, date = upcoming)
            .copy(status = AppointmentStatus.SCHEDULED)
        val businessSnapshot = BusinessSnapshot.stub().copy(timeZone = TimeZone.of("Europe/Kyiv"))
        val eventSlot = slot<AppointmentEvent.Cancelled>()

        coEvery { fixture.appointmentPermissionDataSource.getPermission(testUserId, testBusinessId) } returns
            ResourcePermission(view = false, update = true, delete = false)
        coEvery { fixture.appointmentDataSource.getForUpdate(testCancellation.id) } returns appointment
        coEvery { fixture.appointmentDataSource.cancel(testCancellation.id, testCancellation.reason) } returns
            appointment.copy(status = AppointmentStatus.CANCELLED)
        coEvery { fixture.subscriptionDataSource.getBusinessSnapshot(testBusinessId) } returns businessSnapshot
        coEvery { fixture.eventProducer.send(capture(eventSlot), any()) } returns Unit

        whenn()
        fixture.sut.invoke(testUserId, testCancellation)

        then()
        assertEquals(TimeZone.of("Europe/Kyiv"), eventSlot.captured.timeZone)
    }

    @Test
    fun `should address the cancellation to the client's own account, not whoever booked`() = runUnitTest {
        val fixture = SutFixture()
        given()
        fixture.transactionManager.mockTransaction()
        val clientUserId = Uuid.random()
        val appointment = Appointment.stub(id = testCancellation.id, businessId = testBusinessId, date = upcoming)
            .let { it.copy(client = it.client.copy(userId = clientUserId), status = AppointmentStatus.SCHEDULED) }
        val eventSlot = slot<AppointmentEvent.Cancelled>()

        coEvery { fixture.appointmentPermissionDataSource.getPermission(testUserId, testBusinessId) } returns
            ResourcePermission(view = false, update = true, delete = false)
        coEvery { fixture.appointmentDataSource.getForUpdate(testCancellation.id) } returns appointment
        coEvery { fixture.appointmentDataSource.cancel(testCancellation.id, testCancellation.reason) } returns
            appointment.copy(status = AppointmentStatus.CANCELLED)
        coEvery { fixture.subscriptionDataSource.getBusinessSnapshot(testBusinessId) } returns BusinessSnapshot.stub()
        coEvery { fixture.eventProducer.send(capture(eventSlot), any()) } returns Unit

        whenn()
        fixture.sut.invoke(testUserId, testCancellation)

        then()
        assertEquals(clientUserId, eventSlot.captured.clientUserId)
    }

    @Test
    fun `should name the cancelled appointment and its business in its cancellation event`() = runUnitTest {
        val fixture = SutFixture()
        given()
        fixture.transactionManager.mockTransaction()
        val clientUserId = Uuid.random()
        val appointment = Appointment.stub(id = testCancellation.id, businessId = testBusinessId, date = upcoming)
            .let { it.copy(client = it.client.copy(userId = clientUserId), status = AppointmentStatus.SCHEDULED) }
        val eventSlot = slot<AppointmentEvent.Cancelled>()

        coEvery { fixture.appointmentPermissionDataSource.getPermission(testUserId, testBusinessId) } returns
            ResourcePermission(view = false, update = true, delete = false)
        coEvery { fixture.appointmentDataSource.getForUpdate(testCancellation.id) } returns appointment
        coEvery { fixture.appointmentDataSource.cancel(testCancellation.id, testCancellation.reason) } returns
            appointment.copy(status = AppointmentStatus.CANCELLED)
        coEvery { fixture.subscriptionDataSource.getBusinessSnapshot(testBusinessId) } returns BusinessSnapshot.stub()
        coEvery { fixture.eventProducer.send(capture(eventSlot), any()) } returns Unit

        whenn()
        fixture.sut.invoke(testUserId, testCancellation)

        then()
        assertEquals(appointment.id, eventSlot.captured.appointmentId)
        assertEquals(testBusinessId, eventSlot.captured.businessId)
    }

    @Test
    fun `should name no client account on the cancellation of a client without one`() = runUnitTest {
        val fixture = SutFixture()
        given()
        fixture.transactionManager.mockTransaction()
        val appointment = Appointment.stub(id = testCancellation.id, businessId = testBusinessId, date = upcoming)
            .let { it.copy(client = it.client.copy(userId = null), status = AppointmentStatus.SCHEDULED) }
        val eventSlot = slot<AppointmentEvent.Cancelled>()

        coEvery { fixture.appointmentPermissionDataSource.getPermission(testUserId, testBusinessId) } returns
            ResourcePermission(view = false, update = true, delete = false)
        coEvery { fixture.appointmentDataSource.getForUpdate(testCancellation.id) } returns appointment
        coEvery { fixture.appointmentDataSource.cancel(testCancellation.id, testCancellation.reason) } returns
            appointment.copy(status = AppointmentStatus.CANCELLED)
        coEvery { fixture.subscriptionDataSource.getBusinessSnapshot(testBusinessId) } returns BusinessSnapshot.stub()
        coEvery { fixture.eventProducer.send(capture(eventSlot), any()) } returns Unit

        whenn()
        fixture.sut.invoke(testUserId, testCancellation)

        then()
        assertNull(eventSlot.captured.clientUserId)
    }

    @Test
    fun `should check permission against the stored appointment business`() = runUnitTest {
        val fixture = SutFixture()
        given()
        fixture.transactionManager.mockTransaction()
        val appointmentBusinessId = Uuid.random()
        val appointment = Appointment.stub(id = testCancellation.id, businessId = appointmentBusinessId)

        coEvery { fixture.appointmentDataSource.getForUpdate(testCancellation.id) } returns appointment
        coEvery { fixture.appointmentPermissionDataSource.getPermission(testUserId, appointmentBusinessId) } returns
            ResourcePermission.NONE

        whenn()
        val result = fixture.sut.invoke(testUserId, testCancellation)

        then()
        assertTrue(result.exceptionOrNull() is com.bookk.core.domain.entity.Error.OperationNotAllowed)
        coVerify(exactly = 0) { fixture.appointmentDataSource.cancel(any(), any()) }
    }

    @Test
    fun `should not publish another cancellation for an already cancelled appointment`() = runUnitTest {
        val fixture = SutFixture()
        given()
        fixture.transactionManager.mockTransaction()
        val appointment = Appointment.stub(id = testCancellation.id, businessId = testBusinessId, date = upcoming)
            .copy(status = AppointmentStatus.CANCELLED)

        coEvery { fixture.appointmentPermissionDataSource.getPermission(testUserId, testBusinessId) } returns
            ResourcePermission(view = false, update = true, delete = false)
        coEvery { fixture.appointmentDataSource.getForUpdate(testCancellation.id) } returns appointment

        whenn()
        fixture.sut.invoke(testUserId, testCancellation)

        then()
        coVerify(exactly = 0) { fixture.appointmentDataSource.cancel(any(), any()) }
        coVerify(exactly = 0) { fixture.eventProducer.send(any(AppointmentEvent.Cancelled::class), any()) }
    }

    @Test
    fun `should return failure when the appointment ended more than a week ago`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()
        val appointment = Appointment.stub(
            id = testCancellation.id,
            businessId = testBusinessId,
            date =
            Clock.System.now() - 30.days,
        )
        coEvery { fixture.appointmentPermissionDataSource.getPermission(testUserId, testBusinessId) } returns
            ResourcePermission(view = false, update = true, delete = false)
        coEvery { fixture.appointmentDataSource.getForUpdate(testCancellation.id) } returns appointment

        whenn()
        val result = fixture.sut.invoke(testUserId, testCancellation)

        then()
        assertTrue(result.exceptionOrNull() is AppointmentStatusError.EditWindowClosed)
        coVerify(exactly = 0) { fixture.appointmentDataSource.cancel(any(), any()) }
    }

    @Test
    fun `should cancel a system completed appointment within its edit window`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()
        val appointment = Appointment.stub(date = Clock.System.now() - 1.days).copy(
            status = AppointmentStatus.COMPLETED,
            completedBy = AppointmentCompletedBy.SYSTEM,
        )
        val cancellation = AppointmentCancellation(appointment.id, "Corrected outcome")
        val cancelled = appointment.copy(
            status = AppointmentStatus.CANCELLED,
            completedBy = null,
            cancellationReason = cancellation.reason,
        )
        coEvery { fixture.appointmentDataSource.getForUpdate(appointment.id) } returns appointment
        coEvery { fixture.appointmentPermissionDataSource.getPermission(testUserId, appointment.businessId) } returns
            ResourcePermission.FULL
        coEvery { fixture.appointmentDataSource.cancel(appointment.id, cancellation.reason) } returns cancelled
        coEvery { fixture.subscriptionDataSource.getBusinessSnapshot(appointment.businessId) } returns
            BusinessSnapshot.stub(id = appointment.businessId)

        whenn()
        val result = fixture.sut(testUserId, cancellation)

        then()
        assertEquals(cancelled, result.getOrNull())
        coVerify(exactly = 1) { fixture.eventProducer.send(any(AppointmentEvent.Cancelled::class), any()) }
    }

    @Test
    fun `should reject cancelling an unresolved appointment`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()
        val appointment = Appointment.stub(
            id = testCancellation.id,
            businessId = testBusinessId,
            date = Clock.System.now(),
        ).copy(status = AppointmentStatus.UNRESOLVED)
        coEvery { fixture.appointmentPermissionDataSource.getPermission(testUserId, testBusinessId) } returns
            ResourcePermission(view = false, update = true, delete = false)
        coEvery { fixture.appointmentDataSource.getForUpdate(testCancellation.id) } returns appointment

        whenn()
        val result = fixture.sut.invoke(testUserId, testCancellation)

        then()
        assertTrue(result.exceptionOrNull() is AppointmentStatusError.EditWindowClosed)
        coVerify(exactly = 0) { fixture.appointmentDataSource.cancel(any(), any()) }
    }

    @Test
    fun `should refuse a suspended employee cancelling`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()
        val appointment = Appointment.stub(id = testCancellation.id, businessId = testBusinessId, date = upcoming)
        coEvery { fixture.appointmentDataSource.getForUpdate(testCancellation.id) } returns appointment
        coEvery { fixture.appointmentPermissionDataSource.getPermission(testUserId, testBusinessId) } throws
            EmployeeAccessSuspended()

        whenn()
        val result = fixture.sut.invoke(testUserId, testCancellation)

        then()
        assertTrue(result.exceptionOrNull() is EmployeeAccessSuspended)
        coVerify(exactly = 0) { fixture.appointmentDataSource.cancel(any(), any()) }
        coVerify(exactly = 0) { fixture.eventProducer.send(any(), any()) }
    }

    @Test
    fun `should return not found when the appointment does not exist`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()
        coEvery { fixture.appointmentDataSource.getForUpdate(testCancellation.id) } throws Error.NotFound()

        whenn()
        val result = fixture.sut.invoke(testUserId, testCancellation)

        then()
        assertTrue(result.exceptionOrNull() is Error.NotFound)
        coVerify(exactly = 0) { fixture.appointmentPermissionDataSource.getPermission(any(), any()) }
        coVerify(exactly = 0) { fixture.appointmentDataSource.cancel(any(), any()) }
    }

    @Test
    fun `should roll the cancellation back when the business snapshot is missing`() = runUnitTest {
        given()
        val fixture = SutFixture()
        var rolledBack = false
        fixture.transactionManager.mockTransaction(onRollback = { rolledBack = true })
        val appointment = Appointment.stub(id = testCancellation.id, businessId = testBusinessId, date = upcoming)
        coEvery { fixture.appointmentDataSource.getForUpdate(testCancellation.id) } returns appointment
        coEvery { fixture.appointmentPermissionDataSource.getPermission(testUserId, testBusinessId) } returns
            ResourcePermission(view = false, update = true, delete = false)
        coEvery { fixture.appointmentDataSource.cancel(testCancellation.id, testCancellation.reason) } returns
            appointment.copy(status = AppointmentStatus.CANCELLED)
        coEvery { fixture.subscriptionDataSource.getBusinessSnapshot(testBusinessId) } returns null

        whenn()
        val result = fixture.sut.invoke(testUserId, testCancellation)

        then()
        assertTrue(result.exceptionOrNull() is Error.NotFound)
        assertTrue(rolledBack)
        coVerify(exactly = 0) { fixture.eventProducer.send(any(), any()) }
    }

    @Test
    fun `should record the cancellation in the client's appointment counts`() = runUnitTest {
        val fixture = SutFixture()
        given()
        fixture.transactionManager.mockTransaction()
        val appointment = Appointment.stub(id = testCancellation.id, businessId = testBusinessId, date = upcoming)
        coEvery { fixture.appointmentPermissionDataSource.getPermission(testUserId, testBusinessId) } returns
            ResourcePermission(view = false, update = true, delete = false)
        coEvery { fixture.appointmentDataSource.getForUpdate(testCancellation.id) } returns appointment
        coEvery { fixture.appointmentDataSource.cancel(testCancellation.id, testCancellation.reason) } returns
            appointment.copy(status = AppointmentStatus.CANCELLED)
        coEvery { fixture.subscriptionDataSource.getBusinessSnapshot(testBusinessId) } returns mockk(relaxed = true)

        whenn()
        fixture.sut.invoke(testUserId, testCancellation)

        then()
        val cancellation = AppointmentStatusChange(
            testBusinessId,
            appointment.client.id,
            from = AppointmentStatus.SCHEDULED,
            to = AppointmentStatus.CANCELLED,
        )
        coVerifyOrder {
            fixture.appointmentDataSource.cancel(testCancellation.id, testCancellation.reason)
            fixture.statsDataSource.record(cancellation)
        }
    }

    @Test
    fun `should not record a change in the client's appointment counts when cancelling is rejected`() = runUnitTest {
        val fixture = SutFixture()
        given()
        fixture.transactionManager.mockTransaction()
        val appointment = Appointment.stub(id = testCancellation.id, businessId = testBusinessId, date = upcoming)
            .copy(status = AppointmentStatus.CANCELLED)
        coEvery { fixture.appointmentPermissionDataSource.getPermission(testUserId, testBusinessId) } returns
            ResourcePermission(view = false, update = true, delete = false)
        coEvery { fixture.appointmentDataSource.getForUpdate(testCancellation.id) } returns appointment

        whenn()
        fixture.sut.invoke(testUserId, testCancellation)

        then()
        coVerify(exactly = 0) { fixture.statsDataSource.record(any()) }
    }
}
