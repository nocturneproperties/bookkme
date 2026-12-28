package com.bookk.appointments.domain.impl.operation

import com.bookk.appointments.domain.api.entity.AppointmentSettings
import com.bookk.appointments.domain.api.entity.AppointmentSettingsUpdate
import com.bookk.appointments.domain.api.operation.EditSettings
import com.bookk.appointments.domain.datasource.AppointmentPermissionDataSource
import com.bookk.appointments.domain.datasource.AppointmentSettingsDataSource
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.entity.Error
import library.permissions.PermissionAction
import library.permissions.assert
import kotlin.uuid.Uuid

internal class EditSettingsImpl(
    private val settingsSource: AppointmentSettingsDataSource,
    private val permissionsSource: AppointmentPermissionDataSource,
    private val transactionManager: TransactionManager,
) : EditSettings {
    override suspend fun invoke(userId: Uuid, update: AppointmentSettingsUpdate): Result<AppointmentSettings> {
        if (update.clientReminders?.isValid() == false) {
            return Result.failure(EditSettings.Error.ClientRemindersInvalid())
        }
        if (!update.isMaxBookingDaysAheadValid()) return Result.failure(EditSettings.Error.MaxBookingDaysAheadInvalid())
        if (!update.isMinBookingNoticeValid()) return Result.failure(EditSettings.Error.MinBookingNoticeInvalid())

        return save(userId, update)
    }

    private suspend fun save(
        userId: Uuid,
        update: AppointmentSettingsUpdate,
    ): Result<AppointmentSettings> = transactionManager.transaction {
        val locked = settingsSource.getForUpdate(update.businessId)
        val permission = permissionsSource.getPermission(userId, update.businessId)
        permission.assert(PermissionAction.UPDATE)
        val current = locked ?: throw Error.NotFound()
        if (!update.keepsNoticeWithinBookingLimit(current)) throw EditSettings.Error.MinBookingNoticeInvalid()

        settingsSource.update(update).copy(permissions = permission)
    }
}
