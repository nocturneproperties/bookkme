package com.bookk.appointments.data.orm.entity

import com.bookk.appointments.data.orm.table.AppointmentBusinessTable
import com.bookk.appointments.data.orm.table.AppointmentServicesTable
import com.bookk.appointments.data.orm.table.AppointmentTable
import com.bookk.appointments.data.orm.table.PriceAdjustmentTable
import com.bookk.appointments.domain.api.entity.Appointment
import com.bookk.appointments.domain.api.entity.AppointmentRequest
import com.bookk.appointments.domain.api.entity.AppointmentStatus
import com.bookk.appointments.domain.api.entity.ClientSnapshot
import com.bookk.appointments.domain.api.entity.EmployeeSnapshot
import com.bookk.appointments.domain.api.entity.PriceAdjustment
import com.bookk.appointments.domain.api.entity.ServiceSnapshot
import com.bookk.core.data.DecoratorUuidEntityClass
import org.jetbrains.exposed.v1.core.dao.id.EntityID
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.dao.UuidEntity
import org.jetbrains.exposed.v1.dao.with
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.joda.money.CurrencyUnit
import org.joda.money.Money
import java.math.BigDecimal
import java.math.BigInteger
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.uuid.Uuid

internal class AppointmentEntity(id: EntityID<Uuid>) : UuidEntity(id) {

    var initiatorUserId by AppointmentTable.initiatorUserId
    var businessId by AppointmentTable.businessId
    val business by AppointmentBusinessEntity referencedOn AppointmentTable.businessId
    var employeeId by AppointmentTable.employeeId
    var employeeUserId by AppointmentTable.employeeUserId
    var employeeNameEncrypted by AppointmentTable.employeeNameEncrypted
    var clientId by AppointmentTable.clientId
    var clientUserId by AppointmentTable.clientUserId
    var clientNameEncrypted by AppointmentTable.clientNameEncrypted
    var clientPhoneEncrypted by AppointmentTable.clientPhoneEncrypted
    var clientEmailEncrypted by AppointmentTable.clientEmailEncrypted
    val services by AppointmentServiceEntity referrersOn AppointmentServicesTable.appointmentId
    val priceAdjustments by PriceAdjustmentEntity referrersOn PriceAdjustmentTable.appointmentId
    var dateStart by AppointmentTable.dateStart
    var dateEnd by AppointmentTable.dateEnd
    var noteEncrypted by AppointmentTable.noteEncrypted
    var clientNoteEncrypted by AppointmentTable.clientNoteEncrypted
    var clientNameIndex by AppointmentTable.clientNameIndex
    var status by AppointmentTable.status
    var cancellationReason by AppointmentTable.cancellationReason
    var completedBy by AppointmentTable.completedBy
    val createdAt by AppointmentTable.createdAt
    var updatedAt by AppointmentTable.updatedAt
    var requestedAt by AppointmentTable.requestedAt
    var resolvedAt by AppointmentTable.resolvedAt
    var priceCurrency by AppointmentTable.priceCurrency
    var priceScale by AppointmentTable.priceScale
    var basePriceUnscaled by AppointmentTable.basePriceUnscaled
    var finalPriceUnscaled by AppointmentTable.finalPriceUnscaled

    fun domain(snapshot: DecryptedSnapshot): Appointment {
        val client = snapshot.client
        return Appointment(
            id = id.value,
            initiatorUserId = initiatorUserId,
            businessId = businessId.value,
            employee = EmployeeSnapshot(
                id = employeeId,
                userId = employeeUserId,
                fullName = snapshot.employeeName,
                erased = snapshot.isEmployeeErased,
            ),
            client = ClientSnapshot(
                id = clientId,
                fullName = client.fullName,
                phone = client.phone,
                email = client.email,
                userId = clientUserId,
                erased = snapshot.isClientErased,
            ),
            services = services.map {
                ServiceSnapshot(
                    id = it.serviceId,
                    name = it.serviceName,
                    groupId = it.serviceGroupId,
                    price = Money.of(
                        CurrencyUnit.of(it.priceCurrency),
                        BigDecimal(BigInteger.valueOf(it.priceUnscaled), it.priceScale),
                    ),
                    duration = it.durationMinutes.minutes,
                )
            },
            date = dateStart,
            note = client.note,
            status = status,
            cancellationReason = cancellationReason,
            completedBy = completedBy,
            priceAdjustment = priceAdjustments.singleOrNull()?.domain(),
            clientNote = client.clientNote,
            businessName = business.name,
            createdAt = createdAt,
            requestedAt = requestedAt,
            resolvedAt = resolvedAt,
        )
    }

