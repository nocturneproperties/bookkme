package com.bookk.appointments.domain.impl.operation

import com.bookk.appointments.domain.api.entity.Appointment
import com.bookk.appointments.domain.api.entity.AppointmentStatus
import com.bookk.appointments.domain.api.entity.AppointmentStatusChange
import com.bookk.appointments.domain.api.entity.BookingQuoteError
import com.bookk.appointments.domain.api.entity.InstantAppointmentDraft
import com.bookk.appointments.domain.api.entity.RequestedService
import com.bookk.appointments.domain.api.operation.CreateInstantAppointment
import com.bookk.appointments.domain.datasource.AppointmentDataSource
import com.bookk.appointments.domain.datasource.AppointmentPermissionDataSource
import com.bookk.appointments.domain.datasource.AppointmentRequestDataSource
import com.bookk.appointments.domain.datasource.AppointmentSettingsDataSource
import com.bookk.appointments.domain.datasource.BookingReferenceDataSource
import com.bookk.appointments.domain.datasource.ClientAppointmentStatsDataSource
import com.bookk.appointments.domain.datasource.DeletedClientDataSource
import com.bookk.appointments.domain.datasource.DeletedUserDataSource
import com.bookk.business.domain.api.appointment.entity.AppointmentBookingContext
import com.bookk.business.domain.api.employee.entity.Employee
import com.bookk.core.data.eventstreaming.StandardEventProducer
import com.bookk.core.data.eventstreaming.send
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.transactionOrThrow
import com.bookk.core.domain.entity.Error
import com.bookk.core.domain.entity.runCleaningUpOnFailure
import com.bookk.core.domain.entity.runSuspendCatching
import com.bookk.server.appointments.client.api.event.AppointmentEvent
import com.bookk.server.business.client.api.BusinessClient
import library.permissions.PermissionAction
import library.permissions.assertOrSelf
import library.signing.TokenValidatorFactory
import org.slf4j.LoggerFactory
import kotlin.time.Clock
import kotlin.uuid.Uuid

private val createInstantAppointmentLogger = LoggerFactory.getLogger(CreateInstantAppointmentImpl::class.java)

internal class CreateInstantAppointmentImpl(
    private val requestDataSource: AppointmentRequestDataSource,
    private val appointmentPermissionDataSource: AppointmentPermissionDataSource,
    private val appointmentDataSource: AppointmentDataSource,
    private val statsDataSource: ClientAppointmentStatsDataSource,
    private val settingsDataSource: AppointmentSettingsDataSource,
    referenceDataSource: BookingReferenceDataSource,
    private val transactionManager: TransactionManager,
    tokenValidatorFactory: TokenValidatorFactory,
    private val businessClient: BusinessClient,
    private val deletedUserDataSource: DeletedUserDataSource,
    private val deletedClientDataSource: DeletedClientDataSource,
    private val eventProducer: StandardEventProducer,
) : CreateInstantAppointment {

    private val quoteVerifier = BookingQuoteVerifier(tokenValidatorFactory)
    private val employeeBookings = EmployeeBookings(appointmentDataSource)
    private val bookingReferences = BookingReferences(referenceDataSource)

    override suspend fun invoke(userId: Uuid, draft: InstantAppointmentDraft): Result<Appointment> {
        if (!draft.services.isValidSelection()) {
            return Result.failure(CreateInstantAppointment.Error.InvalidServiceSelection())
        }
        return reserveAndBook(userId, draft)
    }

    private fun List<RequestedService>.isValidSelection(): Boolean {
        val serviceIds = map { it.serviceId }
        val hasPositiveCounts = all { it.count > 0 }
        val isDistinct = serviceIds.distinct().size == serviceIds.size
        return isNotEmpty() && hasPositiveCounts && isDistinct
    }

    private suspend fun reserveAndBook(
        userId: Uuid,
        draft: InstantAppointmentDraft,
    ): Result<Appointment> = runSuspendCatching {
        if (!requestDataSource.reserveOfferToken(draft.offerToken)) throw BookingQuoteError.TokenAlreadyUsed()
        runCleaningUpOnFailure(cleanUp = { releaseOfferTokenBestEffort(draft.offerToken) }) {
            book(userId, draft)
        }
    }

    private suspend fun book(userId: Uuid, draft: InstantAppointmentDraft): Appointment {
        val quoteOffer = quoteVerifier.verify(draft.businessId, draft.services, draft.offerToken)

        val context = businessClient
            .getStaffBookingContext(
                businessId = draft.businessId,
                employeeId = draft.employeeId,
                clientId = draft.clientId,
                serviceIds = draft.services.map { it.serviceId },
            )
            .getOrThrow()

        assertMayBookInto(userId, draft.businessId, context.employee.userId)

        val appointment = buildAppointment(userId, draft, context)
        quoteVerifier.verifyOfferUnchanged(quoteOffer, appointment.totalAmount, appointment.dateEnd - appointment.date)

        return transactionManager.transactionOrThrow {
            val clientUserId = appointment.client.userId
            if (clientUserId != null && deletedUserDataSource.isDeletedForShare(clientUserId)) {
                throw Error.OperationNotAllowed()
            }
            if (deletedClientDataSource.isDeletedForShare(appointment.businessId, appointment.client.id)) {
                throw Error.OperationNotAllowed()
            }
            requireBookable(appointment, context.employee)
            val numbered = appointment.copy(reference = bookingReferences.draw(appointment.businessId))
            appointmentDataSource.create(numbered).also {
                statsDataSource.record(AppointmentStatusChange.created(it))
                eventProducer.send(AppointmentEvent.ClientVisitBooked(it.businessId, it.client.id, it.dateEnd))
            }
        }
    }

    private suspend fun requireBookable(appointment: Appointment, employee: Employee) {
        val settings = settingsDataSource.getForUpdate(appointment.businessId) ?: throw Error.NotFound()
        if (appointment.date < Clock.System.now()) throw CreateInstantAppointment.Error.DateInThePastNotAllowed()
        if (employee.isGoneBy(appointment.dateEnd)) throw CreateInstantAppointment.Error.EmployeeLeaving()
        settings.requireBookable(appointment.date, appointment.dateEnd, employee.schedule)
        employeeBookings.requireFree(appointment, settings)
    }

    private suspend fun assertMayBookInto(userId: Uuid, businessId: Uuid, employeeUserId: Uuid) {
        transactionManager.transactionOrThrow {
            appointmentPermissionDataSource.getPermission(userId, businessId)
                .assertOrSelf(PermissionAction.UPDATE, actorId = userId, assigneeId = employeeUserId)
        }
    }

    private fun buildAppointment(
        userId: Uuid,
        draft: InstantAppointmentDraft,
        context: AppointmentBookingContext,
    ) = Appointment(
        id = Uuid.random(),
        initiatorUserId = userId,
        businessId = draft.businessId,
        employee = context.employeeSnapshot(),
        client = context.clientSnapshot(),
        services = context.serviceSnapshots(draft.services),
        status = AppointmentStatus.SCHEDULED,
        date = draft.date,
        note = draft.note,
        cancellationReason = "",
        completedBy = null,
        priceAdjustment = null,
        createdAt = Clock.System.now(),
        requestedAt = null,
        resolvedAt = null,
    )

    private suspend fun releaseOfferTokenBestEffort(offerToken: String) {
        runSuspendCatching { requestDataSource.releaseOfferToken(offerToken) }
            .onFailure {
                createInstantAppointmentLogger.error(
                    "Failed to release offer token, it stays unusable until it expires",
                    it,
                )
            }
    }
}
