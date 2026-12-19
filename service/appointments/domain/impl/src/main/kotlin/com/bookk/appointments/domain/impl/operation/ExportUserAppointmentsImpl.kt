package com.bookk.appointments.domain.impl.operation

import com.bookk.appointments.domain.api.entity.Appointment
import com.bookk.appointments.domain.api.entity.AppointmentRequest
import com.bookk.appointments.domain.api.entity.ClientSnapshot
import com.bookk.appointments.domain.api.entity.EmployeeSnapshot
import com.bookk.appointments.domain.api.entity.ServiceSnapshot
import com.bookk.appointments.domain.datasource.SavedBusinessDataSource
import com.bookk.appointments.domain.datasource.UserDataExportDataSource
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.server.appointments.client.api.export.AppointmentsUserDataExport
import com.bookk.server.appointments.client.api.export.AppointmentsUserDataExport.AppointmentExport
import com.bookk.server.appointments.client.api.export.AppointmentsUserDataExport.AppointmentRequestExport
import com.bookk.server.appointments.client.api.export.AppointmentsUserDataExport.ClientDetailsExport
import com.bookk.server.appointments.client.api.export.AppointmentsUserDataExport.PriceAdjustmentExport
import com.bookk.server.appointments.client.api.export.AppointmentsUserDataExport.Role
import com.bookk.server.appointments.client.api.export.AppointmentsUserDataExport.SavedBusinessExport
import com.bookk.server.appointments.client.api.export.AppointmentsUserDataExport.ServiceExport
import com.bookk.server.appointments.client.api.export.ExportUserAppointments
import kotlin.uuid.Uuid

internal class ExportUserAppointmentsImpl(
    private val dataSource: UserDataExportDataSource,
    private val savedBusinessDataSource: SavedBusinessDataSource,
    private val transactionManager: TransactionManager,
) : ExportUserAppointments {

    override suspend fun invoke(userId: Uuid): Result<AppointmentsUserDataExport> = transactionManager.transaction {
        val appointments = dataSource.getAppointmentsOfUser(userId)
        val requests = dataSource.getRequestsOfUser(userId)
        val savedAt = savedBusinessDataSource.getSavedAt(userId)
        val businessIds = appointments.map { it.businessId } + requests.map { it.businessId } + savedAt.keys
        val businessNames = dataSource.getBusinessNames(businessIds.distinct())
        AppointmentsUserDataExport(
            appointments = appointments.map { it.toExport(userId, businessNames[it.businessId].orEmpty()) },
            requests = requests.map { it.toExport(userId, businessNames[it.businessId].orEmpty()) },
            savedBusinesses = savedAt.entries
                .sortedByDescending { it.value }
                .map { (businessId, savedAt) ->
                    SavedBusinessExport(businessId, businessNames[businessId].orEmpty(), savedAt)
                },
        )
    }

    private fun Appointment.toExport(userId: Uuid, businessName: String): AppointmentExport {
        val roles = rolesOf(userId, client, employee, initiatorUserId)
        val isClient = Role.CLIENT in roles
        return AppointmentExport(
            id = id,
            businessId = businessId,
            businessName = businessName,
            roles = roles,
            start = date,
            end = dateEnd,
            status = status.name,
            services = services.map { it.toExport() },
            employeeName = employee.fullName,
            client = client.detailsIf(isClient, note, clientNote),
            cancellationReason = cancellationReason.takeIf { isClient }?.ifBlank { null },
            priceAdjustment = priceAdjustment?.let { adjustment ->
                PriceAdjustmentExport(
                    price = adjustment.price.toString(),
                    additionalServices = adjustment.additionalServices.flatMap {
                        List(it.count) { _ -> it.service.toExport() }
                    },
                    reason = adjustment.reason.takeIf { isClient }?.ifBlank { null },
                )
            },
            completedBy = completedBy?.name,
            employeeErased = employee.erased,
            createdAt = createdAt,
            requestedAt = requestedAt,
            resolvedAt = resolvedAt,
            reference = reference,
        )
    }

    private fun AppointmentRequest.toExport(userId: Uuid, businessName: String): AppointmentRequestExport {
        val client = client.toClientSnapshot()
        val roles = rolesOf(userId, client, employee, initiatorUserId)
        val isClient = Role.CLIENT in roles
        return AppointmentRequestExport(
            id = id,
            businessId = businessId,
            businessName = businessName,
            roles = roles,
            start = date,
            end = dateEnd,
            status = status.name,
            services = services.map { it.toExport() },
            employeeName = employee.fullName,
            client = client.detailsIf(isClient, note, clientNote = ""),
            declineReason = declineReason.takeIf { isClient }?.ifBlank { null },
            createdAt = createdAt,
            resolvedAt = resolvedAt,
            editedAt = editedAt,
            reference = reference,
        )
    }

    private fun rolesOf(
        userId: Uuid,
        client: ClientSnapshot,
        employee: EmployeeSnapshot,
        initiatorUserId: Uuid,
    ): List<Role> = buildList {
        if (client.userId == userId) add(Role.CLIENT)
        if (employee.userId == userId) add(Role.EMPLOYEE)
        if (initiatorUserId == userId) add(Role.BOOKER)
    }

    private fun ClientSnapshot.detailsIf(isClient: Boolean, note: String, clientNote: String): ClientDetailsExport? {
        if (!isClient) return null
        return ClientDetailsExport(
            name = fullName,
            phone = phone,
            email = email,
            note = note.ifBlank { null },
            clientNote = clientNote.ifBlank { null },
        )
    }

    private fun ServiceSnapshot.toExport(): ServiceExport {
        return ServiceExport(
            name = name,
            price = price.toString(),
            durationMinutes = duration.inWholeMinutes,
            groupName = groupName,
        )
    }
}
