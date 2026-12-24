package com.bookk.appointments.domain.impl.operation

import com.bookk.appointments.domain.api.entity.BookingByReference
import com.bookk.appointments.domain.api.entity.BookingReference
import com.bookk.appointments.domain.api.operation.GetBookingByReference
import com.bookk.appointments.domain.datasource.AppointmentDataSource
import com.bookk.appointments.domain.datasource.AppointmentPermissionDataSource
import com.bookk.appointments.domain.datasource.AppointmentRequestDataSource
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.entity.Error
import library.permissions.PermissionAction
import library.permissions.assert
import kotlin.uuid.Uuid

internal class GetBookingByReferenceImpl(
    private val appointmentDataSource: AppointmentDataSource,
    private val requestDataSource: AppointmentRequestDataSource,
    private val appointmentPermissionDataSource: AppointmentPermissionDataSource,
    private val requestConflicts: RequestConflicts,
    private val transactionManager: TransactionManager,
) : GetBookingByReference {

    override suspend fun invoke(userId: Uuid, businessId: Uuid, reference: Int): Result<BookingByReference> {
        if (!BookingReference.isValid(reference)) return Result.failure(Error.NotFound())

        return transactionManager.transaction {
            appointmentPermissionDataSource.getPermission(userId, businessId).assert(PermissionAction.VIEW)
            val booking = BookingByReference.of(
                appointment = appointmentDataSource.getByReference(businessId, reference),
                request = requestDataSource.getByReference(businessId, reference),
            )
            if (booking.isEmpty()) throw Error.NotFound()

            booking.copy(requests = booking.requests.map { requestConflicts.attachTo(it) })
        }
    }
}
