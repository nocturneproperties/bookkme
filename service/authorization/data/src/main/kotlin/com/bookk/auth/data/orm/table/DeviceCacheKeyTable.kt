package com.bookk.auth.data.orm.table

import com.bookk.auth.domain.api.cachekey.entity.CacheKey
import library.encryption.WrappedKey
import org.jetbrains.exposed.v1.core.ReferenceOption
import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.datetime.timestamp
import kotlin.time.Clock

internal object DeviceCacheKeyTable : Table("device_cache_key") {
    val deviceId = reference("device_id", AuthDeviceTable, onDelete = ReferenceOption.CASCADE)
    val wrappedKey = binary("wrapped_key", CacheKey.SIZE_BYTES + WrappedKey.OVERHEAD_BYTES)
    val masterKeyVersion = integer("master_key_version")
    val createdAt = timestamp("created_at").clientDefault { Clock.System.now() }

    override val primaryKey = PrimaryKey(deviceId)
}
