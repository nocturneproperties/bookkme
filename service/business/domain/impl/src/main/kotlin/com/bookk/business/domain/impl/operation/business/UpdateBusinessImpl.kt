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
import com.bookk.core.domain.entity.Error
import com.bookk.server.business.client.api.BusinessDTO
import com.bookk.server.business.client.api.event.BusinessEvent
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
) : UpdateBusiness {
    override suspend fun invoke(
        requestUserId: Uuid,
        businessUpdateModel: BusinessUpdateModel,
    ): Result<Unit> = transactionManager.transaction {
        val locked = lockBusiness(businessUpdateModel.id)
        businessPermissionDataSource.getPermission(requestUserId, businessUpdateModel.id, BusinessResource.BUSINESS)
            .assert(PermissionAction.UPDATE)
        requireValidSchedule(businessUpdateModel.schedule)
        requireValidRetention(businessUpdateModel.clientDataRetentionMonths)
        currencyChangeOf(businessUpdateModel, locked)?.let {
            requireCurrencyChangeAllowed(businessUpdateModel.id, it)
        }

        val updatedAt = Clock.System.now()
        val business = businessDataSource.updateBusiness(truncated(businessUpdateModel), updatedAt)
        giveWorkingWeekToFollowers(businessUpdateModel)
        eventProducer.send(BusinessEvent.Updated(business = BusinessDTO.from(business), updatedAt = updatedAt))
    }

    private suspend fun lockBusiness(businessId: Uuid): LockedBusiness {
        return businessDataSource.lockBusiness(businessId, RowLock.EXCLUSIVE) ?: throw Error.NotFound()
    }

    private fun requireValidSchedule(schedule: Schedule?) {
        if (schedule == null) return
        if (schedule.days.values.any { it.isActive && it.workingTime.isEmpty() }) {
            throw UpdateBusiness.Error.ActiveDayWithoutWorkHours()
        }
        if (schedule.hasEmptyWorkHour()) throw UpdateBusiness.Error.EmptyWorkHourRange()
        if (schedule.dayOffs.any { it.start > it.end }) throw UpdateBusiness.Error.InvalidDayOffRange()
    }

    private fun requireValidRetention(months: Int?) {
        if (months == null) return
        if (months !in Business.CLIENT_DATA_RETENTION_MONTHS_RANGE) {
            throw UpdateBusiness.Error.ClientDataRetentionOutOfRange()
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
