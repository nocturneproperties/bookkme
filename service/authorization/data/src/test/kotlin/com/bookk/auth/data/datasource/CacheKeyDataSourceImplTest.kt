package com.bookk.auth.data.datasource

import com.bookk.auth.data.orm.table.AuthDeviceTable
import com.bookk.auth.data.orm.table.AuthenticationTable
import com.bookk.auth.data.orm.table.DeviceCacheKeyTable
import com.bookk.auth.domain.api.authentication.entity.Authentication
import com.bookk.auth.domain.api.cachekey.entity.CacheKey
import com.bookk.core.data.test.createTestDatabase
import com.bookk.core.domain.entity.Language
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import library.encryption.test.MaskingKeyWrapper
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.suspendTransaction
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.uuid.Uuid

internal class CacheKeyDataSourceImplTest {

    private class SutFixture {
        val db = createTestDatabase(AuthenticationTable, AuthDeviceTable, DeviceCacheKeyTable)
        val keyWrapper = MaskingKeyWrapper(masterKeyVersion = 3)
        val sut = CacheKeyDataSourceImpl(keyWrapper)
        val accounts = AccountDataSourceImpl()
        val devices = DeviceDataSourceImpl()

        suspend fun insertAccount(): Authentication = suspendTransaction {
            accounts.createAuthorization(Authentication.stub())
        }

        suspend fun insertDevice(authId: Uuid): Uuid = suspendTransaction {
            requireNotNull(devices.insertDevice(authId, Uuid.random(), "Browser", Language.EN))
        }

        suspend fun storedRow(deviceId: Uuid): ResultRow = suspendTransaction {
            DeviceCacheKeyTable
                .selectAll()
                .where { DeviceCacheKeyTable.deviceId eq deviceId }
                .single()
        }

        fun key(seed: Int): ByteArray {
            return ByteArray(CacheKey.SIZE_BYTES) { (it + seed).toByte() }
        }
    }

    @Test
    fun `should read back the key created for a device`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val deviceId = fixture.insertDevice(fixture.insertAccount().id)
        val key = fixture.key(seed = 1)

        whenn()
        suspendTransaction { fixture.sut.create(deviceId, key) }
        val stored = suspendTransaction { fixture.sut.get(deviceId) }

        then()
        assertArrayEquals(key, stored)
    }

    @Test
    fun `should store the key wrapped by the master key and never in the clear`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val deviceId = fixture.insertDevice(fixture.insertAccount().id)
        val key = fixture.key(seed = 1)

        whenn()
        suspendTransaction { fixture.sut.create(deviceId, key) }

        then()
        val row = fixture.storedRow(deviceId)
        val expected = fixture.keyWrapper.wrap(deviceId, key)
        assertArrayEquals(expected.bytes, row[DeviceCacheKeyTable.wrappedKey])
        assertEquals(3, row[DeviceCacheKeyTable.masterKeyVersion])
    }

    @Test
    fun `should refuse a key whose row was moved to another device`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val account = fixture.insertAccount()
        val owner = fixture.insertDevice(account.id)
        val other = fixture.insertDevice(account.id)
        suspendTransaction { fixture.sut.create(owner, fixture.key(seed = 1)) }
        val ownersRow = fixture.storedRow(owner)
        suspendTransaction {
            DeviceCacheKeyTable.insert {
                it[deviceId] = other
                it[wrappedKey] = ownersRow[wrappedKey]
                it[masterKeyVersion] = ownersRow[masterKeyVersion]
            }
        }

        whenn()
        val result = runCatching { suspendTransaction { fixture.sut.get(other) } }

        then()
        assertTrue(result.isFailure)
    }

    @Test
    fun `should return no key for a device that has none`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val deviceId = fixture.insertDevice(fixture.insertAccount().id)

        whenn()
        val stored = suspendTransaction { fixture.sut.get(deviceId) }

        then()
        assertNull(stored)
    }

    @Test
    fun `should delete only the key of the given device`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val account = fixture.insertAccount()
        val signedOut = fixture.insertDevice(account.id)
        val other = fixture.insertDevice(account.id)
        suspendTransaction {
            fixture.sut.create(signedOut, fixture.key(seed = 1))
            fixture.sut.create(other, fixture.key(seed = 2))
        }

        whenn()
        suspendTransaction { fixture.sut.delete(signedOut) }

        then()
        assertNull(suspendTransaction { fixture.sut.get(signedOut) })
        assertArrayEquals(fixture.key(seed = 2), suspendTransaction { fixture.sut.get(other) })
    }

    @Test
    fun `should list the devices of the account that have a key`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val account = fixture.insertAccount()
        val withKey = fixture.insertDevice(account.id)
        fixture.insertDevice(account.id)
        val otherAccountDevice = fixture.insertDevice(fixture.insertAccount().id)
        suspendTransaction {
            fixture.sut.create(withKey, fixture.key(seed = 1))
            fixture.sut.create(otherAccountDevice, fixture.key(seed = 2))
        }

        whenn()
        val devices = suspendTransaction { fixture.sut.getDeviceIdsWithKey(account.id) }

        then()
        assertEquals(setOf(withKey), devices)
    }

    @Test
    fun `should delete the keys of an account's devices with the account`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val account = fixture.insertAccount()
        val deviceId = fixture.insertDevice(account.id)
        suspendTransaction { fixture.sut.create(deviceId, fixture.key(seed = 1)) }

        whenn()
        suspendTransaction { fixture.accounts.deleteAuthorization(account.id) }

        then()
        assertNull(suspendTransaction { fixture.sut.get(deviceId) })
    }
}
