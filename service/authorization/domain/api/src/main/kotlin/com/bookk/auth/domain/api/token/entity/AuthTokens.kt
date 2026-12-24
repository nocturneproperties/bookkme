package com.bookk.auth.domain.api.token.entity

import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.protobuf.ProtoNumber
import kotlin.time.Instant

@Serializable
data class AuthTokens(
    @ProtoNumber(1) val accessToken: String,
    @ProtoNumber(2) val refreshToken: String?,
    @Transient val refreshTokenExpiresAt: Instant? = null,
) {
    fun withoutRefreshToken(): AuthTokens {
        return copy(refreshToken = null)
    }

    companion object {
        fun stub(
            accessToken: String = "access-token",
            refreshToken: String? = "refresh-token",
            refreshTokenExpiresAt: Instant? = null,
        ): AuthTokens {
            return AuthTokens(accessToken, refreshToken, refreshTokenExpiresAt)
        }
    }
}
