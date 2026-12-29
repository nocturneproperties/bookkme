package com.bookk.notifications.data.datasource

import com.bookk.core.data.DataSource
import com.bookk.core.domain.entity.Error
import com.bookk.core.domain.entity.Language
import com.bookk.notifications.data.orm.entity.DeviceEntity
import com.bookk.notifications.data.orm.table.DeviceTable
import com.bookk.notifications.domain.api.entity.Device
import com.bookk.notifications.domain.datasource.DeviceDataSource
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.isNull
import org.jetbrains.exposed.v1.core.lessEq
import org.jetbrains.exposed.v1.core.or
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.upsert
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class DeviceDataSourceImpl : DataSource(), DeviceDataSource {

    override suspend fun getOrCreate(
        authId: Uuid,
        deviceUUID: Uuid,
        userId: Uuid,
        language: Language,
        updatedAt: Instant,
    ): Device = dbQuery {
        DeviceTable.upsert(onUpdate = { it[DeviceTable.id] = DeviceTable.id }) {
            it[DeviceTable.authId] = authId
            it[deviceUuid] = deviceUUID
            it[DeviceTable.userId] = userId
            it[notificationToken] = null
            it[DeviceTable.language] = language
            it[sourceUpdatedAt] = updatedAt
        }
        val device = checkNotNull(DeviceEntity.findAndUpdateLanguage(authId, deviceUUID, language, updatedAt)).domain()
        if (device.userId != userId) throw Error.OperationNotAllowed()
        device
    }

    override suspend fun getByUserId(userId: Uuid): List<Device> = dbQuery {
        DeviceEntity
            .find { DeviceTable.userId eq userId }
            .map { it.domain() }
    }

    override suspend fun getLastUsedLanguage(userId: Uuid): Language? = dbQuery {
        DeviceEntity
            .find { DeviceTable.userId eq userId }
            .maxByOrNull { it.updatedAt ?: it.createdAt }
            ?.language
    }

    override suspend fun updateToken(authId: Uuid, deviceUuid: Uuid, token: String?): Device = dbQuery {
        DeviceEntity.findAndUpdateToken(authId, deviceUuid, token)?.domain() ?: throw Error.NotFound()
    }

    override suspend fun clearTokenRegisteredBefore(authId: Uuid, deviceUuid: Uuid, before: Instant) = dbQuery {
        DeviceEntity.findAndClearTokenRegisteredBefore(authId, deviceUuid, before)
    }

    override suspend fun updateLanguage(
        authId: Uuid,
        deviceUuid: Uuid,
        language: Language,
        updatedAt: Instant,
    ) = dbQuery<Unit> {
        DeviceEntity.findAndUpdateLanguage(authId, deviceUuid, language, updatedAt) ?: throw Error.NotFound()
    }

    override suspend fun getOlderDevicesWithSameToken(authId: Uuid, deviceUuid: Uuid): List<Uuid> = dbQuery {
        val registering = DeviceEntity.findByAuthIdAndUuid(authId, deviceUuid) ?: return@dbQuery emptyList()

        DeviceEntity.findOlderWithSameToken(registering).map { it.deviceUUID }
    }

    override suspend fun deleteUpdatedBy(authId: Uuid, deviceUuid: Uuid, deletedAt: Instant) = dbQuery<Unit> {
        val isUpdatedBy = DeviceTable.sourceUpdatedAt.isNull() or (DeviceTable.sourceUpdatedAt lessEq deletedAt)
        DeviceTable.deleteWhere {
            (DeviceTable.authId eq authId) and (DeviceTable.deviceUuid eq deviceUuid) and isUpdatedBy
        }
    }
}
