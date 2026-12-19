package com.bookk.business.domain.impl.operation.business

import com.bookk.business.domain.api.business.entity.Business
import com.bookk.business.domain.api.business.entity.BusinessCreateRequest
import com.bookk.business.domain.api.business.entity.BusinessPermissions
import com.bookk.business.domain.api.business.operation.CreateBusiness
import com.bookk.business.domain.api.employee.entity.Employee
import com.bookk.business.domain.api.employee.entity.ScheduleFollowing
import com.bookk.business.domain.api.user.entity.UserLimits
import com.bookk.business.domain.datasource.BusinessDataSource
import com.bookk.business.domain.datasource.BusinessLinkDataSource
import com.bookk.business.domain.datasource.EmployeeDataSource
import com.bookk.business.domain.datasource.UserLimitsDataSource
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.mockTransaction
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.server.user.client.UserClient
import com.bookk.server.user.client.api.FounderSnapshot
import com.bookk.server.user.client.api.UserSnapshot
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.confirmVerified
import io.mockk.mockk
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import library.schedule.DayOffRange
import library.schedule.Schedule
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.uuid.Uuid

internal class CreateBusinessImplTest {

    private class SutFixture {
        val businessDataSource = mockk<BusinessDataSource> { coEvery { countBusinessesOwnedBy(any()) } returns 0 }
        val employeeDataSource = mockk<EmployeeDataSource>()
        val userLimitsDataSource = mockk<UserLimitsDataSource> {
            coEvery { lockForUser(any()) } answers { UserLimits.stub(userId = firstArg()) }
        }
        val businessLinkDataSource = mockk<BusinessLinkDataSource>(relaxUnitFun = true) {
            coEvery { getLinkByNameForUpdate(any()) } returns null
        }
        val userClient = mockk<UserClient> {
            coEvery { getFounder(any()) } answers { Result.success(founder(firstArg(), accepted = true)) }
        }
        val transactionManager = mockk<TransactionManager>()
        val sut = CreateBusinessImpl(
            businessDataSource,
            userLimitsDataSource,
            BusinessFounder(businessDataSource, employeeDataSource, businessLinkDataSource),
            userClient,
            transactionManager,
        )

        fun ownerAcceptedDocuments(userId: Uuid, accepted: Boolean) {
            coEvery { userClient.getFounder(userId) } returns Result.success(founder(userId, accepted))
        }

        private fun founder(userId: Uuid, accepted: Boolean): FounderSnapshot {
            return FounderSnapshot.stub(UserSnapshot.stub(id = userId), legalDocumentsAccepted = accepted)
        }

        fun creates(userId: Uuid, business: Business) {
            transactionManager.mockTransaction()
            coEvery { businessDataSource.createBusiness(userId, any(), any(), any(), any()) } returns business
            coEvery { employeeDataSource.createEmployee(any()) } returns Employee.stub(businessId = business.id)
        }
    }

