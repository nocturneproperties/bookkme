package com.bookk.notifications.data.datasource

import com.bookk.core.data.test.createTestDatabase
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.notifications.data.orm.table.DeletedDeviceTable
import org.jetbrains.exposed.v1.jdbc.transactions.suspendTransaction
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class DeletedDeviceDataSourceImplTest {

    private class SutFixture {
        val db = createTestDatabase(DeletedDeviceTable)
        val sut = DeletedDeviceDataSourceImpl()
        val authId = Uuid.random()
        val deviceUuid = Uuid.random()

        suspend fun isDeletedSince(since: Instant): Boolean {
            return suspendTransaction { sut.isDeletedSinceForShare(authId, deviceUuid, since) }
        }
    }

    @Test
    fun `should report a device deleted at or after the given time`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        suspendTransaction { fixture.sut.markDeleted(fixture.authId, fixture.deviceUuid, DELETED_AT) }

        then()
        assertTrue(fixture.isDeletedSince(DELETED_AT - 1.minutes))
        assertTrue(fixture.isDeletedSince(DELETED_AT))
        assertFalse(fixture.isDeletedSince(DELETED_AT + 1.minutes))
    }

    @Test
    fun `should not report the same device of another account`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        suspendTransaction { fixture.sut.markDeleted(Uuid.random(), fixture.deviceUuid, DELETED_AT) }

        then()
        assertFalse(fixture.isDeletedSince(DELETED_AT - 1.minutes))
    }

    @Test
    fun `should keep the latest deletion when they arrive out of order`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val deletions = listOf(DELETED_AT - 5.minutes, DELETED_AT, DELETED_AT - 3.minutes)

        whenn()
        deletions.forEach { deletedAt ->
            suspendTransaction { fixture.sut.markDeleted(fixture.authId, fixture.deviceUuid, deletedAt) }
        }

        then()
        assertTrue(fixture.isDeletedSince(DELETED_AT))
    }

    @Test
    fun `should forget only the deletions before the cutoff`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val older = Uuid.random()
        suspendTransaction {
            fixture.sut.markDeleted(fixture.authId, older, DELETED_AT - 1.minutes)
            fixture.sut.markDeleted(fixture.authId, fixture.deviceUuid, DELETED_AT)
        }

        whenn()
        suspendTransaction { fixture.sut.deleteMarkedBefore(DELETED_AT) }

        then()
        val remembered = suspendTransaction {
            listOf(older, fixture.deviceUuid).filter {
                fixture.sut.isDeletedSinceForShare(fixture.authId, it, Instant.fromEpochSeconds(0))
            }
        }
        assertEquals(listOf(fixture.deviceUuid), remembered)
    }

    companion object {
        private val DELETED_AT = Instant.fromEpochSeconds(10_000)
    }
}
