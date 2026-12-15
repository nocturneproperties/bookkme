package com.bookk.appointments.domain.impl.operation

import com.bookk.appointments.domain.api.entity.AppointmentRequest
import com.bookk.appointments.domain.api.entity.AppointmentRequestUpdate
import com.bookk.appointments.domain.api.entity.AppointmentSettings
import com.bookk.appointments.domain.api.entity.BusinessSnapshot
import com.bookk.appointments.domain.api.entity.RequestedService
import com.bookk.appointments.domain.api.operation.UpdateAppointmentRequest
import com.bookk.appointments.domain.datasource.AppointmentDataSource
import com.bookk.appointments.domain.datasource.AppointmentPermissionDataSource
import com.bookk.appointments.domain.datasource.AppointmentRequestDataSource
import com.bookk.appointments.domain.datasource.AppointmentSettingsDataSource
import com.bookk.appointments.domain.datasource.AppointmentSubscriptionDataSource
import com.bookk.business.domain.api.appointment.entity.AppointmentRescheduleContext
import com.bookk.core.data.eventstreaming.StandardEventProducer
import com.bookk.core.data.eventstreaming.send
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.transactionOrThrow
import com.bookk.core.domain.entity.Error
import com.bookk.core.domain.entity.runSuspendCatching
import com.bookk.library.serializer.moneyFormatter
import com.bookk.server.appointments.client.api.event.AppointmentEvent
import com.bookk.server.business.client.api.BusinessClient
import library.permissions.PermissionAction
import library.permissions.assertOrSelf
import library.schedule.Schedule
import org.slf4j.LoggerFactory
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val updateAppointmentRequestLogger = LoggerFactory.getLogger(UpdateAppointmentRequestImpl::class.java)

