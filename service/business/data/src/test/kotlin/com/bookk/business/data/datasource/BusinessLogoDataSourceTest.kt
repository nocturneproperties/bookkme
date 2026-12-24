package com.bookk.business.data.datasource

import com.bookk.business.data.orm.table.BusinessDashboardTable
import com.bookk.business.data.orm.table.BusinessDayOffTable
import com.bookk.business.data.orm.table.BusinessExtraWorkDayTable
import com.bookk.business.data.orm.table.BusinessLogoTable
import com.bookk.business.data.orm.table.BusinessTable
import com.bookk.business.data.orm.table.BusinessWorkingHoursTable
import com.bookk.business.data.orm.table.EmployeeTable
import com.bookk.business.domain.api.business.entity.Business
import com.bookk.business.domain.api.business.entity.BusinessLogo
import com.bookk.business.domain.api.business.entity.LogoFormat
import com.bookk.business.domain.api.business.entity.LogoImage
import com.bookk.core.data.test.createTestDatabase
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import kotlinx.datetime.TimeZone
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.suspendTransaction
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import kotlin.uuid.Uuid

internal class BusinessLogoDataSourceTest {

    private class SutFixture {
        val db = createTestDatabase(
            BusinessTable,
            BusinessDashboardTable,
            BusinessWorkingHoursTable,
            BusinessDayOffTable,
            BusinessExtraWorkDayTable,
            BusinessLogoTable,
            EmployeeTable,
        )
        val sut = BusinessDataSourceImpl()

        suspend fun business(): Business {
            return suspendTransaction { sut.createBusiness(Uuid.random(), "Salon", "EUR", TimeZone.UTC) }
        }
    }

    @Test
    fun `should give a business no logo until one is set`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val business = fixture.business()

        then()
        assertNull(business.logo)
        assertNull(suspendTransaction { fixture.sut.getBusinessById(business.id) }?.logo)
        assertNull(suspendTransaction { fixture.sut.getLogo(business.id) })
    }

    @Test
    fun `should store the logo and give its location in every business read`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val business = fixture.business()
        val logo = LogoImage(LogoFormat.JPEG, byteArrayOf(1, 2, 3, 4))

        whenn()
        suspendTransaction { fixture.sut.setLogo(business.id, logo) }

        then()
        val stored = suspendTransaction { fixture.sut.getLogo(business.id) }
        assertEquals(LogoFormat.JPEG, stored?.format)
        assertArrayEquals(logo.bytes, stored?.bytes)
        val expected = BusinessLogo.of(business.id, logo.version())
        assertEquals(expected, suspendTransaction { fixture.sut.getBusinessById(business.id) }?.logo)
        assertEquals(expected, suspendTransaction { fixture.sut.getBusinessesByIds(listOf(business.id)) }[0].logo)
        assertEquals(
            expected,
            suspendTransaction { fixture.sut.getUserBusinesses(business.ownerId) }.businesses.single().logo,
        )
    }

    @Test
    fun `should replace the logo with a new version`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val business = fixture.business()
        val first = LogoImage(LogoFormat.PNG, byteArrayOf(1))
        val second = LogoImage(LogoFormat.JPEG, byteArrayOf(2))
        suspendTransaction { fixture.sut.setLogo(business.id, first) }

        whenn()
        suspendTransaction { fixture.sut.setLogo(business.id, second) }

        then()
        assertArrayEquals(second.bytes, suspendTransaction { fixture.sut.getLogo(business.id) }?.bytes)
        assertEquals(second.version(), suspendTransaction { fixture.sut.getBusinessById(business.id) }?.logo?.version)
        assertEquals(1, suspendTransaction { BusinessLogoTable.selectAll().count() })
    }

    @Test
    fun `should remove the logo`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val business = fixture.business()
        suspendTransaction { fixture.sut.setLogo(business.id, LogoImage.stub()) }

        whenn()
        suspendTransaction { fixture.sut.deleteLogo(business.id) }

        then()
        assertNull(suspendTransaction { fixture.sut.getLogo(business.id) })
        assertNull(suspendTransaction { fixture.sut.getBusinessById(business.id) }?.logo)
    }

    @Test
    fun `should remove nothing when the business has no logo`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val business = fixture.business()

        whenn()
        suspendTransaction { fixture.sut.deleteLogo(business.id) }

        then()
        assertNull(suspendTransaction { fixture.sut.getBusinessById(business.id) }?.logo)
    }

    @Test
    fun `should keep the logo of every other business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val salon = fixture.business()
        val other = fixture.business()
        val otherLogo = LogoImage(LogoFormat.PNG, byteArrayOf(9))
        suspendTransaction {
            fixture.sut.setLogo(salon.id, LogoImage.stub())
            fixture.sut.setLogo(other.id, otherLogo)
        }

        whenn()
        suspendTransaction { fixture.sut.deleteLogo(salon.id) }

        then()
        assertArrayEquals(otherLogo.bytes, suspendTransaction { fixture.sut.getLogo(other.id) }?.bytes)
    }

    @Test
    fun `should delete the logo with its business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val business = fixture.business()
        suspendTransaction { fixture.sut.setLogo(business.id, LogoImage.stub()) }

        whenn()
        suspendTransaction { fixture.sut.deleteBusinesses(listOf(business.id)) }

        then()
        assertEquals(0, suspendTransaction { BusinessLogoTable.selectAll().count() })
    }
}
