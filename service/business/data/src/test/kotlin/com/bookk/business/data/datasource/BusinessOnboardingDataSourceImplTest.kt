package com.bookk.business.data.datasource

import com.bookk.business.data.orm.table.BusinessLinkTable
import com.bookk.business.data.orm.table.BusinessTable
import com.bookk.business.data.orm.table.ServiceGroupTable
import com.bookk.business.data.orm.table.ServiceTable
import com.bookk.business.domain.api.business.entity.BusinessOnboardingCounts
import com.bookk.core.data.test.createTestDatabase
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.insertAndGetId
import org.jetbrains.exposed.v1.jdbc.transactions.suspendTransaction
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class BusinessOnboardingDataSourceImplTest {

    private class SutFixture {
        val db = createTestDatabase(BusinessTable, ServiceGroupTable, ServiceTable, BusinessLinkTable)
        val sut = BusinessOnboardingDataSourceImpl()

        suspend fun insertBusiness(demo: Boolean = false, scheduleSet: Boolean = false): Uuid = suspendTransaction {
            BusinessTable.insertAndGetId {
                it[userId] = Uuid.random()
                it[name] = "Business"
                it[description] = ""
                it[address] = ""
                it[currency] = "USD"
                it[timezone] = "UTC"
                it[BusinessTable.demo] = demo
                it[BusinessTable.scheduleSet] = scheduleSet
            }.value
        }

        suspend fun insertService(businessId: Uuid, serviceName: String = "Haircut") {
            suspendTransaction {
                val groupId = ServiceGroupTable.insertAndGetId {
                    it[ServiceGroupTable.businessId] = businessId
                    it[name] = serviceName
                }
                ServiceTable.insert {
                    it[ServiceTable.businessId] = businessId
                    it[ServiceTable.groupId] = groupId
                    it[name] = serviceName
                    it[duration] = 30
                    it[priceCurrency] = "USD"
                    it[priceUnscaled] = 1000
                    it[priceScale] = 2
                }
            }
        }

        suspend fun insertLink(businessId: Uuid, linkName: String, releasedAt: Instant? = null) {
            suspendTransaction {
                BusinessLinkTable.insert {
                    it[BusinessLinkTable.businessId] = businessId
                    it[name] = linkName
                    it[BusinessLinkTable.releasedAt] = releasedAt
                }
            }
        }
    }

    @Test
    fun `should count nothing when there are no businesses`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val counts = suspendTransaction { fixture.sut.countStages() }

        then()
        assertEquals(BusinessOnboardingCounts.stub(), counts)
    }

    @Test
    fun `should count every business that is not a demo as created`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.insertBusiness()
        fixture.insertBusiness()
        fixture.insertBusiness(demo = true)

        whenn()
        val counts = suspendTransaction { fixture.sut.countStages() }

        then()
        assertEquals(2, counts.created)
    }

    @Test
    fun `should count a business with several services once`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val withServices = fixture.insertBusiness()
        fixture.insertService(withServices, "Haircut")
        fixture.insertService(withServices, "Shave")
        fixture.insertBusiness()

        whenn()
        val counts = suspendTransaction { fixture.sut.countStages() }

        then()
        assertEquals(1, counts.withService)
    }

    @Test
    fun `should count businesses whose work hours were saved`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.insertBusiness(scheduleSet = true)
        fixture.insertBusiness(scheduleSet = false)

        whenn()
        val counts = suspendTransaction { fixture.sut.countStages() }

        then()
        assertEquals(1, counts.withWorkHours)
    }

    @Test
    fun `should count only businesses that hold a current link`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val withCurrentLink = fixture.insertBusiness()
        fixture.insertLink(withCurrentLink, "old-name", releasedAt = Instant.fromEpochMilliseconds(0))
        fixture.insertLink(withCurrentLink, "new-name")
        val withReleasedLinkOnly = fixture.insertBusiness()
        fixture.insertLink(withReleasedLinkOnly, "released", releasedAt = Instant.fromEpochMilliseconds(0))

        whenn()
        val counts = suspendTransaction { fixture.sut.countStages() }

        then()
        assertEquals(1, counts.withLink)
    }

    @Test
    fun `should leave a demo business out of every stage`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val demo = fixture.insertBusiness(demo = true, scheduleSet = true)
        fixture.insertService(demo)
        fixture.insertLink(demo, "demo-shop")

        whenn()
        val counts = suspendTransaction { fixture.sut.countStages() }

        then()
        assertEquals(BusinessOnboardingCounts.stub(), counts)
    }
}
