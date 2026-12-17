package com.bookk.business.data.datasource

import com.bookk.business.data.orm.entity.Contact
import com.bookk.business.data.orm.entity.EmployeeEntity
import com.bookk.business.data.orm.entity.EncryptedContact
import com.bookk.business.data.orm.table.BusinessTable
import com.bookk.business.data.orm.table.EmployeeCanProvideServiceTable
import com.bookk.business.data.orm.table.EmployeeDayOffTable
import com.bookk.business.data.orm.table.EmployeeExtraWorkDayTable
import com.bookk.business.data.orm.table.EmployeeTable
import com.bookk.business.domain.api.employee.entity.Employee
import com.bookk.business.domain.api.employee.entity.EmployeeUpdateModel
import com.bookk.business.domain.datasource.EmployeeDataSource
import com.bookk.core.data.DataSource
import com.bookk.core.domain.entity.Error
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import library.schedule.Schedule
import org.jetbrains.exposed.v1.core.JoinType
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.inSubQuery
import org.jetbrains.exposed.v1.core.isNull
import org.jetbrains.exposed.v1.core.less
import org.jetbrains.exposed.v1.core.neq
import org.jetbrains.exposed.v1.core.or
import org.jetbrains.exposed.v1.dao.with
import org.jetbrains.exposed.v1.jdbc.SizedIterable
import org.jetbrains.exposed.v1.jdbc.batchInsert
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.selectAll
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class EmployeeDataSourceImpl(private val contactCipher: ContactCipher) : DataSource(), EmployeeDataSource {

    override suspend fun createEmployee(employee: Employee): Employee = dbQuery {
        val contact = Contact(
            name = employee.name.trim(),
            lastName = employee.lastName.trim(),
            phone = employee.phone?.trim(),
            email = employee.email?.trim(),
            label = employee.label?.trim()?.ifEmpty { null },
        )
        EmployeeEntity.new(employee, encryptExisting(employee.userId, contact)).toDomain(contact)
    }

    override suspend fun updateEmployee(model: EmployeeUpdateModel): Employee = dbQuery {
        val entity = EmployeeEntity
            .find { EmployeeTable.id eq model.id }
            .forUpdate()
            .singleOrNull()
            ?: throw Error.NotFound()
        val contact = Contact(
            name = model.name.trim(),
            lastName = model.lastName.trim(),
            phone = model.phone?.trim(),
            email = model.email?.trim(),
            label = model.label?.trim()?.ifEmpty { null },
        )
        entity.update(model, encryptExisting(entity.userId, contact))
        entity.toDomain(contact)
    }

    override suspend fun replaceWorkingWeekOfFollowers(businessId: Uuid, workingWeek: Schedule) = dbQuery<Unit> {
        EmployeeEntity.replaceWorkingWeekOfFollowers(businessId, workingWeek)
    }

    override suspend fun setSuspendedAt(id: Uuid, suspendedAt: Instant?): Employee = dbQuery {
        (EmployeeEntity.findByIdAndUpdateSuspension(id, suspendedAt) ?: throw Error.NotFound()).domain()
    }

    override suspend fun countActiveEmployees(businessId: Uuid): Long = dbQuery {
        EmployeeTable.selectAll()
            .where { (EmployeeTable.businessId eq businessId) and EmployeeTable.suspendedAt.isNull() }
            .count()
    }

    override suspend fun getEmployees(businessId: Uuid): List<Employee> = dbQuery {
        EmployeeEntity.find { EmployeeTable.businessId eq businessId }.withRelations()
    }

    override suspend fun getActiveEmployees(businessId: Uuid): List<Employee> = dbQuery {
        EmployeeEntity.find { (EmployeeTable.businessId eq businessId) and EmployeeTable.suspendedAt.isNull() }
            .withRelations()
    }

    override suspend fun getEmployee(businessId: Uuid, id: Uuid): Employee? = dbQuery {
        EmployeeEntity.find {
            (EmployeeTable.businessId eq businessId) and (EmployeeTable.id eq id)
        }
            .firstOrNull()
            ?.domain()
    }

    override suspend fun getEmployeeByUserId(businessId: Uuid, userId: Uuid): Employee? = dbQuery {
        EmployeeEntity.find {
            (EmployeeTable.businessId eq businessId) and (EmployeeTable.userId eq userId)
        }
            .firstOrNull()
            ?.domain()
    }

    override suspend fun deleteEmployee(businessId: Uuid, id: Uuid): Boolean = dbQuery {
        EmployeeTable.deleteWhere {
            (EmployeeTable.businessId eq businessId) and (EmployeeTable.id eq id)
        } != 0
    }

    override suspend fun updateIntegratedEmployees(
        userId: Uuid,
        name: String,
        lastName: String,
        email: String,
        phone: String?,
        updatedAt: Instant,
    ): Int = dbQuery {
        val employments = EmployeeEntity.find {
            (EmployeeTable.userId eq userId) and
                (EmployeeTable.sourceUpdatedAt.isNull() or (EmployeeTable.sourceUpdatedAt less updatedAt))
        }.forUpdate().toList()
        if (employments.isEmpty()) return@dbQuery 0
        val reads = contactCipher.readAll(employments.map { it.storedContact() }, SOURCE)
        val edits = reads.map { read ->
            val synced = read.contact.copy(
                name = name.trim(),
                lastName = lastName.trim(),
                email = email.trim(),
                phone = phone?.trim() ?: read.contact.phone,
            )
            ContactEdit(read, synced)
        }
        val encrypted = contactCipher.encryptChanges(userId, edits) ?: return@dbQuery 0
        employments.zip(encrypted).forEach { (entity, contact) ->
            entity.store(contact)
            entity.sourceUpdatedAt = updatedAt
            entity.updatedAt = Clock.System.now()
        }
        employments.size
    }

    override suspend fun getServiceIds(employeeId: Uuid): List<Uuid> = dbQuery {
        EmployeeCanProvideServiceTable
            .select(EmployeeCanProvideServiceTable.serviceId)
            .where { EmployeeCanProvideServiceTable.employeeId eq employeeId }
            .map { it[EmployeeCanProvideServiceTable.serviceId].value }
    }

    override suspend fun getBusinessIdsOfUserForUpdate(userId: Uuid): List<Uuid> = dbQuery {
        EmployeeTable.select(EmployeeTable.businessId)
            .where { EmployeeTable.userId eq userId }
            .forUpdate()
            .map { it[EmployeeTable.businessId].value }
            .distinct()
    }

    override suspend fun getEmployeesOfUserForUpdate(userId: Uuid): List<Employee> = dbQuery {
        EmployeeEntity
            .find { EmployeeTable.userId eq userId }
            .forUpdate()
            .withRelations()
    }

    override suspend fun setLeavesAt(ids: Collection<Uuid>, leavesAt: Instant?) {
        if (ids.isEmpty()) return
        dbQuery { EmployeeEntity.updateLeavesAt(ids, leavesAt) }
    }

    override suspend fun deleteEmployeesByUserId(userId: Uuid) = dbQuery<Unit> {
        EmployeeTable.deleteWhere { EmployeeTable.userId eq userId }
    }

    override suspend fun getEmployeesByService(serviceId: Uuid): List<Employee> = dbQuery {
        val employeeIds = EmployeeCanProvideServiceTable
            .select(EmployeeCanProvideServiceTable.employeeId)
            .where { EmployeeCanProvideServiceTable.serviceId eq serviceId }

        EmployeeEntity.find { EmployeeTable.id inSubQuery employeeIds }.withRelations()
    }

    override suspend fun getExistingEmployeeIds(businessId: Uuid, ids: Set<Uuid>): Set<Uuid> = dbQuery {
        EmployeeTable.select(EmployeeTable.id)
            .where { (EmployeeTable.businessId eq businessId) and (EmployeeTable.id inList ids) }
            .mapTo(mutableSetOf()) { it[EmployeeTable.id].value }
    }

    override suspend fun getServiceEmployeeIds(businessId: Uuid, serviceId: Uuid): Set<Uuid> = dbQuery {
        val inService = EmployeeCanProvideServiceTable.serviceId eq serviceId
        EmployeeCanProvideServiceTable.select(EmployeeCanProvideServiceTable.employeeId)
            .where { (EmployeeCanProvideServiceTable.businessId eq businessId) and inService }
            .mapTo(mutableSetOf()) { it[EmployeeCanProvideServiceTable.employeeId].value }
    }

    override suspend fun assignService(businessId: Uuid, serviceId: Uuid, employeeIds: Set<Uuid>) = dbQuery<Unit> {
        EmployeeCanProvideServiceTable.batchInsert(employeeIds, ignore = true) { employeeId ->
            this[EmployeeCanProvideServiceTable.employeeId] = employeeId
            this[EmployeeCanProvideServiceTable.serviceId] = serviceId
            this[EmployeeCanProvideServiceTable.businessId] = businessId
        }
    }

    override suspend fun unassignService(businessId: Uuid, serviceId: Uuid, employeeIds: Set<Uuid>) = dbQuery<Unit> {
        EmployeeCanProvideServiceTable.deleteWhere {
            val inService = EmployeeCanProvideServiceTable.serviceId eq serviceId
            val ofEmployees = EmployeeCanProvideServiceTable.employeeId inList employeeIds
            (EmployeeCanProvideServiceTable.businessId eq businessId) and inService and ofEmployees
        }
    }

    override suspend fun getOwnedBusinessMemberUserIds(ownerUserId: Uuid): List<Uuid> = dbQuery {
        EmployeeTable.innerJoin(BusinessTable)
            .select(EmployeeTable.userId)
            .where { (BusinessTable.userId eq ownerUserId) and (EmployeeTable.userId neq ownerUserId) }
            .withDistinct()
            .map { it[EmployeeTable.userId] }
    }

    override suspend fun deletePastScheduleDays() = dbQuery<Unit> {
        val now = Clock.System.now()
        BusinessTable
            .select(BusinessTable.timezone)
            .withDistinct()
            .map { it[BusinessTable.timezone] }
            .forEach {
                deleteScheduleDaysBefore(now.toLocalDateTime(TimeZone.of(it)).date, it)
            }
    }

    private suspend fun encryptExisting(userId: Uuid, contact: Contact): EncryptedContact {
        return checkNotNull(contactCipher.encrypt(userId, contact)) { "The employee user $userId has a shredded key" }
    }

    private suspend fun EmployeeEntity.domain(): Employee {
        return toDomain(contactCipher.decrypt(storedContact(), SOURCE))
    }

    private suspend fun SizedIterable<EmployeeEntity>.withRelations(): List<Employee> {
        return toList()
            .with(
                EmployeeEntity::services,
                EmployeeEntity::workingHours,
                EmployeeEntity::dayOffs,
                EmployeeEntity::extraWorkDays,
                EmployeeEntity::grants,
            )
            .domains()
    }

    private suspend fun List<EmployeeEntity>.domains(): List<Employee> {
        val contacts = contactCipher.decryptAll(map { it.storedContact() }, SOURCE)
        return zip(contacts) { entity, contact -> entity.toDomain(contact) }
    }

    private fun deleteScheduleDaysBefore(today: LocalDate, timeZone: String) {
        val employeesInTimeZone = EmployeeTable
            .join(BusinessTable, JoinType.INNER, EmployeeTable.businessId, BusinessTable.id)
            .select(EmployeeTable.id)
            .where { BusinessTable.timezone eq timeZone }
        EmployeeDayOffTable.deleteWhere {
            (EmployeeDayOffTable.employeeId inSubQuery employeesInTimeZone) and (EmployeeDayOffTable.endDate less today)
        }
        EmployeeExtraWorkDayTable.deleteWhere {
            (EmployeeExtraWorkDayTable.employeeId inSubQuery employeesInTimeZone) and
                (EmployeeExtraWorkDayTable.date less today)
        }
    }

    private companion object {
        const val SOURCE = "employee"
    }
}
