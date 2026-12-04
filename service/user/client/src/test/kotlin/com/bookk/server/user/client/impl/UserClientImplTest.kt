package com.bookk.server.user.client.impl

import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.server.user.client.api.CreateUserRequest
import com.bookk.user.domain.api.entity.AcceptedLegalDocuments
import com.bookk.user.domain.api.entity.FounderProfile
import com.bookk.user.domain.api.entity.NewUser
import com.bookk.user.domain.api.entity.ProfileName
import com.bookk.user.domain.api.entity.UserId
import com.bookk.user.domain.api.operation.ChangeTelegramUsername
import com.bookk.user.domain.api.operation.ChangeUserEmail
import com.bookk.user.domain.api.operation.CreateUser
import com.bookk.user.domain.api.operation.GetFounderProfile
import com.bookk.user.domain.api.operation.UpgradeDemoProfile
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.slot
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.uuid.Uuid

internal class UserClientImplTest {

    private class SutFixture {
        val createUser = mockk<CreateUser>()
        val changeUserEmail = mockk<ChangeUserEmail>()
        val changeTelegramUsername = mockk<ChangeTelegramUsername>()
        val upgradeDemoProfile = mockk<UpgradeDemoProfile>()
        val getFounderProfile = mockk<GetFounderProfile>()
        val sut = UserClientImpl(
            mockk(),
            mockk(),
            createUser,
            changeUserEmail,
            changeTelegramUsername,
            upgradeDemoProfile,
            getFounderProfile,
        )
    }

    @Test
    fun `should create the user with the documents it accepted and the Telegram user id and username`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val accepted =
            AcceptedLegalDocuments(
                privacyPolicy = "2026-01-01",
                termsOfService = "2025-06-01",
                dataProcessingAgreement = null,
            )
        val sent = slot<NewUser>()
        coEvery { fixture.createUser.invoke(capture(sent)) } returns Result.success(UserId(userId))

        whenn()
        val result = fixture.sut.createUser(CreateUserRequest("Ann", "Lee", "ann@example.com", accepted, 42, "ann_lee"))

        then()
        assertEquals(userId, result.getOrNull())
        assertEquals(NewUser("Ann", "Lee", "ann@example.com", accepted, 42, "ann_lee"), sent.captured)
    }

    @Test
    fun `should tell the user service that the new user starts a business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val accepted = AcceptedLegalDocuments("2026-01-01", "2025-06-01", "2027-01-01")
        val sent = slot<NewUser>()
        coEvery { fixture.createUser.invoke(capture(sent)) } returns Result.success(UserId(Uuid.random()))
        val request = CreateUserRequest("Ann", "", "demo@example.com", accepted, null, null, startsBusiness = true)

        whenn()
        fixture.sut.createUser(request)

        then()
        assertTrue(sent.captured.startsBusiness)
    }

    @Test
    fun `should store a verified email for the user`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        coEvery { fixture.changeUserEmail.invoke(userId, "new@example.com") } returns Result.success(Unit)

        whenn()
        val result = fixture.sut.changeEmail(userId, "new@example.com")

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) { fixture.changeUserEmail.invoke(userId, "new@example.com") }
    }

    @Test
    fun `should store the user's Telegram username`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        coEvery { fixture.changeTelegramUsername.invoke(userId, "ann_lee") } returns Result.success(Unit)

        whenn()
        val result = fixture.sut.changeTelegramUsername(userId, "ann_lee")

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) { fixture.changeTelegramUsername.invoke(userId, "ann_lee") }
    }

    @Test
    fun `should replace a demo profile's email and name`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val name = ProfileName.stub()
        coEvery { fixture.upgradeDemoProfile.invoke(userId, "new@example.com", name) } returns Result.success(Unit)

        whenn()
        val result = fixture.sut.upgradeDemoProfile(userId, "new@example.com", name)

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) { fixture.upgradeDemoProfile.invoke(userId, "new@example.com", name) }
    }

    @Test
    fun `should return the founder's profile with their legal document acceptance`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val profile = FounderProfile.stub(legalDocumentsAccepted = false)
        coEvery { fixture.getFounderProfile.invoke(profile.user.id) } returns Result.success(profile)

        whenn()
        val result = fixture.sut.getFounder(profile.user.id).getOrThrow()

        then()
        assertEquals(profile.user.id, result.user.id)
        assertEquals(profile.user.email, result.user.email)
        assertEquals(false, result.legalDocumentsAccepted)
    }
}
