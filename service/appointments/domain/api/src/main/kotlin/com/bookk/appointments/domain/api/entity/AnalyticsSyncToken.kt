package com.bookk.appointments.domain.api.entity

import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromByteArray
import kotlinx.serialization.encodeToByteArray
import kotlinx.serialization.protobuf.ProtoBuf
import kotlinx.serialization.protobuf.ProtoNumber
import kotlin.io.encoding.Base64
import kotlin.time.Instant
import kotlin.uuid.Uuid

@Serializable
data class AnalyticsSyncToken(
    @ProtoNumber(1) val issuedAt: Instant,
    @ProtoNumber(2) val businessId: Uuid,
    @ProtoNumber(3) val employeeUserId: Uuid?,
) {
    fun isFor(businessId: Uuid, employeeUserId: Uuid?): Boolean {
        return this.businessId == businessId && this.employeeUserId == employeeUserId
    }

    fun encode(): String {
        return encoding.encode(ProtoBuf.encodeToByteArray(this))
    }

    companion object {
        const val MAX_LENGTH = 256
        private val encoding = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT)

        fun decodeOrNull(text: String): AnalyticsSyncToken? {
            if (text.isEmpty() || text.length > MAX_LENGTH) return null
            return runCatching { ProtoBuf.decodeFromByteArray<AnalyticsSyncToken>(encoding.decode(text)) }.getOrNull()
        }

        fun stub(
            issuedAt: Instant = Instant.fromEpochMilliseconds(0),
            businessId: Uuid = Uuid.random(),
            employeeUserId: Uuid? = null,
        ): AnalyticsSyncToken {
            return AnalyticsSyncToken(issuedAt = issuedAt, businessId = businessId, employeeUserId = employeeUserId)
        }
    }
}
