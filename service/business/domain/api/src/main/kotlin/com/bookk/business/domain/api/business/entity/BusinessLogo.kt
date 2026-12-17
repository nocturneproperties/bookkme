package com.bookk.business.domain.api.business.entity

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber
import kotlin.uuid.Uuid

@Serializable
data class BusinessLogo(
    @ProtoNumber(1) val path: String,
    @ProtoNumber(2) val version: String,
) {
    companion object {
        fun of(businessId: Uuid, version: String): BusinessLogo {
            return BusinessLogo(path = "/api/business/$businessId/logo?version=$version", version = version)
        }

        fun stub(businessId: Uuid = Uuid.random(), version: String = "0123456789abcdef"): BusinessLogo {
            return of(businessId, version)
        }
    }
}
