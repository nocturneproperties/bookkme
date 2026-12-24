package com.bookk.business.domain.api.business.entity

import com.bookk.core.domain.entity.DemoBusinessKind
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

@Serializable
data class BusinessDemo(
    @ProtoNumber(1) val startedAt: Instant,
    @ProtoNumber(2) val expiresAt: Instant,
    @ProtoNumber(3) val kind: DemoBusinessKind,
) {
    companion object {
        fun stub(
            startedAt: Instant = Instant.fromEpochMilliseconds(0),
            expiresAt: Instant = startedAt + 14.days,
            kind: DemoBusinessKind = DemoBusinessKind.GENERAL,
        ): BusinessDemo {
            return BusinessDemo(startedAt = startedAt, expiresAt = expiresAt, kind = kind)
        }
    }
}
