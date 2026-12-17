package com.bookk.business.domain.impl.operation.employee

import com.bookk.business.domain.api.business.entity.BusinessResource
import com.bookk.business.domain.api.employee.entity.Employee
import com.bookk.business.domain.api.employee.entity.EmployeeUpdateModel
import com.bookk.business.domain.api.employee.operation.UpdateEmployee
import com.bookk.business.domain.datasource.BusinessDataSource
import com.bookk.business.domain.datasource.BusinessPermissionDataSource
import com.bookk.business.domain.datasource.EmployeeDataSource
import com.bookk.business.domain.datasource.RowLock
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.entity.BusinessError
import com.bookk.core.domain.entity.Error
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import library.permissions.PermissionAction
import library.permissions.assert
import library.schedule.Schedule
import library.validation.EmailValidator
import library.validation.NameValidator
import library.validation.PhoneValidator
import kotlin.time.Clock
import kotlin.uuid.Uuid

internal class UpdateEmployeeImpl(
    private val employeeDataSource: EmployeeDataSource,
    private val businessDataSource: BusinessDataSource,
    private val businessPermissionDataSource: BusinessPermissionDataSource,
    private val transactionManager: TransactionManager,
    private val clock: Clock,
) : UpdateEmployee {
    override suspend fun invoke(requestUserId: Uuid, employee: EmployeeUpdateModel): Result<Employee> {
        val normalized = employee.copy(label = employee.label?.trim()?.ifEmpty { null })
        val inputError = normalized.inputError()
        if (inputError != null) return Result.failure(inputError)

        return transactionManager.transaction {
            val business =
                businessDataSource.lockBusiness(normalized.businessId, RowLock.EXCLUSIVE) ?: throw Error.NotFound()
            businessPermissionDataSource.getPermission(requestUserId, normalized.businessId, BusinessResource.EMPLOYEES)
                .assert(PermissionAction.UPDATE)
            val stored = employeeDataSource.getEmployee(normalized.businessId, normalized.id) ?: throw Error.NotFound()
            requireExtraWorkDaysAhead(normalized.schedule, stored.schedule, business.timeZone)
            val follows = normalized.followsBusinessSchedule ?: stored.followsBusinessSchedule
            val businessWeek = if (follows) businessWorkingWeek(normalized.businessId) else null
            if (stored.followsBusinessSchedule && businessWeek != null) requireBusinessHours(normalized, businessWeek)

            val schedule = scheduleToSave(normalized.schedule, businessWeek)
            employeeDataSource.updateEmployee(normalized.copy(schedule = schedule, followsBusinessSchedule = follows))
        }
    }

    private fun EmployeeUpdateModel.inputError(): BusinessError? {
        val hasInvalidName = !NameValidator.isValid(name) || !NameValidator.isValid(lastName, minLength = 0)
        val hasInvalidPhone = phone?.let { !PhoneValidator.isValid(it) } == true
        val hasInvalidEmail = email?.let { !EmailValidator.isValid(it) } == true
        val hasInvalidLabel =
            label?.let { !NameValidator.isValid(it, minLength = 1, Employee.LABEL_MAX_LENGTH) } == true
        return when {
            hasInvalidName || hasInvalidPhone || hasInvalidEmail || hasInvalidLabel ->
                UpdateEmployee.Error.ValidationError()

            schedule.days.values.any { it.isActive && it.workingTime.isEmpty() } ->
                UpdateEmployee.Error.ActiveDayWithoutWorkHours()

            schedule.hasEmptyWorkHour() -> UpdateEmployee.Error.EmptyWorkHourRange()

            schedule.dayOffs.any { it.start > it.end } -> UpdateEmployee.Error.InvalidDayOffRange()

            schedule.hasExtraWorkDayWithoutHours() -> UpdateEmployee.Error.ExtraWorkDayWithoutWorkHours()

            schedule.hasDuplicateExtraWorkDay() -> UpdateEmployee.Error.DuplicateExtraWorkDay()

            schedule.hasTooManyExtraWorkDays() -> UpdateEmployee.Error.ExtraWorkDaysLimitReached()

            else -> null
        }
    }

    private fun requireExtraWorkDaysAhead(sent: Schedule, stored: Schedule, timeZone: TimeZone) {
        val today = clock.now().toLocalDateTime(timeZone).date
        if (!stored.extraWorkDatesBefore(today).containsAll(sent.extraWorkDatesBefore(today))) {
            throw UpdateEmployee.Error.ExtraWorkDayInPast()
        }
    }

    private suspend fun businessWorkingWeek(businessId: Uuid): Schedule {
        val business = businessDataSource.getBusinessById(businessId) ?: throw Error.NotFound()
        return business.schedule.workingWeek()
    }

    private fun requireBusinessHours(employee: EmployeeUpdateModel, businessWeek: Schedule) {
        if (!employee.schedule.workingWeek().sameAs(businessWeek)) throw UpdateEmployee.Error.ScheduleFollowsBusiness()
    }

    private fun scheduleToSave(sent: Schedule, businessWeek: Schedule?): Schedule {
        if (businessWeek == null) return sent
        return businessWeek.copy(dayOffs = sent.dayOffs, extraWorkDays = sent.extraWorkDays)
    }
}