    @Test
    fun `should refuse a new business when the owner already owns their maximum of businesses`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { userLimitsDataSource.lockForUser(userId) } returns UserLimits.stub(userId, maxBusinesses = 2)
            coEvery { businessDataSource.countBusinessesOwnedBy(userId) } returns 2
        }

        whenn()
        val result = fixture.sut(userId, request(), isDemo = false)

        then()
        assertTrue(result.exceptionOrNull() is CreateBusiness.Error.OwnedBusinessesLimitReached)
        coVerify(exactly = 0) { fixture.businessDataSource.createBusiness(any(), any(), any(), any()) }
    }

    @Test
    fun `should lock the owner's limits before creating a business one below their limit`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val business = Business.stub(name = "Name", currencyCode = "USD")
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { userLimitsDataSource.lockForUser(userId) } returns UserLimits.stub(userId, maxBusinesses = 2)
            coEvery { businessDataSource.countBusinessesOwnedBy(userId) } returns 1
            coEvery { businessDataSource.createBusiness(userId, "Name", "USD", TimeZone.UTC) } returns business
            coEvery { employeeDataSource.createEmployee(any()) } returns Employee.stub(businessId = business.id)
        }

        whenn()
        val result = fixture.sut(userId, request(), isDemo = false)

        then()
        assertTrue(result.isSuccess)
        coVerifyOrder {
            fixture.userLimitsDataSource.lockForUser(userId)
            fixture.businessDataSource.countBusinessesOwnedBy(userId)
            fixture.businessDataSource.createBusiness(userId, "Name", "USD", TimeZone.UTC)
        }
    }

    @Test
    fun `should read the owner from the user service outside the transaction`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        var readInTransaction: Boolean? = null
        with(fixture) {
            creates(userId, Business.stub())
            coEvery { userClient.getFounder(userId) } coAnswers {
                readInTransaction = transactionManager.isInTransaction()
                Result.success(FounderSnapshot.stub(UserSnapshot.stub(id = userId)))
            }
        }

        whenn()
        val result = fixture.sut(userId, request(), isDemo = false)

        then()
        assertTrue(result.isSuccess)
        assertEquals(false, readInTransaction)
    }

    @Test
    fun `should create business successfully when valid data provided`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val business = Business.stub(name = "Name", currencyCode = "USD")
        val user = UserSnapshot.stub(
            id = userId,
            name = "Owner",
            lastName = "Ownerson",
            email = "owner@example.com",
            phone = "+10000000000",
        )
        val ownerEmployee = Employee.stub(businessId = business.id, userId = userId)
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { businessDataSource.createBusiness(userId, "Name", "USD", TimeZone.UTC) } returns business
            coEvery { userClient.getFounder(userId) } returns Result.success(FounderSnapshot.stub(user))
            coEvery { employeeDataSource.createEmployee(any()) } returns ownerEmployee
        }

        whenn()
        val result = fixture.sut(userId, request(), isDemo = false)

        then()
        assertTrue(result.isSuccess)
        assertEquals(
            business.copy(permissions = BusinessPermissions.FULL, employeeId = ownerEmployee.id, clientId = null),
            result.getOrNull(),
        )
        coVerify(exactly = 1) {
            fixture.employeeDataSource.createEmployee(
                match {
                    it.businessId == business.id &&
                        it.userId == userId &&
                        it.name == user.name &&
                        it.lastName == user.lastName &&
                        it.email == user.email &&
                        it.phone == user.phone &&
                        it.permissions == BusinessPermissions.FULL
                },
            )
        }
    }

    @Test
    fun `should give the owner an exact copy of the new business schedule`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val business = Business.stub(name = "Name", currencyCode = "USD").copy(
            schedule = Schedule().copy(dayOffs = listOf(DayOffRange(LocalDate(2026, 6, 22), LocalDate(2026, 6, 22)))),
        )
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { businessDataSource.createBusiness(userId, "Name", "USD", TimeZone.UTC) } returns business
            coEvery { employeeDataSource.createEmployee(any()) } returns Employee.stub(businessId = business.id)
        }

        whenn()
        fixture.sut(userId, request(), false)

        then()
        coVerify(exactly = 1) {
            fixture.employeeDataSource.createEmployee(
                match {
                    it.schedule == business.schedule &&
                        it.scheduleFollowing == ScheduleFollowing.FULL
                },
            )
        }
    }

    @Test
    fun `should return failure when name is too short`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()

        whenn()
        val result = fixture.sut(Uuid.random(), request(name = "A"), isDemo = false)

        then()
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is CreateBusiness.Error.BusinessValidationError)
    }

    @Test
    fun `should return failure when name is too long`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()

        whenn()
        val result = fixture.sut(Uuid.random(), request(name = "A".repeat(513)), isDemo = false)

        then()
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is CreateBusiness.Error.BusinessValidationError)
    }

    @Test
    fun `should create another business when the user already owns one`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val business = Business.stub(name = "Name", currencyCode = "USD")
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { businessDataSource.countBusinessesOwnedBy(userId) } returns 1
            coEvery { businessDataSource.createBusiness(userId, "Name", "USD", TimeZone.UTC) } returns business
            coEvery { employeeDataSource.createEmployee(any()) } returns Employee.stub(businessId = business.id)
        }

        whenn()
        val result = fixture.sut(userId, request(), isDemo = false)

        then()
        assertEquals(business.id, result.getOrNull()?.id)
    }

    @Test
    fun `should return failure when currency code is not a supported currency`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        fixture.transactionManager.mockTransaction()

        whenn()
        val result = fixture.sut(userId, request(currencyCode = "ABC"), isDemo = false)

        then()
        assertTrue(result.exceptionOrNull() is CreateBusiness.Error.InvalidCurrency)
        coVerify(exactly = 0) { fixture.businessDataSource.createBusiness(any(), any(), any(), any()) }
    }

    @Test
    fun `should mark a demo account's business as demo and give it a demo link`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val business = Business.stub(ownerId = userId, demo = true)
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { businessDataSource.createBusiness(userId, "Name", "USD", TimeZone.UTC, true) } returns business
            coEvery { employeeDataSource.createEmployee(any()) } returns Employee.stub(businessId = business.id)
        }

        whenn()
        val result = fixture.sut(userId, request(), isDemo = true)

        then()
        assertTrue(result.getOrThrow().demo)
        coVerify(exactly = 1) {
            fixture.businessLinkDataSource.createLink(business.id, match { BusinessLinkPolicy.isDemoName(it) })
        }
    }

    @Test
    fun `should not give a regular business a link`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val business = Business.stub(ownerId = userId)
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { businessDataSource.createBusiness(userId, "Name", "USD", TimeZone.UTC, false) } returns business
            coEvery { employeeDataSource.createEmployee(any()) } returns Employee.stub(businessId = business.id)
        }

        whenn()
        fixture.sut(userId, request(), isDemo = false)

        then()
        coVerify(exactly = 0) { fixture.businessLinkDataSource.createLink(any(), any()) }
    }

    @Test
    fun `should let a demo account own only one business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { businessDataSource.countBusinessesOwnedBy(userId) } returns
                UserLimits.DEMO_MAX_BUSINESSES.toLong()
        }

        whenn()
        val result = fixture.sut(userId, request(), isDemo = true)

        then()
        assertTrue(result.exceptionOrNull() is CreateBusiness.Error.OwnedBusinessesLimitReached) { result.toString() }
        coVerify(exactly = 0) { fixture.businessDataSource.createBusiness(any(), any(), any(), any(), any()) }
    }

    @Test
    fun `should reject an invalid name without opening a transaction`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val result = fixture.sut(Uuid.random(), request(name = "A"), isDemo = false)

        then()
        assertTrue(result.exceptionOrNull() is CreateBusiness.Error.BusinessValidationError) { result.toString() }
        coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
    }

    @Test
    fun `should refuse a business whose owner has not accepted every legal document in effect`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        fixture.ownerAcceptedDocuments(userId, accepted = false)

        whenn()
        val result = fixture.sut(userId, request(), isDemo = false)

        then()
        assertTrue(result.exceptionOrNull() is CreateBusiness.Error.LegalDocumentsNotAccepted) { result.toString() }
        coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
    }

    @Test
    fun `should refuse a demo business whose owner has not accepted every legal document in effect`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        fixture.ownerAcceptedDocuments(userId, accepted = false)

        whenn()
        val result = fixture.sut(userId, request(), isDemo = true)

        then()
        assertTrue(result.exceptionOrNull() is CreateBusiness.Error.LegalDocumentsNotAccepted) { result.toString() }
        coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
    }

    @Test
    fun `should read the owner's profile and acceptance in one call to the user service`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        fixture.creates(userId, Business.stub(ownerId = userId))

        whenn()
        val result = fixture.sut(userId, request(), isDemo = false)

        then()
        assertTrue(result.isSuccess) { result.toString() }
        coVerify(exactly = 1) { fixture.userClient.getFounder(userId) }
        confirmVerified(fixture.userClient)
    }

    @Test
    fun `should fail without creating a business when the user service cannot be reached`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        coEvery { fixture.userClient.getFounder(userId) } returns Result.failure(IllegalStateException("down"))

        whenn()
        val result = fixture.sut(userId, request(), isDemo = false)

        then()
        assertTrue(result.exceptionOrNull() is IllegalStateException) { result.toString() }
        coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
    }
}

private fun request(
    name: String = "Name",
    currencyCode: String = "USD",
): BusinessCreateRequest {
    return BusinessCreateRequest(name, currencyCode, TimeZone.UTC)
}
