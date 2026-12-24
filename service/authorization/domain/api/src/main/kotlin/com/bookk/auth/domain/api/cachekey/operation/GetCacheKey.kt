package com.bookk.auth.domain.api.cachekey.operation

import com.bookk.auth.domain.api.cachekey.entity.CacheKey
import kotlin.uuid.Uuid

interface GetCacheKey {
    suspend operator fun invoke(deviceId: Uuid): Result<CacheKey>
}
