package com.bookk.auth.domain.api.recovery.entity

import com.bookk.auth.domain.api.authentication.entity.FinishRegistrationRequest
import com.bookk.auth.domain.api.authentication.entity.VerifySignInRequest.DeviceInfo
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber
import kotlin.uuid.Uuid

@Serializable
data class AccountRecoveryFinishRequest(
    @ProtoNumber(1) override val requestId: String,
    @ProtoNumber(2) override val publicKeyCredentialJson: String,
    @ProtoNumber(3) val deviceInfo: DeviceInfo,
    @ProtoNumber(4) val cookieSession: Boolean = false,
) : FinishRegistrationRequest {
    companion object {
        fun stub(
            requestId: String = Uuid.random().toString(),
            publicKeyCredentialJson: String = "{}",
            deviceInfo: DeviceInfo = DeviceInfo(deviceUUID = Uuid.random(), deviceName = "Pixel 9"),
            cookieSession: Boolean = false,
        ): AccountRecoveryFinishRequest {
            return AccountRecoveryFinishRequest(requestId, publicKeyCredentialJson, deviceInfo, cookieSession)
        }
    }
}
