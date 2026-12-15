package com.bookk.business.domain.impl.operation.employee

import com.bookk.business.domain.api.business.entity.Business
import com.bookk.business.domain.api.business.entity.BusinessResource
import com.bookk.business.domain.api.employee.entity.Employee
import com.bookk.business.domain.datasource.BusinessDataSource
import com.bookk.business.domain.datasource.BusinessPermissionDataSource
import com.bookk.business.domain.datasource.EmployeeDataSource
import com.bookk.core.data.eventstreaming.EventStreaming
import com.bookk.core.data.eventstreaming.StandardEventProducer
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.mockTransaction
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.server.business.client.api.event.BusinessEvent
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.mockk
import kotlinx.datetime.TimeZone
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class UpdateEmployeeDepartureImplTest {

    private val userId = Uuid.random()
    private val ownerId = Uuid.random()
    private val managerId = Uuid.random()
    private val leavesAt = Instant.parse("2030-01-08T10:00:00Z")
    private val business = Business.stub(name = "Studio", ownerId = ownerId, timeZone = TimeZone.of("Europe/Kyiv"))

    private class SutFixture {
        val employeeDataSource = mockk<EmployeeDataSource>(relaxUnitFun = true)
        val businessDataSource = mockk<BusinessDataSource>()
        val businessPermissionDataSource = mockk<BusinessPermissionDataSource>()
        val transactionManager = mockk<TransactionManager>()
        val eventProducer = mockk<StandardEventProducer>()
        val sent = mutableListOf<EventStreaming.Event<String>>()
        val sentInTransaction = mutableListOf<Boolean>()
        val sut = UpdateEmployeeDepartureImpl(
            employeeDataSource,
            businessDataSource,
            businessPermissionDataSource,
            transactionManager,
            eventProducer,
        )

        init {
            transactionManager.mockTransaction()
            coEvery { eventProducer.send(any(), any()) } coAnswers {
                sent += firstArg<EventStreaming.Event<String>>()
                sentInTransaction += transactionManager.isInTransaction()
            }
        }
    }

    @Test
    fun `should mark the employee as leaving and tell the owner and the appointment managers`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val employee = Employee.stub(businessId = business.id, userId = userId, name = "Olena", lastName = "Koval")
        fixture.stubEmployments(listOf(employee), listOf(business), setOf(managerId, userId))

        whenn()
        val result = fixture.sut(userId, leavesAt)

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) { fixture.employeeDataSource.setLeavesAt(listOf(employee.id), leavesAt) }
        val expected = setOf(ownerId, managerId).map { recipientUserId ->
            BusinessEvent.EmployeeLeaving(
                recipientUserId = recipientUserId,
                employeeUserId = userId,
                employeeId = employee.id,
                employeeName = "Olena Koval",
                businessId = business.id,
                businessName = "Studio",
                leavesAt = leavesAt,
                timeZone = TimeZone.of("Europe/Kyiv"),
                idempotencyKey = "",
            )
        }
        assertEquals(expected.toSet(), fixture.sentWithoutKeys().toSet())
        assertEquals(listOf(true, true), fixture.sentInTransaction)
    }

    @Test
    fun `should leave the employee rows in businesses the user owns alone`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val owned = Business.stub(ownerId = userId)
        val employee = Employee.stub(businessId = owned.id, userId = userId)
        fixture.stubEmployments(listOf(employee), listOf(owned), emptySet())

        whenn()
        val result = fixture.sut(userId, leavesAt)

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 0) { fixture.employeeDataSource.setLeavesAt(any(), any()) }
        assertTrue(fixture.sent.isEmpty())
    }

    @Test
    fun `should do nothing for an employee already leaving on that date`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val employee = Employee.stub(businessId = business.id, userId = userId, leavesAt = leavesAt)
        fixture.stubEmployments(listOf(employee), listOf(business), setOf(managerId))

        whenn()
        val result = fixture.sut(userId, leavesAt)

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 0) { fixture.employeeDataSource.setLeavesAt(any(), any()) }
        assertTrue(fixture.sent.isEmpty())
    }

    @Test
    fun `should tell the business again when the leaving date changes`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val employee = Employee.stub(
            businessId = business.id,
            userId = userId,
            leavesAt = Instant.parse("2030-01-01T00:00:00Z"),
        )
        fixture.stubEmployments(listOf(employee), listOf(business), emptySet())

        whenn()
        val result = fixture.sut(userId, leavesAt)

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) { fixture.employeeDataSource.setLeavesAt(listOf(employee.id), leavesAt) }
        assertEquals(listOf(ownerId), fixture.sent.map { (it as BusinessEvent.EmployeeLeaving).recipientUserId })
    }

    @Test
    fun `should clear the leaving date and tell the business the employee stays`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val employee = Employee.stub(
            businessId = business.id,
            userId = userId,
            name = "Olena",
            lastName = "Koval",
            leavesAt = leavesAt,
        )
        fixture.stubEmployments(listOf(employee), listOf(business), setOf(managerId))

        whenn()
        val result = fixture.sut(userId, null)

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) { fixture.employeeDataSource.setLeavesAt(listOf(employee.id), null) }
        val expected = setOf(ownerId, managerId).map { recipientUserId ->
            BusinessEvent.EmployeeStaying(
                recipientUserId = recipientUserId,
                employeeUserId = userId,
                employeeId = employee.id,
                employeeName = "Olena Koval",
                businessId = business.id,
                businessName = "Studio",
                idempotencyKey = "",
            )
        }
        assertEquals(expected.toSet(), fixture.sentWithoutKeys().toSet())
    }

    @Test
    fun `should tell nobody when a deletion is cancelled for an employee who was never marked`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val employee = Employee.stub(businessId = business.id, userId = userId)
        fixture.stubEmployments(listOf(employee), listOf(business), setOf(managerId))

        whenn()
        val result = fixture.sut(userId, null)

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 0) { fixture.employeeDataSource.setLeavesAt(any(), any()) }
        assertTrue(fixture.sent.isEmpty())
    }

    @Test
    fun `should read nothing else for a user who is nobody's employee`() = runUnitTest {
        given()
        val fixture = SutFixture()
        coEvery { fixture.employeeDataSource.getEmployeesOfUserForUpdate(userId) } returns emptyList()

        whenn()
        val result = fixture.sut(userId, leavesAt)

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 0) { fixture.businessDataSource.getBusinessesByIds(any()) }
        assertTrue(fixture.sent.isEmpty())
    }

    @Test
    fun `should lock the employee rows before reading the businesses and their managers`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val employee = Employee.stub(businessId = business.id, userId = userId)
        fixture.stubEmployments(listOf(employee), listOf(business), emptySet())

        whenn()
        fixture.sut(userId, leavesAt)

        then()
        coVerifyOrder {
            fixture.employeeDataSource.getEmployeesOfUserForUpdate(userId)
            fixture.businessDataSource.getBusinessesByIds(listOf(business.id))
            fixture.businessPermissionDataSource.getUserIdsAllowedToUpdate(any(), BusinessResource.APPOINTMENTS)
            fixture.employeeDataSource.setLeavesAt(any(), any())
        }
    }

    private fun SutFixture.stubEmployments(
        employees: List<Employee>,
        businesses: List<Business>,
        managers: Set<Uuid>,
    ) {
        coEvery { employeeDataSource.getEmployeesOfUserForUpdate(userId) } returns employees
        coEvery { businessDataSource.getBusinessesByIds(any()) } returns businesses
        coEvery { businessPermissionDataSource.getUserIdsAllowedToUpdate(any(), BusinessResource.APPOINTMENTS) } returns
            businesses.associate { it.id to managers }
    }

    private fun SutFixture.sentWithoutKeys(): List<EventStreaming.Event<String>> {
        return sent.map {
            when (it) {
                is BusinessEvent.EmployeeLeaving -> it.copy(idempotencyKey = "")
                is BusinessEvent.EmployeeStaying -> it.copy(idempotencyKey = "")
                else -> it
            }
        }
    }
}
