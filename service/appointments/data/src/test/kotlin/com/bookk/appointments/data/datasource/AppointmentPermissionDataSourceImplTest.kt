package com.bookk.appointments.data.datasource

import com.bookk.appointments.data.orm.table.AppointmentBusinessTable
import com.bookk.appointments.data.orm.table.AppointmentPermissionGrantsTable
import com.bookk.appointments.data.orm.table.DayOffsTable
import com.bookk.appointments.data.orm.table.ExtraWorkDaysTable
import com.bookk.appointments.data.orm.table.WorkingHoursTable
import com.bookk.appointments.domain.api.entity.BusinessSnapshot
import com.bookk.core.data.test.createTestDatabase
import com.bookk.core.domain.entity.runSuspendCatching
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import library.permissions.EmployeeAccessSuspended
import library.permissions.ResourcePermission
import org.jetbrains.exposed.v1.jdbc.transactions.suspendTransaction
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class AppointmentPermissionDataSourceImplTest {

    private class SutFixture {
        val db =
            createTestDatabase(
                AppointmentBusinessTable,
                WorkingHoursTable,
                DayOffsTable,
                ExtraWorkDaysTable,
                AppointmentPermissionGrantsTable,
            )
        val sut = AppointmentPermissionDataSourceImpl()
        val subscriptionSut = AppointmentSubscriptionDataSourceImpl()
        val userId = Uuid.random()
        lateinit var businessId: Uuid

        suspend fun setup() {
            val snapshot = BusinessSnapshot.stub()
            suspendTransaction { subscriptionSut.attachBusiness(snapshot) }
            businessId = snapshot.id
        }

        suspend fun suspendAt(updatedAt: Instant?) = suspendTransaction {
            sut.setPermission(userId, businessId, ResourcePermission.FULL, suspended = true, updatedAt = updatedAt)
        }

        suspend fun grantAt(updatedAt: Instant?) = suspendTransaction {
            sut.setPermission(userId, businessId, ResourcePermission.FULL, suspended = false, updatedAt = updatedAt)
        }

        suspend fun currentPermission(): Result<ResourcePermission> = runSuspendCatching {
            suspendTransaction { sut.getPermission(userId, businessId) }
        }
    }

    @Test
    fun `should return none permission when not set`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()

        whenn()
        val permission = suspendTransaction { fixture.sut.getPermission(Uuid.random(), fixture.businessId) }

        then()
        assertEquals(ResourcePermission.NONE, permission)
    }

    @Test
    fun `should create a permission row when setting permissions for the first time`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val userId = Uuid.random()
        val permission = ResourcePermission(view = true, update = true, delete = false)

        whenn()
        suspendTransaction {
            fixture.sut.setPermission(userId, fixture.businessId, permission, suspended = false, updatedAt = null)
        }
        val stored = suspendTransaction { fixture.sut.getPermission(userId, fixture.businessId) }

        then()
        assertEquals(permission, stored)
    }

    @Test
    fun `should overwrite an existing permission when set again`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val userId = Uuid.random()
        suspendTransaction {
            fixture.sut.setPermission(
                userId,
                fixture.businessId,
                ResourcePermission(view = true, update = false, delete = false),
                suspended = false,
                updatedAt = null,
            )
        }

        whenn()
        suspendTransaction {
            fixture.sut.setPermission(
                userId,
                fixture.businessId,
                ResourcePermission.FULL,
                suspended = false,
                updatedAt = null,
            )
        }
        val stored = suspendTransaction { fixture.sut.getPermission(userId, fixture.businessId) }

        then()
        assertEquals(ResourcePermission.FULL, stored)
    }

    @Test
    fun `should keep a suspension when a grant from before it arrives late`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        fixture.suspendAt(Instant.fromEpochSeconds(20))

        whenn()
        fixture.grantAt(Instant.fromEpochSeconds(10))

        then()
        assertTrue(fixture.currentPermission().exceptionOrNull() is EmployeeAccessSuspended)
    }

    @Test
    fun `should keep a suspension when a grant without a time of change arrives`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        fixture.suspendAt(Instant.fromEpochSeconds(20))

        whenn()
        fixture.grantAt(null)

        then()
        assertTrue(fixture.currentPermission().exceptionOrNull() is EmployeeAccessSuspended)
    }

    @Test
    fun `should apply a change made after the stored one`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        fixture.suspendAt(Instant.fromEpochSeconds(20))

        whenn()
        fixture.grantAt(Instant.fromEpochSeconds(30))

        then()
        assertEquals(ResourcePermission.FULL, fixture.currentPermission().getOrThrow())
    }

    @Test
    fun `should apply a change with a time over a stored one without`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        fixture.suspendAt(null)

        whenn()
        fixture.grantAt(Instant.fromEpochSeconds(10))

        then()
        assertEquals(ResourcePermission.FULL, fixture.currentPermission().getOrThrow())
    }

    @Test
    fun `should delete permissions for a user across businesses`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val userId = Uuid.random()
        suspendTransaction {
            fixture.sut.setPermission(
                userId,
                fixture.businessId,
                ResourcePermission.FULL,
                suspended = false,
                updatedAt = null,
            )
        }

        whenn()
        suspendTransaction { fixture.sut.deleteForUser(userId) }
        val permission = suspendTransaction { fixture.sut.getPermission(userId, fixture.businessId) }

        then()
        assertEquals(ResourcePermission.NONE, permission)
    }

    @Test
    fun `should not fail deleting permissions for a user with none`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()

        whenn()
        val result = runCatching { suspendTransaction { fixture.sut.deleteForUser(Uuid.random()) } }

        then()
        assertTrue(result.isSuccess)
    }

    @Test
    fun `should reject a permission check while the employee is suspended`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val userId = Uuid.random()
        suspendTransaction {
            fixture.sut.setPermission(
                userId,
                fixture.businessId,
                ResourcePermission.NONE,
                suspended = true,
                updatedAt = null,
            )
        }

        whenn()
        val result = runCatching { suspendTransaction { fixture.sut.getPermission(userId, fixture.businessId) } }

        then()
        assertTrue(result.exceptionOrNull() is EmployeeAccessSuspended)
    }

    @Test
    fun `should grant the stored permission again once the employee is reinstated`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val userId = Uuid.random()
        suspendTransaction {
            fixture.sut.setPermission(
                userId,
                fixture.businessId,
                ResourcePermission.NONE,
                suspended = true,
                updatedAt = null,
            )
        }

        whenn()
        suspendTransaction {
            fixture.sut.setPermission(
                userId,
                fixture.businessId,
                ResourcePermission.FULL,
                suspended = false,
                updatedAt = null,
            )
        }
        val stored = suspendTransaction { fixture.sut.getPermission(userId, fixture.businessId) }

        then()
        assertEquals(ResourcePermission.FULL, stored)
    }

    @Test
    fun `should report a user with a grant in the business as a member, even with no permissions`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val userId = Uuid.random()
        suspendTransaction {
            fixture.sut.setPermission(
                userId,
                fixture.businessId,
                ResourcePermission.NONE,
                suspended = false,
                updatedAt = null,
            )
        }

        whenn()
        val isMember = suspendTransaction { fixture.sut.isMember(userId, fixture.businessId) }

        then()
        assertTrue(isMember)
    }

    @Test
    fun `should not report a user without a grant in the business as a member`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val userId = Uuid.random()
        val otherBusiness = BusinessSnapshot.stub()
        suspendTransaction {
            fixture.subscriptionSut.attachBusiness(otherBusiness)
            fixture.sut.setPermission(
                userId,
                otherBusiness.id,
                ResourcePermission.NONE,
                suspended = false,
                updatedAt = null,
            )
        }

        whenn()
        val isMember = suspendTransaction { fixture.sut.isMember(userId, fixture.businessId) }

        then()
        assertFalse(isMember)
    }

    @Test
    fun `should throw access suspended when checking the membership of a suspended employee`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val userId = Uuid.random()
        suspendTransaction {
            fixture.sut.setPermission(
                userId,
                fixture.businessId,
                ResourcePermission.NONE,
                suspended = true,
                updatedAt = null,
            )
        }

        whenn()
        val result = runCatching { suspendTransaction { fixture.sut.isMember(userId, fixture.businessId) } }

        then()
        assertTrue(result.exceptionOrNull() is EmployeeAccessSuspended)
    }

    @Test
    fun `should give the users allowed to update appointments in each asked business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val other = BusinessSnapshot.stub()
        val notAsked = BusinessSnapshot.stub()
        suspendTransaction {
            fixture.subscriptionSut.attachBusiness(other)
            fixture.subscriptionSut.attachBusiness(notAsked)
        }
        val updater = Uuid.random()
        val otherUpdater = Uuid.random()
        val viewer = Uuid.random()
        val suspendedUpdater = Uuid.random()
        val canUpdate = ResourcePermission(view = true, update = true, delete = false)
        suspendTransaction {
            fixture.sut.setPermission(updater, fixture.businessId, canUpdate, suspended = false, updatedAt = null)
            fixture.sut.setPermission(otherUpdater, other.id, canUpdate, suspended = false, updatedAt = null)
            fixture.sut.setPermission(Uuid.random(), notAsked.id, canUpdate, suspended = false, updatedAt = null)
            fixture.sut.setPermission(
                viewer,
                fixture.businessId,
                ResourcePermission(view = true, update = false, delete = true),
                suspended = false,
                updatedAt = null,
            )
            fixture.sut.setPermission(
                suspendedUpdater,
                fixture.businessId,
                canUpdate,
                suspended = true,
                updatedAt = null,
            )
        }

        whenn()
        val found = suspendTransaction { fixture.sut.getUserIdsAllowedToUpdate(listOf(fixture.businessId, other.id)) }

        then()
        assertEquals(mapOf(fixture.businessId to setOf(updater), other.id to setOf(otherUpdater)), found)
    }

    @Test
    fun `should give nobody allowed to update when no business is asked`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val canUpdate = ResourcePermission(view = true, update = true, delete = true)
        suspendTransaction { fixture.sut.setPermission(Uuid.random(), fixture.businessId, canUpdate, false, null) }

        whenn()
        val found = suspendTransaction { fixture.sut.getUserIdsAllowedToUpdate(emptyList()) }

        then()
        assertEquals(emptyMap<Uuid, Set<Uuid>>(), found)
    }
}
