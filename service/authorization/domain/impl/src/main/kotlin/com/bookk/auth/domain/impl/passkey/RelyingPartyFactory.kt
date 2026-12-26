package com.bookk.auth.domain.impl.passkey

import com.bookk.core.AppLevelConstants
import com.yubico.webauthn.CredentialRepository
import com.yubico.webauthn.RelyingParty
import com.yubico.webauthn.data.RelyingPartyIdentity

internal fun createRelyingParty(credentialRepository: CredentialRepository, origins: PasskeyOrigins): RelyingParty {
    val identity = RelyingPartyIdentity.builder()
        .id(AppLevelConstants.domainName)
        .name(AppLevelConstants.APP_NAME)
        .build()
    return RelyingParty.builder()
        .identity(identity)
        .credentialRepository(credentialRepository)
        .origins(origins.values)
        .build()
}
