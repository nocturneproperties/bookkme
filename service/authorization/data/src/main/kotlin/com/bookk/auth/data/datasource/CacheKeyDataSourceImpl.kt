package com.bookk.auth.data.datasource

import com.bookk.auth.data.orm.table.AuthDeviceTable
import com.bookk.auth.data.orm.table.DeviceCacheKeyTable
import com.bookk.auth.domain.datasource.CacheKeyDataSource
import com.bookk.core.data.DataSource
import library.encryption.KeyWrapper
import library.encryption.WrappedKey
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.select
import kotlin.uuid.Uuid

internal class CacheKeyDataSourceImpl(
    private val keyWrapper: KeyWrapper,
) : DataSource(), CacheKeyDataSource {

    override suspend fun get(deviceId: Uuid): ByteArray? = dbQuery {
        DeviceCacheKeyTable
            .select(DeviceCacheKeyTable.wrappedKey, DeviceCacheKeyTable.masterKeyVersion)
            .where { DeviceCacheKeyTable.deviceId eq deviceId }
            .singleOrNull()
            ?.let { keyWrapper.unwrap(deviceId, it.toWrappedKey()) }
    }

    override suspend fun create(deviceId: Uuid, key: ByteArray) = dbQuery<Unit> {
        val wrapped = keyWrapper.wrap(deviceId, key)
        DeviceCacheKeyTable.insert {
            it[DeviceCacheKeyTable.deviceId] = deviceId
            it[wrappedKey] = wrapped.bytes
            it[masterKeyVersion] = wrapped.masterKeyVersion
        }
    }

    override suspend fun delete(deviceId: Uuid) = dbQuery<Unit> {
        DeviceCacheKeyTable.deleteWhere { DeviceCacheKeyTable.deviceId eq deviceId }
    }

    override suspend fun getDeviceIdsWithKey(authId: Uuid): Set<Uuid> = dbQuery {
        DeviceCacheKeyTable
            .innerJoin(AuthDeviceTable)
            .select(DeviceCacheKeyTable.deviceId)
            .where { AuthDeviceTable.userAuthId eq authId }
            .map { it[DeviceCacheKeyTable.deviceId].value }
            .toSet()
    }
}

private fun ResultRow.toWrappedKey(): WrappedKey {
    return WrappedKey(this[DeviceCacheKeyTable.wrappedKey], this[DeviceCacheKeyTable.masterKeyVersion])
}
