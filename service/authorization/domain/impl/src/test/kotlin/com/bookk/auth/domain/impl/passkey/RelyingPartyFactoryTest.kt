package com.bookk.auth.domain.impl.passkey

import com.bookk.core.AppLevelConstants
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.yubico.webauthn.CredentialRepository
import com.yubico.webauthn.FinishAssertionOptions
import com.yubico.webauthn.FinishRegistrationOptions
import com.yubico.webauthn.RelyingParty
import com.yubico.webauthn.StartAssertionOptions
import com.yubico.webauthn.StartRegistrationOptions
import com.yubico.webauthn.data.PublicKeyCredential
import com.yubico.webauthn.data.UserIdentity
import com.yubico.webauthn.data.UserVerificationRequirement
import com.yubico.webauthn.exception.AssertionFailedException
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.Optional
import kotlin.uuid.Uuid
import com.yubico.webauthn.data.ByteArray as YubicoByteArray

internal class RelyingPartyFactoryTest {

    private class SutFixture(siteDomainName: String) {
        val credentialRepository = mockk<CredentialRepository>()
        val authenticator = TestPasskeyAuthenticator()
        val userHandle = Uuid.random().toByteArray()
        val sut: RelyingParty = createRelyingParty(
            credentialRepository,
            passkeyOrigins(AppLevelConstants.domainName, siteDomainName, extraOrigins = ""),
        )

        init {
            every { credentialRepository.getCredentialIdsForUsername(any()) } returns emptySet()
            every { credentialRepository.getUsernameForUserHandle(any()) } returns Optional.of("username")
            every { credentialRepository.lookup(any(), any()) } returns
                Optional.of(authenticator.registeredCredential(userHandle))
            every { credentialRepository.lookupAll(any()) } returns emptySet()
        }

        fun signIn(origin: String): Boolean {
            val request = sut.startAssertion(
                StartAssertionOptions.builder().userVerification(UserVerificationRequirement.REQUIRED).build(),
            )
            val assertion = authenticator.assertion(
                request.publicKeyCredentialRequestOptions.challenge.base64Url,
                userHandle,
                origin = origin,
            )
            val options = FinishAssertionOptions.builder()
                .request(request)
                .response(PublicKeyCredential.parseAssertionResponseJson(assertion))
                .build()
            return sut.finishAssertion(options).isSuccess
        }

        fun signUp(origin: String) {
            val user = UserIdentity
                .builder()
                .name("web")
                .displayName("Web")
                .id(YubicoByteArray(userHandle))
                .build()
            val request = sut.startRegistration(StartRegistrationOptions.builder().user(user).build())
            val registration = authenticator.registration(request.challenge.base64Url, origin = origin)
            val options = FinishRegistrationOptions.builder()
                .request(request)
                .response(PublicKeyCredential.parseRegistrationResponseJson(registration))
                .build()
            sut.finishRegistration(options)
        }
    }

    @Test
    fun `should verify a passkey sign-in made on the web app's origin`() = runUnitTest {
        given()
        val fixture = SutFixture(siteDomainName = "bookkme.com")

        whenn()
        val verified = fixture.signIn(origin = "https://app.bookkme.com")

        then()
        assertTrue(verified)
    }

    @Test
    fun `should verify a passkey created on the web app's origin`() = runUnitTest {
        given()
        val fixture = SutFixture(siteDomainName = "bookkme.com")

        whenn()
        val signUp = runCatching { fixture.signUp(origin = "https://app.bookkme.com") }

        then()
        assertTrue(signUp.isSuccess)
    }

    @Test
    fun `should refuse a sign-in from the web app's origin when no website domain is set`() = runUnitTest {
        given()
        val fixture = SutFixture(siteDomainName = "")

        whenn()
        val refusal = { fixture.signIn(origin = "https://app.bookkme.com") }

        then()
        assertThrows(AssertionFailedException::class.java) { refusal() }
    }
}
