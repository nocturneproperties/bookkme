package com.bookk.business.domain.impl.operation.business

import com.bookk.business.domain.api.business.entity.Business
import com.bookk.business.domain.api.business.entity.BusinessResource
import com.bookk.business.domain.api.business.entity.BusinessUpdateModel
import com.bookk.business.domain.api.business.operation.UpdateBusiness
import com.bookk.business.domain.datasource.BusinessDataSource
import com.bookk.business.domain.datasource.BusinessPermissionDataSource
import com.bookk.business.domain.datasource.EmployeeDataSource
import com.bookk.business.domain.datasource.LockedBusiness
import com.bookk.business.domain.datasource.RowLock
import com.bookk.business.domain.datasource.ServiceDataSource
import com.bookk.core.data.eventstreaming.StandardEventProducer
import com.bookk.core.data.eventstreaming.send
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.entity.BusinessError
import com.bookk.core.domain.entity.Error
import com.bookk.server.business.client.api.BusinessDTO
import com.bookk.server.business.client.api.event.BusinessEvent
import kotlinx.datetime.toLocalDateTime
import library.permissions.PermissionAction
import library.permissions.assert
import library.schedule.Schedule
import library.validation.CurrencyValidator
import kotlin.time.Clock
import kotlin.uuid.Uuid

internal class UpdateBusinessImpl(
    private val businessDataSource: BusinessDataSource,
    private val serviceDataSource: ServiceDataSource,
    private val employeeDataSource: EmployeeDataSource,
    private val businessPermissionDataSource: BusinessPermissionDataSource,
    private val transactionManager: TransactionManager,
    private val eventProducer: StandardEventProducer,
    private val clock: Clock,
) : UpdateBusiness {
    override suspend fun invoke(
        requestUserId: Uuid,
        businessUpdateModel: BusinessUpdateModel,
    ): Result<Unit> {
        val inputError = businessUpdateModel.inputError()
        if (inputError != null) return Result.failure(inputError)

        return transactionManager.transaction {
            val locked = lockBusiness(businessUpdateModel.id)
            businessPermissionDataSource.getPermission(requestUserId, businessUpdateModel.id, BusinessResource.BUSINESS)
                .assert(PermissionAction.UPDATE)
            requireExtraWorkDaysAhead(businessUpdateModel, locked)
            currencyChangeOf(businessUpdateModel, locked)?.let {
                requireCurrencyChangeAllowed(businessUpdateModel.id, it)
            }

            val updatedAt = clock.now()
            val business = businessDataSource.updateBusiness(truncated(businessUpdateModel), updatedAt)
            giveWorkingWeekToFollowers(businessUpdateModel)
            eventProducer.send(BusinessEvent.Updated(business = BusinessDTO.from(business), updatedAt = updatedAt))
        }
    }

    private fun BusinessUpdateModel.inputError(): BusinessError? {
        return scheduleError(schedule) ?: retentionError(clientDataRetentionMonths)
    }

    private fun scheduleError(schedule: Schedule?): BusinessError? {
        if (schedule == null) return null
        return when {
            schedule.days.values.any { it.isActive && it.workingTime.isEmpty() } ->
                UpdateBusiness.Error.ActiveDayWithoutWorkHours()

            schedule.hasEmptyWorkHour() -> UpdateBusiness.Error.EmptyWorkHourRange()

            schedule.dayOffs.any { it.start > it.end } -> UpdateBusiness.Error.InvalidDayOffRange()

            schedule.hasExtraWorkDayWithoutHours() -> UpdateBusiness.Error.ExtraWorkDayWithoutWorkHours()

            schedule.hasDuplicateExtraWorkDay() -> UpdateBusiness.Error.DuplicateExtraWorkDay()

            schedule.hasTooManyExtraWorkDays() -> UpdateBusiness.Error.ExtraWorkDaysLimitReached()

            else -> null
        }
    }

    private fun retentionError(months: Int?): BusinessError? {
        if (months == null || months in Business.CLIENT_DATA_RETENTION_MONTHS_RANGE) return null
        return UpdateBusiness.Error.ClientDataRetentionOutOfRange()
    }

    private suspend fun lockBusiness(businessId: Uuid): LockedBusiness {
        return businessDataSource.lockBusiness(businessId, RowLock.EXCLUSIVE) ?: throw Error.NotFound()
    }

    private suspend fun requireExtraWorkDaysAhead(model: BusinessUpdateModel, locked: LockedBusiness) {
        val today = clock.now().toLocalDateTime(model.timeZone ?: locked.timeZone).date
        val pastDates = model.schedule?.extraWorkDatesBefore(today).orEmpty()
        if (pastDates.isEmpty()) return
        val stored = businessDataSource.getBusinessById(model.id) ?: throw Error.NotFound()
        if (!stored.schedule.extraWorkDatesBefore(today).containsAll(pastDates)) {
            throw UpdateBusiness.Error.ExtraWorkDayInPast()
        }
    }

    private fun currencyChangeOf(model: BusinessUpdateModel, locked: LockedBusiness): CurrencyChange? {
        return model.currencyCode?.let { CurrencyChange(requested = it, stored = locked.currencyCode) }
    }

    private suspend fun requireCurrencyChangeAllowed(businessId: Uuid, change: CurrencyChange) {
        if (change.requested == change.stored) return
        if (!CurrencyValidator.isValid(change.requested)) throw UpdateBusiness.Error.InvalidCurrency()
        val pricesAreDenominatedInStoredCurrency = CurrencyValidator.isValid(change.stored)
        if (pricesAreDenominatedInStoredCurrency && serviceDataSource.hasServices(businessId)) {
            throw UpdateBusiness.Error.CurrencyLocked()
        }
    }

    private fun truncated(model: BusinessUpdateModel): BusinessUpdateModel {
        return model.copy(
            name = model.name?.take(Business.MAX_NAME_LENGTH),
            description = model.description?.take(Business.MAX_DESCRIPTION_LENGTH),
            address = model.address?.take(Business.MAX_ADDRESS_LENGTH),
            socials = model.socials?.map { it.copy(value = it.value?.take(Business.MAX_SOCIAL_LENGTH)) },
        )
    }

    private suspend fun giveWorkingWeekToFollowers(model: BusinessUpdateModel) {
        val schedule = model.schedule ?: return
        employeeDataSource.replaceWorkingWeekOfFollowers(model.id, schedule.workingWeek())
    }
}

private class CurrencyChange(val requested: String, val stored: String)
