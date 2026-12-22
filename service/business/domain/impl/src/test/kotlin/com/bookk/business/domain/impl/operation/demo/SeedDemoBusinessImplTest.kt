package com.bookk.business.domain.impl.operation.demo

import com.bookk.business.domain.api.business.entity.Business
import com.bookk.business.domain.api.business.entity.BusinessDemo
import com.bookk.business.domain.api.client.entity.Client
import com.bookk.business.domain.api.employee.entity.Employee
import com.bookk.business.domain.api.employee.entity.EmployeeUpdateModel
import com.bookk.business.domain.api.service.entity.Service
import com.bookk.business.domain.api.service.entity.ServiceGroup
import com.bookk.business.domain.api.user.entity.UserLimits
import com.bookk.business.domain.datasource.BusinessDataSource
import com.bookk.business.domain.datasource.BusinessLinkDataSource
import com.bookk.business.domain.datasource.ClientDataSource
import com.bookk.business.domain.datasource.EmployeeDataSource
import com.bookk.business.domain.datasource.ServiceDataSource
import com.bookk.business.domain.datasource.UserLimitsDataSource
import com.bookk.business.domain.impl.operation.business.BusinessFounder
import com.bookk.core.data.eventstreaming.StandardEventProducer
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.mockTransaction
import com.bookk.core.domain.entity.DemoBusinessKind
import com.bookk.core.domain.entity.Language
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.server.business.client.api.event.BusinessEvent
import com.bookk.server.user.client.UserClient
import com.bookk.server.user.client.api.UserSnapshot
import com.bookk.user.domain.api.operation.GetUserById
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.mockk
import io.mockk.slot
import kotlinx.datetime.TimeZone
import library.email.PlaceholderEmail
import org.joda.money.Money
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.uuid.Uuid

internal class SeedDemoBusinessImplTest {

    private class SutFixture {
        val userClient = mockk<UserClient>()
        val userLimitsDataSource = mockk<UserLimitsDataSource>()
        val businessDataSource = mockk<BusinessDataSource>()
        val employeeDataSource = mockk<EmployeeDataSource>()
        val businessLinkDataSource = mockk<BusinessLinkDataSource>(relaxUnitFun = true)
        val serviceDataSource = mockk<ServiceDataSource>()
        val clientDataSource = mockk<ClientDataSource>()
        val eventProducer = mockk<StandardEventProducer>()
        val transactionManager = mockk<TransactionManager>()
        val sut = SeedDemoBusinessImpl(
            userClient,
            userLimitsDataSource,
            businessDataSource,
            BusinessFounder(businessDataSource, employeeDataSource, businessLinkDataSource),
            serviceDataSource,
            employeeDataSource,
            clientDataSource,
            eventProducer,
            transactionManager,
        )
        val owner = UserSnapshot.stub(name = "Demo", lastName = "", email = PlaceholderEmail.forDemoUser(Uuid.random()))
        val business = Business.stub(ownerId = owner.id, demo = true)
        val createdServices = mutableListOf<Service>()
        val updatedEmployee = slot<EmployeeUpdateModel>()
        val createdClients = slot<List<Client.Detached>>()
        val sentInTransaction = mutableListOf<Boolean>()
        val sent = slot<BusinessEvent.DemoBusinessSeeded>()

        init {
            transactionManager.mockTransaction()
            coEvery { userClient.getUserById(owner.id) } returns Result.success(owner)
            coEvery { userLimitsDataSource.lockForUser(owner.id) } returns UserLimits.stub(owner.id)
            coEvery { businessDataSource.countBusinessesOwnedBy(owner.id) } returns 0
            coEvery { businessDataSource.createBusiness(owner.id, any(), any(), any(), true, any()) } returns business
            coEvery { businessDataSource.setMissingDemoDetails(owner.id, any()) } returns Unit
            coEvery { employeeDataSource.createEmployee(any()) } answers { firstArg() }
            coEvery { businessLinkDataSource.getLinkByNameForUpdate(any()) } returns null
            coEvery { serviceDataSource.createServiceGroup(any()) } answers { firstArg() }
            coEvery { serviceDataSource.createService(any()) } answers
                { firstArg<Service>().also(createdServices::add) }
            coEvery { employeeDataSource.updateEmployee(capture(updatedEmployee)) } answers { Employee.stub() }
            coEvery { clientDataSource.createDetachedClients(business.id, capture(createdClients)) } answers {
                secondArg<List<Client.Detached>>()
            }
            coEvery { eventProducer.send(capture(sent), any()) } coAnswers {
                sentInTransaction += transactionManager.isInTransaction()
            }
        }
    }

