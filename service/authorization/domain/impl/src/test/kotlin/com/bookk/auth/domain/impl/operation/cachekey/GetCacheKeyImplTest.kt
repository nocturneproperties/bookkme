package com.bookk.auth.domain.impl.operation.cachekey

import com.bookk.auth.domain.api.cachekey.entity.CacheKey
import com.bookk.auth.domain.api.identification.entity.Device
import com.bookk.auth.domain.api.identification.entity.DeviceInfo
import com.bookk.auth.domain.datasource.CacheKeyDataSource
import com.bookk.auth.domain.datasource.DeviceDataSource
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.mockTransaction
import com.bookk.core.domain.entity.Error
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.mockk
import io.mockk.slot
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.uuid.Uuid

internal class GetCacheKeyImplTest {

    private class SutFixture {
        val deviceDataSource = mockk<DeviceDataSource>()
        val cacheKeyDataSource = mockk<CacheKeyDataSource>()
        val transactionManager = mockk<TransactionManager>()
        val sut = GetCacheKeyImpl(deviceDataSource, cacheKeyDataSource, transactionManager)
    }

    @Test
    fun `should return the stored key of the device`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val device = Device.stub()
        val stored = CacheKey.stub().key
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { deviceDataSource.getDeviceByIdForUpdate(device.deviceInfo.id) } returns device
            coEvery { cacheKeyDataSource.get(device.deviceInfo.id) } returns stored
        }

        whenn()
        val result = fixture.sut.invoke(device.deviceInfo.id)

        then()
        assertArrayEquals(stored, result.getOrThrow().key)
        coVerify(exactly = 0) { fixture.cacheKeyDataSource.create(any(), any()) }
    }

    @Test
    fun `should create and return a random 256-bit key on the first request`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val device = Device.stub()
        val created = slot<ByteArray>()
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { deviceDataSource.getDeviceByIdForUpdate(device.deviceInfo.id) } returns device
            coEvery { cacheKeyDataSource.get(device.deviceInfo.id) } returns null
            coEvery { cacheKeyDataSource.create(device.deviceInfo.id, capture(created)) } returns Unit
        }

        whenn()
        val result = fixture.sut.invoke(device.deviceInfo.id)

        then()
        assertEquals(CacheKey.SIZE_BYTES, created.captured.size)
        assertArrayEquals(created.captured, result.getOrThrow().key)
    }

    @Test
    fun `should create a different key for every device`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val first = Device.stub()
        val second = Device.stub()
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { deviceDataSource.getDeviceByIdForUpdate(first.deviceInfo.id) } returns first
            coEvery { deviceDataSource.getDeviceByIdForUpdate(second.deviceInfo.id) } returns second
            coEvery { cacheKeyDataSource.get(any()) } returns null
            coEvery { cacheKeyDataSource.create(any(), any()) } returns Unit
        }

        whenn()
        val firstKey = fixture.sut.invoke(first.deviceInfo.id).getOrThrow().key
        val secondKey = fixture.sut.invoke(second.deviceInfo.id).getOrThrow().key

        then()
        assertFalse(firstKey.contentEquals(secondKey))
    }

    @Test
    fun `should lock the device before reading its key`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val device = Device.stub()
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { deviceDataSource.getDeviceByIdForUpdate(device.deviceInfo.id) } returns device
            coEvery { cacheKeyDataSource.get(device.deviceInfo.id) } returns CacheKey.stub().key
        }

        whenn()
        fixture.sut.invoke(device.deviceInfo.id)

        then()
        coVerifyOrder {
            fixture.deviceDataSource.getDeviceByIdForUpdate(device.deviceInfo.id)
            fixture.cacheKeyDataSource.get(device.deviceInfo.id)
        }
    }

    @Test
    fun `should fail with NotFound when the device no longer exists`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val deviceId = Uuid.random()
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { deviceDataSource.getDeviceByIdForUpdate(deviceId) } returns null
        }

        whenn()
        val result = fixture.sut.invoke(deviceId)

        then()
        assertTrue(result.exceptionOrNull() is Error.NotFound)
        coVerify(exactly = 0) { fixture.cacheKeyDataSource.create(any(), any()) }
    }

    @Test
    fun `should fail with NotFound without creating a key when the device is signed out`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val device = Device.stub(deviceInfo = DeviceInfo.stub(isSignedIn = false))
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { deviceDataSource.getDeviceByIdForUpdate(device.deviceInfo.id) } returns device
        }

        whenn()
        val result = fixture.sut.invoke(device.deviceInfo.id)

        then()
        assertTrue(result.exceptionOrNull() is Error.NotFound)
        coVerify(exactly = 0) { fixture.cacheKeyDataSource.get(any()) }
        coVerify(exactly = 0) { fixture.cacheKeyDataSource.create(any(), any()) }
    }
}
