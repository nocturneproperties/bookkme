package com.bookk.appointments.domain.impl.operation

import com.bookk.appointments.domain.api.entity.Appointment
import com.bookk.appointments.domain.api.entity.AppointmentRepresentation
import com.bookk.appointments.domain.api.entity.AppointmentRequest
import com.bookk.appointments.domain.api.entity.BookedRange
import com.bookk.appointments.domain.api.entity.BusinessSnapshot
import com.bookk.appointments.domain.api.entity.EmployeeReassignment
import com.bookk.appointments.domain.api.entity.EmployeeSnapshot
import com.bookk.appointments.domain.api.entity.ReassignmentResult
import com.bookk.appointments.domain.api.entity.ReassignmentResult.NotMovedBooking
import com.bookk.appointments.domain.api.operation.ReassignEmployeeBookings
import com.bookk.appointments.domain.datasource.AppointmentDataSource
import com.bookk.appointments.domain.datasource.AppointmentPermissionDataSource
import com.bookk.appointments.domain.datasource.AppointmentRequestDataSource
import com.bookk.appointments.domain.datasource.AppointmentSettingsDataSource
import com.bookk.appointments.domain.datasource.AppointmentSubscriptionDataSource
import com.bookk.business.domain.api.employee.entity.Employee
import com.bookk.core.data.eventstreaming.StandardEventProducer
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.transactionOrThrow
import com.bookk.core.domain.entity.BusinessError
import com.bookk.core.domain.entity.Error
import com.bookk.core.domain.entity.runSuspendCatching
import com.bookk.server.business.client.api.BusinessClient
import library.permissions.PermissionAction
import library.permissions.assert
import org.slf4j.LoggerFactory
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val reassignEmployeeBookingsLogger = LoggerFactory.getLogger(ReassignEmployeeBookingsImpl::class.java)