internal class UpdateAppointmentRequestImpl(
    private val requestDataSource: AppointmentRequestDataSource,
    private val appointmentDataSource: AppointmentDataSource,
    private val settingsDataSource: AppointmentSettingsDataSource,
    private val appointmentPermissionDataSource: AppointmentPermissionDataSource,
    private val subscriptionDataSource: AppointmentSubscriptionDataSource,
    private val businessClient: BusinessClient,
    private val transactionManager: TransactionManager,
    private val eventProducer: StandardEventProducer,
) : UpdateAppointmentRequest {

    private val employeeBookings = EmployeeBookings(appointmentDataSource)

    override suspend fun invoke(userId: Uuid, update: AppointmentRequestUpdate): Result<AppointmentRequest> {
        if (!update.services.isValidSelection()) {
            return Result.failure(UpdateAppointmentRequest.Error.InvalidServiceSelection())
        }

        return runSuspendCatching {
            val existing = transactionManager.transactionOrThrow { getEditable(userId, update) }
            val context = resolveChanges(existing, update)
            val edited = edit(existing, update, context)
            val stored = transactionManager.transactionOrThrow { store(userId, existing, edited, context) }
            stored ?: throw conflict(update.id)
        }
    }

    private fun List<RequestedService>.isValidSelection(): Boolean {
        val serviceIds = map { it.serviceId }
        val hasPositiveCounts = all { it.count > 0 }
        val isDistinct = serviceIds.distinct().size == serviceIds.size
        return isNotEmpty() && hasPositiveCounts && isDistinct
    }

    private suspend fun getEditable(userId: Uuid, update: AppointmentRequestUpdate): AppointmentRequest {
        val request = requestDataSource.get(update.id) ?: throw Error.NotFound()
        requireEditable(userId, request, update.date)
        return request
    }

    private suspend fun requireEditable(userId: Uuid, request: AppointmentRequest, date: Instant) {
        appointmentPermissionDataSource.getPermission(userId, request.businessId)
            .assertOrSelf(PermissionAction.UPDATE, actorId = userId, assigneeId = request.employee.userId)
        request.requirePending()
        if (date < Clock.System.now()) throw UpdateAppointmentRequest.Error.DateInThePastNotAllowed()
    }

    private suspend fun resolveChanges(
        existing: AppointmentRequest,
        update: AppointmentRequestUpdate,
    ): AppointmentRescheduleContext {
        val employeeId = update.employeeId.takeIf { update.movesSlotOf(existing) }
        val storedServiceIds = existing.services.map { it.id }.toSet()
        val addedServiceIds = update.services.map { it.serviceId }.filterNot { it in storedServiceIds }
        if (employeeId == null && addedServiceIds.isEmpty()) {
            return AppointmentRescheduleContext(employee = null, services = emptyList())
        }
        val context = businessClient.getAppointmentRescheduleContext(
            businessId = existing.businessId,
            employeeId = employeeId,
            serviceIds = addedServiceIds,
            currentAssignee = update.employeeId == existing.employee.id,
        )
        return context.getOrThrow()
    }

    private fun AppointmentRequestUpdate.movesSlotOf(request: AppointmentRequest): Boolean {
        val requestedCounts = services.associate { it.serviceId to it.count }
        val storedCounts = request.services.groupingBy { it.id }.eachCount()
        return date != request.date || employeeId != request.employee.id || requestedCounts != storedCounts
    }

    private fun edit(
        existing: AppointmentRequest,
        update: AppointmentRequestUpdate,
        context: AppointmentRescheduleContext,
    ): AppointmentRequest {
        val storedServices = existing.services.associateBy { it.id }
        val availableServices = storedServices + context.services.associate { it.id to it.toSnapshot() }
        val employee = if (update.employeeId != existing.employee.id) {
            requireNotNull(context.employee).toSnapshot()
        } else {
            existing.employee
        }
        return existing.copy(
            employee = employee,
            services = update.services.flatMap { requested ->
                List(requested.count) { availableServices.getValue(requested.serviceId) }
            },
            date = update.date,
            note = update.note,
        )
    }

    private suspend fun store(
        userId: Uuid,
        existing: AppointmentRequest,
        edited: AppointmentRequest,
        context: AppointmentRescheduleContext,
    ): AppointmentRequest? {
        val settings = settingsDataSource.getForUpdate(existing.businessId) ?: throw Error.NotFound()
        val locked = requestDataSource.getForUpdate(existing.id) ?: throw Error.NotFound()
        if (locked != existing) return null
        requireEditable(userId, locked, edited.date)
        requireSchedulable(locked, edited, settings, context.employee?.schedule)
        val business = getBusiness(existing.businessId)

        return requestDataSource.update(edited).also { announceChange(userId, locked, it, business) }
    }

    private suspend fun requireSchedulable(
        locked: AppointmentRequest,
        edited: AppointmentRequest,
        settings: AppointmentSettings,
        employeeSchedule: Schedule?,
    ) {
        settings.requireBookable(edited.date, edited.dateEnd, employeeSchedule)
        if (edited.occupiesOtherTimeThan(locked)) employeeBookings.requireFree(edited, settings)
    }

    private fun AppointmentRequest.occupiesOtherTimeThan(stored: AppointmentRequest): Boolean {
        val movesEmployee = employee.id != stored.employee.id
        return movesEmployee || date != stored.date || dateEnd != stored.dateEnd
    }

    private suspend fun getBusiness(businessId: Uuid): BusinessSnapshot {
        return subscriptionDataSource.getBusinessSnapshot(businessId) ?: run {
            updateAppointmentRequestLogger.error("No business with id $businessId exists")
            throw Error.NotFound()
        }
    }

    private suspend fun announceChange(
        actorId: Uuid,
        previous: AppointmentRequest,
        edited: AppointmentRequest,
        business: BusinessSnapshot,
    ) {
        eventProducer.send(AppointmentEvent.ClientVisitBooked(edited.businessId, edited.client.id, edited.dateEnd))
        if (edited.employee.id != previous.employee.id) moveEmployeePushes(actorId, previous, edited, business)
        if (edited.client.userId != actorId) eventProducer.send(requestUpdated(edited, business))
    }

    private suspend fun moveEmployeePushes(
        actorId: Uuid,
        previous: AppointmentRequest,
        edited: AppointmentRequest,
        business: BusinessSnapshot,
    ) {
        if (!previous.employee.erased) {
            eventProducer.send(AppointmentEvent.RequestResolved(previous.id, previous.employee.userId))
        }
        if (edited.employee.userId != actorId) eventProducer.send(requestCreated(edited, business))
    }

    private fun requestCreated(
        request: AppointmentRequest,
        business: BusinessSnapshot,
    ): AppointmentEvent.RequestCreated {
        return AppointmentEvent.RequestCreated(
            clientUserId = request.client.userId,
            employeeUserId = request.employee.userId,
            from = request.date,
            to = request.dateEnd,
            timeZone = business.timeZone,
            price = moneyFormatter.print(request.totalAmount),
            requestId = request.id,
            businessId = request.businessId,
            serviceNames = request.services.map { it.name },
        )
    }

    private fun requestUpdated(
        request: AppointmentRequest,
        business: BusinessSnapshot,
    ): AppointmentEvent.RequestUpdated {
        return AppointmentEvent.RequestUpdated(
            clientUserId = request.client.userId,
            requestId = request.id,
            businessId = request.businessId,
            from = request.date,
            to = request.dateEnd,
            timeZone = business.timeZone,
            businessName = business.name,
            serviceNames = request.services.map { it.name },
        )
    }

    private fun conflict(requestId: Uuid): Error.TransactionConflict {
        return Error.TransactionConflict(
            "Appointment request $requestId changed while it was being edited",
            ConcurrentModificationException(),
        )
    }
}
