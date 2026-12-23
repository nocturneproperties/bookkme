package com.bookk.debug.microservice.signin

import com.bookk.user.domain.api.entity.AcceptedLegalDocuments
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber
import kotlin.uuid.Uuid

@Serializable
data class SignInWithoutPasskeyRequest(
    @ProtoNumber(1) val email: String,
    @ProtoNumber(2) val deviceInfo: DeviceInfo,
    @ProtoNumber(3) val name: String?,
    @ProtoNumber(4) val lastName: String?,
    @ProtoNumber(5) val acceptedDocuments: AcceptedLegalDocuments?,
) {
    @Serializable
    data class DeviceInfo(
        @ProtoNumber(1) val deviceUUID: Uuid,
        @ProtoNumber(2) val deviceName: String,
    )

    companion object {
        fun stub(
            email: String = "user@example.com",
            deviceInfo: DeviceInfo = DeviceInfo(Uuid.random(), "Pixel 9"),
            name: String? = "Alice",
            lastName: String? = "Smith",
            acceptedDocuments: AcceptedLegalDocuments? = AcceptedLegalDocuments("2026-01-01", "2025-06-01", null),
        ): SignInWithoutPasskeyRequest {
            return SignInWithoutPasskeyRequest(email, deviceInfo, name, lastName, acceptedDocuments)
        }
    }
}
