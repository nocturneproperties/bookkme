package com.bookk.appointments.data.orm.table

import com.bookk.appointments.domain.api.entity.AppointmentRequestStatus
import com.bookk.core.data.database.BaseUUIDTable
import org.jetbrains.exposed.v1.core.ReferenceOption
import org.jetbrains.exposed.v1.datetime.timestamp

object AppointmentRequestTable : BaseUUIDTable("appointment_request") {
    val initiatorUserId = uuid("initiator_user_id")
    val businessId = reference("business_id", AppointmentBusinessTable.id, onDelete = ReferenceOption.CASCADE)
    val employeeId = uuid("employee_id")
    val employeeUserId = uuid("employee_user_id").index()
    val clientId = uuid("client_id").index()
    val clientUserId = uuid("client_user_id").index()
    val dateStart = timestamp("date_start")
    val dateEnd = timestamp("date_end").index()
    val status = enumeration("status", AppointmentRequestStatus::class)
    val declineReason = varchar("decline_reason", 2048)
    val employeeNameEncrypted = binary("employee_name_encrypted", 4128).nullable()
    val clientNameEncrypted = binary("client_name_encrypted", 4128).nullable()
    val clientPhoneEncrypted = binary("client_phone_encrypted", 128).nullable()
    val clientEmailEncrypted = binary("client_email_encrypted", 2080).nullable()
    val noteEncrypted = binary("note_encrypted", 8224).nullable()
    val clientDetailsUpdatedAt = timestamp("client_details_updated_at").nullable()
    val resolvedAt = timestamp("resolved_at").nullable()
    val expired = bool("expired").default(false)
    val employeeRemovedAt = timestamp("employee_removed_at").nullable()
    val editedAt = timestamp("edited_at").nullable()
    val reference = integer("reference")

    init {
        index(false, initiatorUserId, businessId, dateStart)
        index("appointment_request_business_date_start", false, businessId, dateStart)
        index("appointment_request_initiator_user_id_date_start", false, initiatorUserId, dateStart)
        index("appointment_request_created", false, businessId, createdAt, employeeId)
        index("appointment_request_expired", false, businessId, expired, resolvedAt, employeeId)
        index("appointment_request_pending", false, businessId, status, dateStart, employeeId, dateEnd)
        index("appointment_request_business_reference", true, businessId, reference)
    }
}
