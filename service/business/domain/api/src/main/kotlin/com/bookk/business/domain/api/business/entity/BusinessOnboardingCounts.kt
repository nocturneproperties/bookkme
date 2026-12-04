package com.bookk.business.domain.api.business.entity

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber

@Serializable
data class BusinessOnboardingCounts(
    @ProtoNumber(1) val created: Long,
    @ProtoNumber(2) val withService: Long,
    @ProtoNumber(3) val withWorkHours: Long,
    @ProtoNumber(4) val withLink: Long,
) {
    companion object {
        fun stub(
            created: Long = 0,
            withService: Long = 0,
            withWorkHours: Long = 0,
            withLink: Long = 0,
        ): BusinessOnboardingCounts {
            return BusinessOnboardingCounts(
                created = created,
                withService = withService,
                withWorkHours = withWorkHours,
                withLink = withLink,
            )
        }
    }
}