    fun replacePriceAdjustment(adjustment: PriceAdjustment) {
        clearPriceAdjustment()
        PriceAdjustmentEntity.new(id, adjustment)
    }

    fun clearPriceAdjustment() {
        val entityId = id
        PriceAdjustmentTable.deleteWhere { PriceAdjustmentTable.appointmentId eq entityId }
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
                    clientNote = clientNoteEncrypted,
                    nameIndex = clientNameIndex,
                )
            },
            encryptedEmployeeName = employeeNameEncrypted,
        )
    }

    companion object : DecoratorUuidEntityClass<AppointmentEntity>(AppointmentTable) {

        fun new(request: AppointmentRequest, encrypted: EncryptedSnapshot) = new {
            initiatorUserId = request.initiatorUserId
            businessId = EntityID(request.businessId, table = AppointmentBusinessTable)
            employeeId = request.employee.id
            employeeUserId = request.employee.userId
            clientId = request.client.id
            clientUserId = request.client.userId
            dateStart = request.date
            dateEnd = request.dateEnd
            writeSnapshot(encrypted)
            status = AppointmentStatus.SCHEDULED
            cancellationReason = ""
            requestedAt = request.createdAt
            writePrices(request.totalAmount, adjusted = null)
        }

        fun new(appointment: Appointment, encrypted: EncryptedSnapshot) = new {
            initiatorUserId = appointment.initiatorUserId
            businessId = EntityID(appointment.businessId, table = AppointmentBusinessTable)
            employeeId = appointment.employee.id
            employeeUserId = appointment.employee.userId
            clientId = appointment.client.id
            clientUserId = appointment.client.userId
            dateStart = appointment.date
            dateEnd = appointment.dateEnd
            writeSnapshot(encrypted)
            status = AppointmentStatus.SCHEDULED
            cancellationReason = ""
            writePrices(appointment.totalAmount, adjusted = null)
        }

        fun findByIdAndUpdate(
            appointment: Appointment,
            encrypted: EncryptedSnapshot,
        ) = findByIdAndUpdate(appointment.id) {
            it.initiatorUserId = appointment.initiatorUserId
            it.businessId = EntityID(appointment.businessId, table = AppointmentBusinessTable)
            it.employeeId = appointment.employee.id
            it.employeeUserId = appointment.employee.userId
            it.clientId = appointment.client.id
            it.clientUserId = appointment.client.userId
            it.dateStart = appointment.date
            it.dateEnd = appointment.dateEnd
            it.writeSnapshot(encrypted)
            it.writePrices(appointment.totalAmount, it.priceAdjustments.singleOrNull()?.price())
            it.updatedAt = Clock.System.now()
        }

        fun findByIdAndAdjustPrice(id: Uuid, adjustment: PriceAdjustment) = findByIdAndUpdate(id) {
            it.finalPriceUnscaled = it.unscaledAtStoredScale(adjustment.price)
        }

        fun findByIdAndUpdateClient(
            id: Uuid,
            clientId: Uuid,
            encrypted: EncryptedClientDetails?,
        ) = findByIdAndUpdate(id) {
            it.clientId = clientId
            it.writeClient(encrypted)
        }

        private fun AppointmentEntity.writePrices(base: Money, adjusted: Money?) {
            priceCurrency = base.currencyUnit.code
            priceScale = base.amount.scale()
            basePriceUnscaled = base.amount.unscaledValue().longValueExact()
            finalPriceUnscaled = unscaledAtStoredScale(adjusted ?: base)
        }

        private fun AppointmentEntity.unscaledAtStoredScale(price: Money): Long? {
            val scale = priceScale ?: return null
            return price.amount.setScale(scale).unscaledValue().longValueExact()
        }

        private fun AppointmentEntity.writeSnapshot(encrypted: EncryptedSnapshot) {
            writeClient(encrypted.client)
            employeeNameEncrypted = encrypted.employeeName
        }

        private fun AppointmentEntity.writeClient(encrypted: EncryptedClientDetails?) {
            clientNameEncrypted = encrypted?.fullName
            clientPhoneEncrypted = encrypted?.phone
            clientEmailEncrypted = encrypted?.email
            noteEncrypted = encrypted?.note
            clientNoteEncrypted = encrypted?.clientNote
            clientNameIndex = encrypted?.nameIndex
        }
    }
}

internal fun List<AppointmentEntity>.withDetails(): List<AppointmentEntity> = this.with(
    AppointmentEntity::business,
    AppointmentEntity::services,
    AppointmentEntity::priceAdjustments,
    PriceAdjustmentEntity::additionalServices,
)
