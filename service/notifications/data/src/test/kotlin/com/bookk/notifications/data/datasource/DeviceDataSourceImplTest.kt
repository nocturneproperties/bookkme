package com.bookk.notifications.data.datasource

import com.bookk.core.data.test.createTestDatabase
import com.bookk.core.domain.entity.Error
import com.bookk.core.domain.entity.Language
import com.bookk.core.domain.entity.runSuspendCatching
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.notifications.data.orm.table.DeviceTable
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.suspendTransaction
import org.jetbrains.exposed.v1.jdbc.update
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class DeviceDataSourceImplTest {

    private class SutFixture {
        val db = createTestDatabase(DeviceTable)
        val sut = DeviceDataSourceImpl()

        suspend fun device(authId: Uuid, token: String?, createdAtSecond: Long, userId: Uuid = Uuid.random()): Uuid {
            return suspendTransaction {
                val device = sut.getOrCreate(authId, Uuid.random(), userId, Language.EN, CREATED_AT)
                sut.updateToken(authId, device.deviceUuid, token)
                DeviceTable.update({ DeviceTable.id eq device.id }) {
                    it[createdAt] = Instant.fromEpochSeconds(createdAtSecond)
                }
                device.deviceUuid
            }
        }

        suspend fun language(authId: Uuid, deviceUuid: Uuid): Language? {
            return suspendTransaction {
                DeviceTable.selectAll()
                    .where { (DeviceTable.authId eq authId) and (DeviceTable.deviceUuid eq deviceUuid) }
                    .singleOrNull()
                    ?.get(DeviceTable.language)
            }
        }

        suspend fun deviceUuids(authId: Uuid): Set<Uuid> {
            return suspendTransaction {
                DeviceTable.selectAll().where {
                    DeviceTable.authId eq authId
                }.map { it[DeviceTable.deviceUuid] }.toSet()
            }
        }
    }

    @Test
    fun `should create a device without a push token`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val authId = Uuid.random()
        val deviceUuid = Uuid.random()
        val userId = Uuid.random()

        whenn()
        val created =
            suspendTransaction { fixture.sut.getOrCreate(authId, deviceUuid, userId, Language.EN, CREATED_AT) }

        then()
        assertEquals(listOf(authId, deviceUuid, userId), listOf(created.authId, created.deviceUuid, created.userId))
        assertNull(created.notificationToken)
        assertEquals(Language.EN, created.language)
        assertEquals(listOf(created), suspendTransaction { fixture.sut.getByUserId(userId) })
    }

    @Test
    fun `should retrieve all devices for user`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        suspendTransaction { fixture.sut.getOrCreate(Uuid.random(), Uuid.random(), userId, Language.EN, CREATED_AT) }
        suspendTransaction { fixture.sut.getOrCreate(Uuid.random(), Uuid.random(), userId, Language.UK, CREATED_AT) }

        whenn()
        val devices = suspendTransaction { fixture.sut.getByUserId(userId) }

        then()
        assertEquals(2, devices.size)
        assertTrue(devices.all { it.userId == userId })
    }

    @Test
    fun `should return empty list when no devices for user`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val devices = suspendTransaction { fixture.sut.getByUserId(Uuid.random()) }

        then()
        assertTrue(devices.isEmpty())
    }

    @Test
    fun `should update notification token`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val deviceUuid = Uuid.random()
        val authId = Uuid.random()
        suspendTransaction { fixture.sut.getOrCreate(authId, deviceUuid, Uuid.random(), Language.EN, CREATED_AT) }

        whenn()
        val updated = suspendTransaction { fixture.sut.updateToken(authId, deviceUuid, "fcm-token-123") }

        then()
        assertEquals("fcm-token-123", updated.notificationToken)
    }

    @Test
    fun `should clear notification token`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val deviceUuid = Uuid.random()
        val authId = Uuid.random()
        suspendTransaction { fixture.sut.getOrCreate(authId, deviceUuid, Uuid.random(), Language.EN, CREATED_AT) }
        suspendTransaction { fixture.sut.updateToken(authId, deviceUuid, "fcm-token-123") }

        whenn()
        val updated = suspendTransaction { fixture.sut.updateToken(authId, deviceUuid, null) }

        then()
        assertNull(updated.notificationToken)
    }

    @Test
    fun `should update language for an existing device`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val deviceUuid = Uuid.random()
        val authId = Uuid.random()
        suspendTransaction { fixture.sut.getOrCreate(authId, deviceUuid, Uuid.random(), Language.EN, CREATED_AT) }

        whenn()
        suspendTransaction { fixture.sut.updateLanguage(authId, deviceUuid, Language.UK, LATER) }

        then()
        assertEquals(Language.UK, fixture.language(authId, deviceUuid))
    }

    @Test
    fun `should delete an account's device`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val deviceUuid = Uuid.random()
        val authId = Uuid.random()
        val userId = Uuid.random()
        suspendTransaction { fixture.sut.getOrCreate(authId, deviceUuid, userId, Language.EN, CREATED_AT) }

        whenn()
        suspendTransaction { fixture.sut.deleteUpdatedBy(authId, deviceUuid, LATER) }

        then()
        assertTrue(suspendTransaction { fixture.sut.getByUserId(userId) }.isEmpty())
    }

    @Test
    fun `should preserve the device token language and id when creation is replayed`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val authId = Uuid.random()
        val deviceUuid = Uuid.random()
        val userId = Uuid.random()
        val created =
            suspendTransaction { fixture.sut.getOrCreate(authId, deviceUuid, userId, Language.EN, CREATED_AT) }
        suspendTransaction {
            fixture.sut.updateToken(authId, deviceUuid, "current-token")
            fixture.sut.updateLanguage(authId, deviceUuid, Language.UK, LATER)
        }

        whenn()
        val replayed =
            suspendTransaction { fixture.sut.getOrCreate(authId, deviceUuid, userId, Language.EN, CREATED_AT) }

        then()
        assertEquals(created.id, replayed.id)
        assertEquals("current-token", replayed.notificationToken)
        assertEquals(Language.UK, replayed.language)
        assertEquals(listOf(replayed), suspendTransaction { fixture.sut.getByUserId(userId) })
    }

    @Test
    fun `should keep separate account associations for the same device uuid`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val deviceUuid = Uuid.random()
        val first =
            suspendTransaction {
                fixture.sut.getOrCreate(Uuid.random(), deviceUuid, Uuid.random(), Language.EN, CREATED_AT)
            }

        whenn()
        val second =
            suspendTransaction {
                fixture.sut.getOrCreate(Uuid.random(), deviceUuid, Uuid.random(), Language.UK, CREATED_AT)
            }

        then()
        assertTrue(first.id != second.id)
        assertEquals(listOf(first), suspendTransaction { fixture.sut.getByUserId(first.userId) })
        assertEquals(listOf(second), suspendTransaction { fixture.sut.getByUserId(second.userId) })
    }

    @Test
    fun `should update and delete only the requested account on a shared device`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val deviceUuid = Uuid.random()
        val first =
            suspendTransaction {
                fixture.sut.getOrCreate(Uuid.random(), deviceUuid, Uuid.random(), Language.EN, CREATED_AT)
            }
        val second =
            suspendTransaction {
                fixture.sut.getOrCreate(Uuid.random(), deviceUuid, Uuid.random(), Language.EN, CREATED_AT)
            }

        whenn()
        suspendTransaction {
            fixture.sut.updateToken(first.authId, deviceUuid, "first-token")
            fixture.sut.updateToken(second.authId, deviceUuid, "second-token")
            fixture.sut.updateLanguage(first.authId, deviceUuid, Language.UK, LATER)
        }
        val updatedFirst = suspendTransaction { fixture.sut.getByUserId(first.userId) }.single()
        suspendTransaction { fixture.sut.deleteUpdatedBy(first.authId, deviceUuid, LATER) }
        suspendTransaction { fixture.sut.deleteUpdatedBy(first.authId, deviceUuid, LATER) }

        then()
        assertEquals("first-token", updatedFirst.notificationToken)
        assertEquals(Language.UK, updatedFirst.language)
        assertTrue(suspendTransaction { fixture.sut.getByUserId(first.userId) }.isEmpty())
        assertEquals(
            listOf(second.copy(notificationToken = "second-token")),
            suspendTransaction {
                fixture.sut.getByUserId(second.userId)
            },
        )
    }

    @Test
    fun `should refuse token updates for another account's device`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val owner =
            suspendTransaction {
                fixture.sut.getOrCreate(Uuid.random(), Uuid.random(), Uuid.random(), Language.EN, CREATED_AT)
            }

        whenn()
        val result = runSuspendCatching {
            suspendTransaction { fixture.sut.updateToken(Uuid.random(), owner.deviceUuid, "intruder-token") }
        }

        then()
        assertTrue(result.exceptionOrNull() is Error.NotFound)
        assertEquals(listOf(owner), suspendTransaction { fixture.sut.getByUserId(owner.userId) })
    }

    @Test
    fun `should refuse a replay that changes the user of an existing account device`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val owner =
            suspendTransaction {
                fixture.sut.getOrCreate(Uuid.random(), Uuid.random(), Uuid.random(), Language.EN, CREATED_AT)
            }

        whenn()
        val result = runSuspendCatching {
            suspendTransaction {
                fixture.sut.getOrCreate(owner.authId, owner.deviceUuid, Uuid.random(), Language.UK, CREATED_AT)
            }
        }

        then()
        assertTrue(result.exceptionOrNull() is Error.OperationNotAllowed)
        assertEquals(listOf(owner), suspendTransaction { fixture.sut.getByUserId(owner.userId) })
    }

    @Test
    fun `should return the language of the newest device`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        suspendTransaction {
            val older = fixture.sut.getOrCreate(Uuid.random(), Uuid.random(), userId, Language.EN, CREATED_AT)
            val newer = fixture.sut.getOrCreate(Uuid.random(), Uuid.random(), userId, Language.PL, CREATED_AT)
            DeviceTable.update({ DeviceTable.id eq older.id }) { it[createdAt] = Instant.fromEpochSeconds(1_000) }
            DeviceTable.update({ DeviceTable.id eq newer.id }) { it[createdAt] = Instant.fromEpochSeconds(2_000) }
        }

        whenn()
        val language = suspendTransaction { fixture.sut.getLastUsedLanguage(userId) }

        then()
        assertEquals(Language.PL, language)
    }

    @Test
    fun `should return the language of the device signed in to most recently`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val older = suspendTransaction {
            val older = fixture.sut.getOrCreate(Uuid.random(), Uuid.random(), userId, Language.EN, CREATED_AT)
            val newer = fixture.sut.getOrCreate(Uuid.random(), Uuid.random(), userId, Language.PL, CREATED_AT)
            DeviceTable.update({ DeviceTable.id eq older.id }) { it[createdAt] = Instant.fromEpochSeconds(1_000) }
            DeviceTable.update({ DeviceTable.id eq newer.id }) { it[createdAt] = Instant.fromEpochSeconds(2_000) }
            older
        }
        suspendTransaction { fixture.sut.updateLanguage(older.authId, older.deviceUuid, Language.UK, LATER) }

        whenn()
        val language = suspendTransaction { fixture.sut.getLastUsedLanguage(userId) }

        then()
        assertEquals(Language.UK, language)
    }

    @Test
    fun `should return no language for a user without devices`() = runUnitTest {
        given()
        val fixture = SutFixture()
        suspendTransaction {
            fixture.sut.getOrCreate(Uuid.random(), Uuid.random(), Uuid.random(), Language.PL, CREATED_AT)
        }

        whenn()
        val language = suspendTransaction { fixture.sut.getLastUsedLanguage(Uuid.random()) }

        then()
        assertNull(language)
    }

    @Test
    fun `should clear a token registered before the device signed out`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val device =
            suspendTransaction {
                fixture.sut.getOrCreate(Uuid.random(), Uuid.random(), Uuid.random(), Language.EN, CREATED_AT)
            }
        suspendTransaction { fixture.sut.updateToken(device.authId, device.deviceUuid, "fcm-token") }
        val signedOutAt = Clock.System.now() + 1.minutes

        whenn()
        suspendTransaction { fixture.sut.clearTokenRegisteredBefore(device.authId, device.deviceUuid, signedOutAt) }

        then()
        assertNull(suspendTransaction { fixture.sut.getByUserId(device.userId) }.single().notificationToken)
    }

    @Test
    fun `should keep a token registered again after the device signed out`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val device =
            suspendTransaction {
                fixture.sut.getOrCreate(Uuid.random(), Uuid.random(), Uuid.random(), Language.EN, CREATED_AT)
            }
        val signedOutAt = Clock.System.now() - 1.minutes
        suspendTransaction { fixture.sut.updateToken(device.authId, device.deviceUuid, "fcm-token") }

        whenn()
        suspendTransaction { fixture.sut.clearTokenRegisteredBefore(device.authId, device.deviceUuid, signedOutAt) }

        then()
        assertEquals(
            "fcm-token",
            suspendTransaction {
                fixture.sut.getByUserId(device.userId)
            }.single().notificationToken,
        )
    }

    @Test
    fun `should clear a token stored before registration times were recorded`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val device =
            suspendTransaction {
                fixture.sut.getOrCreate(Uuid.random(), Uuid.random(), Uuid.random(), Language.EN, CREATED_AT)
            }
        suspendTransaction {
            DeviceTable.update(where = { DeviceTable.id eq device.id }) { it[notificationToken] = "legacy-token" }
        }

        whenn()
        suspendTransaction {
            fixture.sut.clearTokenRegisteredBefore(device.authId, device.deviceUuid, Instant.fromEpochMilliseconds(0))
        }

        then()
        assertNull(suspendTransaction { fixture.sut.getByUserId(device.userId) }.single().notificationToken)
    }

    @Test
    fun `should clear only the signed out account's token on a shared device`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val deviceUuid = Uuid.random()
        val first =
            suspendTransaction {
                fixture.sut.getOrCreate(Uuid.random(), deviceUuid, Uuid.random(), Language.EN, CREATED_AT)
            }
        val second =
            suspendTransaction {
                fixture.sut.getOrCreate(Uuid.random(), deviceUuid, Uuid.random(), Language.EN, CREATED_AT)
            }
        suspendTransaction {
            fixture.sut.updateToken(first.authId, deviceUuid, "first-token")
            fixture.sut.updateToken(second.authId, deviceUuid, "second-token")
        }

        whenn()
        suspendTransaction {
            fixture.sut.clearTokenRegisteredBefore(first.authId, deviceUuid, Clock.System.now() + 1.minutes)
        }

        then()
        assertNull(suspendTransaction { fixture.sut.getByUserId(first.userId) }.single().notificationToken)
        assertEquals(
            "second-token",
            suspendTransaction { fixture.sut.getByUserId(second.userId) }.single().notificationToken,
        )
    }

    @Test
    fun `should ignore a sign out of a device it does not know`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val result = runSuspendCatching {
            suspendTransaction {
                fixture.sut.clearTokenRegisteredBefore(Uuid.random(), Uuid.random(), Clock.System.now())
            }
        }

        then()
        assertTrue(result.isSuccess)
    }

    @Test
    fun `should find the account's older devices that hold the same push token and keep them`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val authId = Uuid.random()
        val oldest = fixture.device(authId, token = "shared", createdAtSecond = 1_000)
        val olderDevice = fixture.device(authId, token = "shared", createdAtSecond = 2_000)
        val registering = fixture.device(authId, token = "shared", createdAtSecond = 3_000)

        whenn()
        val older = suspendTransaction { fixture.sut.getOlderDevicesWithSameToken(authId, registering) }

        then()
        assertEquals(setOf(oldest, olderDevice), older.toSet())
        assertEquals(setOf(oldest, olderDevice, registering), fixture.deviceUuids(authId))
    }

    @Test
    fun `should not find a newer device that holds the same push token`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val authId = Uuid.random()
        val registering = fixture.device(authId, token = "shared", createdAtSecond = 1_000)
        val newer = fixture.device(authId, token = "shared", createdAtSecond = 2_000)

        whenn()
        val older = suspendTransaction { fixture.sut.getOlderDevicesWithSameToken(authId, registering) }

        then()
        assertTrue(older.isEmpty())
        assertEquals(setOf(registering, newer), fixture.deviceUuids(authId))
    }

    @Test
    fun `should not find the account's older devices with another push token or none`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val authId = Uuid.random()
        val otherToken = fixture.device(authId, token = "other", createdAtSecond = 1_000)
        val noToken = fixture.device(authId, token = null, createdAtSecond = 1_000)
        val registering = fixture.device(authId, token = "shared", createdAtSecond = 2_000)

        whenn()
        val older = suspendTransaction { fixture.sut.getOlderDevicesWithSameToken(authId, registering) }

        then()
        assertTrue(older.isEmpty())
        assertEquals(setOf(otherToken, noToken, registering), fixture.deviceUuids(authId))
    }

    @Test
    fun `should not find another account's older device that holds the same push token`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val otherAuthId = Uuid.random()
        val otherAccounts = fixture.device(otherAuthId, token = "shared", createdAtSecond = 1_000)
        val authId = Uuid.random()
        val registering = fixture.device(authId, token = "shared", createdAtSecond = 2_000)

        whenn()
        val older = suspendTransaction { fixture.sut.getOlderDevicesWithSameToken(authId, registering) }

        then()
        assertTrue(older.isEmpty())
        assertEquals(setOf(otherAccounts), fixture.deviceUuids(otherAuthId))
    }

    @Test
    fun `should find nothing for a device without a push token`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val authId = Uuid.random()
        val tokenless = fixture.device(authId, token = null, createdAtSecond = 1_000)
        val registering = fixture.device(authId, token = null, createdAtSecond = 2_000)

        whenn()
        val older = suspendTransaction { fixture.sut.getOlderDevicesWithSameToken(authId, registering) }

        then()
        assertTrue(older.isEmpty())
        assertEquals(setOf(tokenless, registering), fixture.deviceUuids(authId))
    }

    @Test
    fun `should find nothing for a device it does not know`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val authId = Uuid.random()
        val existing = fixture.device(authId, token = "shared", createdAtSecond = 1_000)

        whenn()
        val older = suspendTransaction { fixture.sut.getOlderDevicesWithSameToken(authId, Uuid.random()) }

        then()
        assertTrue(older.isEmpty())
        assertEquals(setOf(existing), fixture.deviceUuids(authId))
    }

    @Test
    fun `should keep a newer language when an older change arrives late`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val authId = Uuid.random()
        val deviceUuid = Uuid.random()
        suspendTransaction {
            fixture.sut.getOrCreate(authId, deviceUuid, Uuid.random(), Language.EN, CREATED_AT)
            fixture.sut.updateLanguage(authId, deviceUuid, Language.UK, LATER)
        }

        whenn()
        suspendTransaction { fixture.sut.updateLanguage(authId, deviceUuid, Language.PL, LATER - 1.minutes) }

        then()
        assertEquals(Language.UK, fixture.language(authId, deviceUuid))
    }

    @Test
    fun `should keep the language of a newer change when the creation arrives after it`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val authId = Uuid.random()
        val deviceUuid = Uuid.random()
        val userId = Uuid.random()
        suspendTransaction {
            fixture.sut.getOrCreate(authId, deviceUuid, userId, Language.EN, CREATED_AT)
            fixture.sut.updateLanguage(authId, deviceUuid, Language.UK, LATER)
        }

        whenn()
        suspendTransaction { fixture.sut.getOrCreate(authId, deviceUuid, userId, Language.PL, LATER - 1.minutes) }

        then()
        assertEquals(Language.UK, fixture.language(authId, deviceUuid))
    }

    @Test
    fun `should take the language of a sign-in newer than the stored device`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val authId = Uuid.random()
        val deviceUuid = Uuid.random()
        val userId = Uuid.random()
        suspendTransaction { fixture.sut.getOrCreate(authId, deviceUuid, userId, Language.EN, CREATED_AT) }

        whenn()
        val device = suspendTransaction { fixture.sut.getOrCreate(authId, deviceUuid, userId, Language.UK, LATER) }

        then()
        assertEquals(Language.UK, device.language)
    }

    @Test
    fun `should keep a device that signed in again after the deletion that arrives late`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val authId = Uuid.random()
        val deviceUuid = Uuid.random()
        val userId = Uuid.random()
        suspendTransaction {
            fixture.sut.getOrCreate(authId, deviceUuid, userId, Language.EN, CREATED_AT)
            fixture.sut.getOrCreate(authId, deviceUuid, userId, Language.EN, LATER)
        }

        whenn()
        suspendTransaction { fixture.sut.deleteUpdatedBy(authId, deviceUuid, LATER - 1.minutes) }

        then()
        assertEquals(setOf(deviceUuid), fixture.deviceUuids(authId))
    }

    @Test
    fun `should apply any change to a device stored before events carried a time`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val authId = Uuid.random()
        val deviceUuid = Uuid.random()
        suspendTransaction {
            fixture.sut.getOrCreate(authId, deviceUuid, Uuid.random(), Language.EN, CREATED_AT)
            DeviceTable.update({ DeviceTable.authId eq authId }) { it[sourceUpdatedAt] = null }
        }

        whenn()
        suspendTransaction { fixture.sut.updateLanguage(authId, deviceUuid, Language.UK, CREATED_AT) }

        then()
        assertEquals(Language.UK, fixture.language(authId, deviceUuid))
    }

    companion object {
        private val CREATED_AT = Instant.fromEpochSeconds(1_000)
        private val LATER = CREATED_AT + 10.minutes
    }
}
