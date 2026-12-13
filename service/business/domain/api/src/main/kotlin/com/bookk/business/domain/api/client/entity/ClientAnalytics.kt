package com.bookk.business.domain.api.client.entity

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber

@Serializable
data class ClientAnalytics(
    @ProtoNumber(1) val newOnline: Int,
    @ProtoNumber(2) val newByTeam: Int,
    @ProtoNumber(3) val withAccount: Int,
    @ProtoNumber(4) val withoutAccount: Int,
) {
    companion object {
        fun stub(
            newOnline: Int = 0,
            newByTeam: Int = 0,
            withAccount: Int = 0,
            withoutAccount: Int = 0,
        ): ClientAnalytics {
            return ClientAnalytics(
                newOnline = newOnline,
                newByTeam = newByTeam,
                withAccount = withAccount,
                withoutAccount = withoutAccount,
            )
        }
    }
}
