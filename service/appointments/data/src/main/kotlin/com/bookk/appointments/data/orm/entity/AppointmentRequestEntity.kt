package com.bookk.appointments.data.orm.entity

import com.bookk.appointments.data.orm.table.AppointmentBusinessTable
import com.bookk.appointments.data.orm.table.AppointmentRequestServicesTable
import com.bookk.appointments.data.orm.table.AppointmentRequestTable
import com.bookk.appointments.domain.api.entity.AppointmentRequest
import com.bookk.appointments.domain.api.entity.AppointmentRequestStatus
import com.bookk.appointments.domain.api.entity.EmployeeSnapshot
import com.bookk.appointments.domain.api.entity.RequestClientSnapshot
import com.bookk.core.data.DecoratorUuidEntityClass
import org.jetbrains.exposed.v1.core.dao.id.EntityID
import org.jetbrains.exposed.v1.dao.UuidEntity
import org.jetbrains.exposed.v1.dao.with
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class AppointmentRequestEntity(id: EntityID<Uuid>) : UuidEntity(id) {

    var initiatorUserId by AppointmentRequestTable.initiatorUserId
    var businessId by AppointmentRequestTable.businessId
    val business by AppointmentBusinessEntity referencedOn AppointmentRequestTable.businessId
    var employeeId by AppointmentRequestTable.employeeId
    var employeeUserId by AppointmentRequestTable.employeeUserId
    var employeeNameEncrypted by AppointmentRequestTable.employeeNameEncrypted
    var clientId by AppointmentRequestTable.clientId
    var clientUserId by AppointmentRequestTable.clientUserId
    var clientNameEncrypted by AppointmentRequestTable.clientNameEncrypted
    var clientPhoneEncrypted by AppointmentRequestTable.clientPhoneEncrypted
    var clientEmailEncrypted by AppointmentRequestTable.clientEmailEncrypted
    val services by AppointmentRequestServiceEntity referrersOn AppointmentRequestServicesTable.requestId
    var dateStart by AppointmentRequestTable.dateStart
    var dateEnd by AppointmentRequestTable.dateEnd
    var noteEncrypted by AppointmentRequestTable.noteEncrypted
    var clientDetailsUpdatedAt by AppointmentRequestTable.clientDetailsUpdatedAt
    var status by AppointmentRequestTable.status
    var declineReason by AppointmentRequestTable.declineReason
    val createdAt by AppointmentRequestTable.createdAt
    var updatedAt by AppointmentRequestTable.updatedAt
    var resolvedAt by AppointmentRequestTable.resolvedAt
    var employeeRemovedAt by AppointmentRequestTable.employeeRemovedAt
    var editedAt by AppointmentRequestTable.editedAt
    var reference by AppointmentRequestTable.reference

    fun domain(snapshot: DecryptedSnapshot): AppointmentRequest {
        val client = snapshot.client
        return AppointmentRequest(
            id = id.value,
            initiatorUserId = initiatorUserId,
            businessId = businessId.value,
            employee = EmployeeSnapshot(
                id = employeeId,
                userId = employeeUserId,
                fullName = snapshot.employeeName,
                erased = snapshot.isEmployeeErased,
            ),
            client = RequestClientSnapshot(
                id = clientId,
                fullName = client.fullName,
                phone = client.phone,
                email = client.email,
                userId = clientUserId,
                erased = snapshot.isClientErased,
                detailsUpdatedAt = clientDetailsUpdatedAt,
            ),
            services = services.map { it.domain() },
            date = dateStart,
            note = client.note,
            status = status,
            declineReason = declineReason,
            businessName = business.name,
            createdAt = createdAt,
            resolvedAt = resolvedAt,
            editedAt = editedAt,
            reference = reference,
        )
    }

    fun storedSnapshot(): StoredSnapshot {
        return StoredSnapshot(
            clientId = clientId,
            employeeUserId = employeeUserId,
            encryptedClient = clientNameEncrypted?.let {
                EncryptedClientDetails(
                    fullName = it,
                    phone = clientPhoneEncrypted,
                    email = clientEmailEncrypted,
                    note = checkNotNull(noteEncrypted) { "Snapshot of client $clientId has no encrypted note" },
                    clientNote = null,
                    nameIndex = null,
                )
            },
            encryptedEmployeeName = employeeNameEncrypted,
        )
    }

    companion object : DecoratorUuidEntityClass<AppointmentRequestEntity>(AppointmentRequestTable) {

        fun new(request: AppointmentRequest, encrypted: EncryptedSnapshot) = new {
            initiatorUserId = request.initiatorUserId
            businessId = EntityID(request.businessId, table = AppointmentBusinessTable)
            employeeId = request.employee.id
            employeeUserId = request.employee.userId
            clientId = request.client.id
            clientUserId = request.client.userId
            clientDetailsUpdatedAt = request.client.detailsUpdatedAt
            dateStart = request.date
            dateEnd = request.dateEnd
            writeSnapshot(encrypted)
            status = AppointmentRequestStatus.PENDING
            declineReason = request.declineReason
            reference = request.reference
        }

        fun findByIdAndUpdate(
            request: AppointmentRequest,
            encrypted: EncryptedSnapshot,
        ) = findByIdAndUpdate(request.id) {
            it.initiatorUserId = request.initiatorUserId
            it.businessId = EntityID(request.businessId, table = AppointmentBusinessTable)
            if (it.employeeId != request.employee.id) it.employeeRemovedAt = null
            it.employeeId = request.employee.id
            it.employeeUserId = request.employee.userId
            it.clientId = request.client.id
            it.clientUserId = request.client.userId
            it.dateStart = request.date
            it.dateEnd = request.dateEnd
            it.writeSnapshot(encrypted)
            it.status = request.status
            it.declineReason = request.declineReason
            it.editedAt = request.editedAt
            it.updatedAt = Clock.System.now()
        }

        fun findByIdAndUpdateClient(
            id: Uuid,
            clientId: Uuid,
            encrypted: EncryptedClientDetails?,
            detailsUpdatedAt: Instant?,
        ) = findByIdAndUpdate(id) {
            it.clientId = clientId
            it.writeClient(encrypted)
            it.clientDetailsUpdatedAt = detailsUpdatedAt
        }

        private fun AppointmentRequestEntity.writeSnapshot(encrypted: EncryptedSnapshot) {
            writeClient(encrypted.client)
            employeeNameEncrypted = encrypted.employeeName
        }

        private fun AppointmentRequestEntity.writeClient(encrypted: EncryptedClientDetails?) {
            clientNameEncrypted = encrypted?.fullName
            clientPhoneEncrypted = encrypted?.phone
            clientEmailEncrypted = encrypted?.email
            noteEncrypted = encrypted?.note
        }
    }
}

internal fun List<AppointmentRequestEntity>.withDetails(): List<AppointmentRequestEntity> = this.with(
    AppointmentRequestEntity::business,
    AppointmentRequestEntity::services,
)