    @Test
    fun `should found a demo business with the sample name for the owner in the given time zone`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val result = fixture.sut(
            fixture.owner.id,
            "Europe/Warsaw",
            Language.EN,
            BusinessDemo.stub(kind = DemoBusinessKind.GENERAL),
        )

        then()
        assertTrue(result.isSuccess) { result.toString() }
        coVerify(exactly = 1) {
            fixture.businessDataSource.createBusiness(
                fixture.owner.id,
                "Sample Studio",
                "EUR",
                TimeZone.of("Europe/Warsaw"),
                true,
                any(),
            )
        }
        coVerify(exactly = 1) { fixture.businessLinkDataSource.createLink(fixture.business.id, any()) }
    }

    @Test
    fun `should store when the demo started and ends and its kind on the business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val demo = BusinessDemo.stub(kind = DemoBusinessKind.FITNESS)

        whenn()
        fixture.sut(fixture.owner.id, "UTC", Language.EN, demo)

        then()
        coVerify(exactly = 1) { fixture.businessDataSource.createBusiness(any(), any(), any(), any(), true, demo) }
        coVerify(exactly = 0) { fixture.businessDataSource.setMissingDemoDetails(any(), any()) }
    }

    @Test
    fun `should complete the demo details of a business the owner created before the seed arrived`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val demo = BusinessDemo.stub(kind = DemoBusinessKind.FITNESS)
        coEvery { fixture.businessDataSource.countBusinessesOwnedBy(fixture.owner.id) } returns 1

        whenn()
        val result = fixture.sut(fixture.owner.id, "UTC", Language.EN, demo)

        then()
        assertTrue(result.isSuccess) { result.toString() }
        coVerify(exactly = 1) { fixture.businessDataSource.setMissingDemoDetails(fixture.owner.id, demo) }
    }

    @Test
    fun `should create the sample services and let the owner provide all of them`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        fixture.sut(fixture.owner.id, "UTC", Language.EN, BusinessDemo.stub(kind = DemoBusinessKind.BEAUTY))

        then()
        val sample = DemoBusinessSample.of(DemoBusinessKind.BEAUTY, Language.EN)
        assertEquals(sample.groups.sumOf { it.services.size }, fixture.createdServices.size)
        coVerify(exactly = sample.groups.size) {
            fixture.serviceDataSource.createServiceGroup(any<ServiceGroup>())
        }
        assertEquals(fixture.createdServices, fixture.updatedEmployee.captured.services)
        assertEquals(fixture.business.schedule, fixture.updatedEmployee.captured.schedule)
    }

    @Test
    fun `should price the sample services in the currency of the device language`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        fixture.sut(fixture.owner.id, "UTC", Language.PL, BusinessDemo.stub(kind = DemoBusinessKind.BEAUTY))

        then()
        assertEquals(Money.parse("PLN 120.00"), fixture.createdServices.first().price)
        coVerify(exactly = 1) { fixture.businessDataSource.createBusiness(any(), any(), "PLN", any(), true, any()) }
    }

    @Test
    fun `should name the business, groups and services in Ukrainian for a Ukrainian device`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val groups = mutableListOf<ServiceGroup>()
        coEvery { fixture.serviceDataSource.createServiceGroup(capture(groups)) } answers { firstArg() }

        whenn()
        fixture.sut(fixture.owner.id, "UTC", Language.UK, BusinessDemo.stub(kind = DemoBusinessKind.BEAUTY))

        then()
        coVerify(exactly = 1) {
            fixture.businessDataSource.createBusiness(any(), "Зразкова студія краси", "UAH", any(), true, any())
        }
        assertEquals(listOf("Волосся", "Нігті"), groups.map { it.name })
        assertEquals("Стрижка", fixture.createdServices.first().name)
        assertEquals(Money.parse("UAH 1200.00"), fixture.createdServices.first().price)
    }

    @Test
    fun `should name the business, groups and services in Polish for a Polish device`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val groups = mutableListOf<ServiceGroup>()
        coEvery { fixture.serviceDataSource.createServiceGroup(capture(groups)) } answers { firstArg() }

        whenn()
        fixture.sut(fixture.owner.id, "UTC", Language.PL, BusinessDemo.stub(kind = DemoBusinessKind.BEAUTY))

        then()
        coVerify(exactly = 1) {
            fixture.businessDataSource.createBusiness(any(), "Przykładowe Studio Urody", "PLN", any(), true, any())
        }
        assertEquals(listOf("Włosy", "Paznokcie"), groups.map { it.name })
        assertEquals("Strzyżenie", fixture.createdServices.first().name)
    }

    @Test
    fun `should seed the services of the business kind the device chose`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val groups = mutableListOf<ServiceGroup>()
        coEvery { fixture.serviceDataSource.createServiceGroup(capture(groups)) } answers { firstArg() }

        whenn()
        fixture.sut(fixture.owner.id, "UTC", Language.EN, BusinessDemo.stub(kind = DemoBusinessKind.FITNESS))

        then()
        coVerify(exactly = 1) {
            fixture.businessDataSource.createBusiness(any(), "Sample Fitness Studio", "EUR", any(), true, any())
        }
        assertEquals(listOf("Training", "Wellness"), groups.map { it.name })
        assertEquals(
            listOf("Personal training", "Stretching", "Yoga", "Massage"),
            fixture.createdServices.map {
                it.name
            },
        )
    }

    @Test
    fun `should add clients with local names for the device language`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        fixture.sut(fixture.owner.id, "UTC", Language.UK, BusinessDemo.stub(kind = DemoBusinessKind.BEAUTY))

        then()
        val first = fixture.createdClients.captured.first()
        assertEquals("Олена", first.name)
        assertEquals("Коваленко", first.lastName)
        assertEquals("olena.kovalenko@example.com", first.email)
    }

    @Test
    fun `should add the fictional sample clients with example dot com emails`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        fixture.sut(fixture.owner.id, "UTC", Language.EN, BusinessDemo.stub(kind = DemoBusinessKind.BEAUTY))

        then()
        val clients = fixture.createdClients.captured
        assertEquals(10, clients.size)
        assertTrue(clients.all { it.email?.endsWith("@example.com") == true }) { clients.toString() }
    }

    @Test
    fun `should announce the seeded business with its ids inside the transaction`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        fixture.sut(fixture.owner.id, "UTC", Language.EN, BusinessDemo.stub(kind = DemoBusinessKind.BEAUTY))

        then()
        val event = fixture.sent.captured
        assertEquals(fixture.business.id, event.businessId)
        assertEquals(fixture.owner.id, event.ownerUserId)
        assertEquals(fixture.updatedEmployee.captured.id, event.employeeId)
        assertEquals(fixture.createdServices.map { it.id }, event.serviceIds)
        assertEquals(fixture.createdClients.captured.map { it.id }, event.clientIds)
        assertEquals(listOf(true), fixture.sentInTransaction)
    }

    @Test
    fun `should lock the owner's limits before reading what they own`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        fixture.sut(fixture.owner.id, "UTC", Language.EN, BusinessDemo.stub(kind = DemoBusinessKind.BEAUTY))

        then()
        coVerifyOrder {
            fixture.userLimitsDataSource.lockForUser(fixture.owner.id)
            fixture.businessDataSource.countBusinessesOwnedBy(fixture.owner.id)
        }
    }

    @Test
    fun `should seed nothing again when the owner already owns a business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        coEvery { fixture.businessDataSource.countBusinessesOwnedBy(fixture.owner.id) } returns 1

        whenn()
        val result = fixture.sut(
            fixture.owner.id,
            "UTC",
            Language.EN,
            BusinessDemo.stub(kind = DemoBusinessKind.BEAUTY),
        )

        then()
        assertTrue(result.isSuccess) { result.toString() }
        coVerify(exactly = 0) { fixture.businessDataSource.createBusiness(any(), any(), any(), any(), any(), any()) }
        coVerify(exactly = 0) { fixture.eventProducer.send(any<BusinessEvent.DemoBusinessSeeded>(), any()) }
    }

    @Test
    fun `should found a business without services or clients for the empty kind`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val result = fixture.sut(
            fixture.owner.id,
            "Europe/Kyiv",
            Language.UK,
            BusinessDemo.stub(kind = DemoBusinessKind.EMPTY),
        )

        then()
        assertTrue(result.isSuccess) { result.toString() }
        coVerify(exactly = 1) {
            fixture.businessDataSource.createBusiness(
                fixture.owner.id,
                "Мій бізнес",
                "UAH",
                TimeZone.of("Europe/Kyiv"),
                true,
                any(),
            )
        }
        coVerify(exactly = 1) { fixture.businessLinkDataSource.createLink(fixture.business.id, any()) }
        coVerify(exactly = 0) { fixture.serviceDataSource.createServiceGroup(any()) }
        coVerify(exactly = 0) { fixture.serviceDataSource.createService(any()) }
        assertTrue(fixture.createdClients.captured.isEmpty())
    }

    @Test
    fun `should announce the empty business so appointments are turned on for it`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        fixture.sut(fixture.owner.id, "UTC", Language.EN, BusinessDemo.stub(kind = DemoBusinessKind.EMPTY))

        then()
        val event = fixture.sent.captured
        assertEquals(fixture.business.id, event.businessId)
        assertTrue(event.serviceIds.isEmpty())
        assertTrue(event.clientIds.isEmpty())
    }

    @Test
    fun `should fall back to UTC for a time zone it does not know`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        fixture.sut(fixture.owner.id, "Mars/Olympus", Language.EN, BusinessDemo.stub(kind = DemoBusinessKind.BEAUTY))

        then()
        coVerify(exactly = 1) {
            fixture.businessDataSource.createBusiness(any(), any(), any(), TimeZone.UTC, true, any())
        }
    }

    @Test
    fun `should seed nothing for a demo user deleted in the meantime`() = runUnitTest {
        given()
        val fixture = SutFixture()
        coEvery { fixture.userClient.getUserById(fixture.owner.id) } returns
            Result.failure(GetUserById.Error.UserNotFound())

        whenn()
        val result = fixture.sut(
            fixture.owner.id,
            "UTC",
            Language.EN,
            BusinessDemo.stub(kind = DemoBusinessKind.BEAUTY),
        )

        then()
        assertTrue(result.isSuccess) { result.toString() }
        coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
    }

    @Test
    fun `should fail so the event is retried when the user service can't be reached`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val error = RuntimeException("user service down")
        coEvery { fixture.userClient.getUserById(fixture.owner.id) } returns Result.failure(error)

        whenn()
        val result = fixture.sut(
            fixture.owner.id,
            "UTC",
            Language.EN,
            BusinessDemo.stub(kind = DemoBusinessKind.BEAUTY),
        )

        then()
        assertSame(error, result.exceptionOrNull())
    }

    @Test
    fun `should seed a regular business when the account was upgraded before the seed arrived`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val upgraded = UserSnapshot.stub(id = fixture.owner.id, email = "ann@example.com")
        coEvery { fixture.userClient.getUserById(fixture.owner.id) } returns Result.success(upgraded)
        coEvery { fixture.businessDataSource.createBusiness(upgraded.id, any(), any(), any(), false, null) } returns
            fixture.business.copy(demo = false)

        whenn()
        val result = fixture.sut(
            fixture.owner.id,
            "UTC",
            Language.EN,
            BusinessDemo.stub(kind = DemoBusinessKind.BEAUTY),
        )

        then()
        assertTrue(result.isSuccess) { result.toString() }
        coVerify(exactly = 1) { fixture.businessDataSource.createBusiness(any(), any(), any(), any(), false, null) }
        coVerify(exactly = 0) { fixture.businessLinkDataSource.createLink(any(), any()) }
    }
}
