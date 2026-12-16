package com.bookk.auth.domain.datasource

import kotlin.uuid.Uuid

interface CacheKeyDataSource {
    suspend fun get(deviceId: Uuid): ByteArray?
    suspend fun create(deviceId: Uuid, key: ByteArray)
    suspend fun delete(deviceId: Uuid)
    suspend fun getDeviceIdsWithKey(authId: Uuid): Set<Uuid>
}
