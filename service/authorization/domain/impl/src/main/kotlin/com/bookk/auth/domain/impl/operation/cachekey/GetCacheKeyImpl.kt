package com.bookk.auth.domain.impl.operation.cachekey

import com.bookk.auth.domain.api.cachekey.entity.CacheKey
import com.bookk.auth.domain.api.cachekey.operation.GetCacheKey
import com.bookk.auth.domain.datasource.CacheKeyDataSource
import com.bookk.auth.domain.datasource.DeviceDataSource
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.entity.Error
import java.security.SecureRandom
import kotlin.uuid.Uuid

internal class GetCacheKeyImpl(
    private val deviceDataSource: DeviceDataSource,
    private val cacheKeyDataSource: CacheKeyDataSource,
    private val transactionManager: TransactionManager,
) : GetCacheKey {

    override suspend fun invoke(deviceId: Uuid): Result<CacheKey> = transactionManager.transaction {
        val device = deviceDataSource.getDeviceByIdForUpdate(deviceId) ?: throw Error.NotFound()
        if (!device.deviceInfo.isSignedIn) throw Error.NotFound()

        val key = cacheKeyDataSource.get(deviceId) ?: createKey(deviceId)
        CacheKey(key)
    }

    private suspend fun createKey(deviceId: Uuid): ByteArray {
        val key = ByteArray(CacheKey.SIZE_BYTES).also { secureRandom.nextBytes(it) }
        cacheKeyDataSource.create(deviceId, key)
        return key
    }

    private companion object {
        val secureRandom = SecureRandom()
    }
}