internal class ReassignEmployeeBookingsImpl(
    private val appointmentDataSource: AppointmentDataSource,
    private val requestDataSource: AppointmentRequestDataSource,
    private val settingsDataSource: AppointmentSettingsDataSource,
    private val appointmentPermissionDataSource: AppointmentPermissionDataSource,
    private val subscriptionDataSource: AppointmentSubscriptionDataSource,
    private val businessClient: BusinessClient,
    private val transactionManager: TransactionManager,
    eventProducer: StandardEventProducer,
) : ReassignEmployeeBookings {

    private val employeeChangeEvents = EmployeeChangeEvents(eventProducer)

    override suspend fun invoke(
        userId: Uuid,
        businessId: Uuid,
        reassignment: EmployeeReassignment,
    ): Result<ReassignmentResult> {
        if (reassignment.fromEmployeeId == reassignment.toEmployeeId) {
            return Result.failure(ReassignEmployeeBookings.Error.SameEmployee())
        }

        return runSuspendCatching {
            transactionManager.transactionOrThrow { requireUpdatePermission(userId, businessId) }
            val toEmployee = getEmployee(businessId, reassignment.toEmployeeId)
            transactionManager.transactionOrThrow {
                reassign(userId, businessId, reassignment.fromEmployeeId, toEmployee)
            }
        }
    }

    private suspend fun requireUpdatePermission(userId: Uuid, businessId: Uuid) {
        appointmentPermissionDataSource.getPermission(userId, businessId).assert(PermissionAction.UPDATE)
    }

    private suspend fun getEmployee(businessId: Uuid, employeeId: Uuid): Employee {
        val context = businessClient.getAppointmentRescheduleContext(
            businessId = businessId,
            employeeId = employeeId,
            serviceIds = emptyList(),
            currentAssignee = false,
        )
        return requireNotNull(context.getOrThrow().employee)
    }

    private suspend fun reassign(
        userId: Uuid,
        businessId: Uuid,
        fromEmployeeId: Uuid,
        toEmployee: Employee,
    ): ReassignmentResult {
        val settings = settingsDataSource.getForUpdate(businessId) ?: throw Error.NotFound()
        val lockedIds = lockUpcomingBookings(businessId, fromEmployeeId)
        requireUpdatePermission(userId, businessId)
        val upcoming = getUpcomingBookings(lockedIds)
        val toEmployeeBookings = getBookingsAround(businessId, toEmployee.id, upcoming, settings.bookingGap())
        val timetable = EmployeeTimetable(settings, toEmployee.schedule, toEmployeeBookings)
        val plan = planMoves(timetable, toEmployee, upcoming)
        val business = getBusiness(businessId)
        val toEmployeeSnapshot = toEmployee.toSnapshot()

        move(businessId, plan, toEmployeeSnapshot)
        announce(userId, plan, toEmployeeSnapshot, business)
        return plan.toResult()
    }

    private suspend fun lockUpcomingBookings(businessId: Uuid, employeeId: Uuid): UpcomingBookingIds {
        val now = Clock.System.now()
        return UpcomingBookingIds(
            appointmentIds = appointmentDataSource.getUpcomingIdsOfEmployeeForUpdate(businessId, employeeId, now),
            requestIds = requestDataSource.getPendingIdsOfEmployeeForUpdate(businessId, employeeId, now),
        )
    }

    private suspend fun getUpcomingBookings(ids: UpcomingBookingIds): UpcomingBookings {
        return UpcomingBookings(
            appointments = appointmentDataSource.getAllByIds(ids.appointmentIds).sortedBy { it.date },
            requests = requestDataSource.getAllByIds(ids.requestIds).sortedBy { it.date },
        )
    }

    private suspend fun getBookingsAround(
        businessId: Uuid,
        employeeId: Uuid,
        upcoming: UpcomingBookings,
        gap: Duration,
    ): List<BookedRange> {
        val range = upcoming.coveringRange(gap) ?: return emptyList()
        return appointmentDataSource.getEmployeeBookings(businessId, employeeId, range)
    }

    private fun planMoves(timetable: EmployeeTimetable, toEmployee: Employee, upcoming: UpcomingBookings): MovePlan {
        val appointments = sortByFit(timetable, toEmployee, upcoming.appointments, takesTimeWhenMoved = true)
        val requests = sortByFit(timetable, toEmployee, upcoming.requests, takesTimeWhenMoved = false)
        return MovePlan(appointments, requests)
    }

    private fun <T : AppointmentRepresentation> sortByFit(
        timetable: EmployeeTimetable,
        toEmployee: Employee,
        candidates: List<T>,
        takesTimeWhenMoved: Boolean,
    ): MoveOutcome<T> {
        val moved = mutableListOf<T>()
        val notMoved = mutableListOf<NotMovedBooking>()
        candidates.forEach { booking ->
            try {
                if (toEmployee.isGoneBy(booking.dateEnd)) throw ReassignEmployeeBookings.Error.EmployeeLeaving()
                timetable.requireFits(booking)
                moved += booking
                if (takesTimeWhenMoved) timetable.add(booking)
            } catch (error: BusinessError) {
                notMoved += NotMovedBooking(booking.id, error.code)
            }
        }
        return MoveOutcome(moved, notMoved)
    }

    private suspend fun getBusiness(businessId: Uuid): BusinessSnapshot {
        return subscriptionDataSource.getBusinessSnapshot(businessId) ?: run {
            reassignEmployeeBookingsLogger.error("No business with id $businessId exists")
            throw Error.NotFound()
        }
    }

    private suspend fun move(businessId: Uuid, plan: MovePlan, toEmployee: EmployeeSnapshot) {
        appointmentDataSource.moveToEmployee(businessId, plan.appointments.moved.map { it.id }, toEmployee)
        requestDataSource.moveToEmployee(businessId, plan.requests.moved.map { it.id }, toEmployee)
    }

    private suspend fun announce(
        actorId: Uuid,
        plan: MovePlan,
        toEmployee: EmployeeSnapshot,
        business: BusinessSnapshot,
    ) {
        plan.appointments.moved.forEach {
            employeeChangeEvents.appointmentMoved(actorId, it, it.copy(employee = toEmployee), business)
        }
        plan.requests.moved.forEach {
            employeeChangeEvents.requestEdited(actorId, it, it.copy(employee = toEmployee), business)
        }
    }

    private class UpcomingBookingIds(val appointmentIds: List<Uuid>, val requestIds: List<Uuid>)

    private class UpcomingBookings(val appointments: List<Appointment>, val requests: List<AppointmentRequest>) {
        fun coveringRange(gap: Duration): OpenEndRange<Instant>? {
            val all = appointments + requests
            val firstStart = all.minOfOrNull { it.date } ?: return null
            val lastEnd = all.maxOf { it.dateEnd }
            return firstStart - gap..<lastEnd + gap
        }
    }

    private class MoveOutcome<T>(val moved: List<T>, val notMoved: List<NotMovedBooking>)

    private class MovePlan(val appointments: MoveOutcome<Appointment>, val requests: MoveOutcome<AppointmentRequest>) {
        fun toResult(): ReassignmentResult {
            return ReassignmentResult(
                movedAppointments = appointments.moved.size,
                movedRequests = requests.moved.size,
                notMovedAppointments = appointments.notMoved,
                notMovedRequests = requests.notMoved,
            )
        }
    }
}
