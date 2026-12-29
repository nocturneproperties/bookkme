package com.bookk.core.data.repository

import com.bookk.core.data.cache.CacheClient
import com.bookk.core.data.cache.test.InMemoryCacheClient
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.yield
import library.idempotency.IdempotencyKey
import library.idempotency.IdempotencyLock
import library.idempotency.IdempotencyResponse
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.reflect.KType
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource
import kotlin.uuid.Uuid

internal class CacheIdempotentResponseRepositoryTest {

    private class SutFixture(
        val timeSource: TestTimeSource = TestTimeSource(),
        cacheClient: CacheClient<String> = InMemoryCacheClient(timeSource = timeSource),
    ) {
        val sut = CacheIdempotentResponseRepository(cacheClient)
        val resource = "POST /api/business"
        val idempotencyKey = IdempotencyKey(Uuid.random().toString())

        val requestHash = "hash"

        suspend fun lock(requestHash: String = this.requestHash, id: String = "lock"): IdempotencyResponse? {
            return sut.getResponseOrLock(resource, idempotencyKey, IdempotencyLock(id, requestHash))
        }

        suspend fun release(id: String = "lock") {
            sut.release(resource, idempotencyKey, IdempotencyLock(id, requestHash))
        }
    }

    private class SuspendingAfterReadCacheClient(
        private val delegate: CacheClient<String> = InMemoryCacheClient(),
    ) : CacheClient<String> by delegate {
        override suspend fun <V : Any> get(key: String, kType: KType): V? = delegate.get<V>(key, kType).also { yield() }
    }

    private class KeyExpiredAfterFirstLockAttemptCacheClient(
        private val delegate: CacheClient<String> = InMemoryCacheClient(),
    ) : CacheClient<String> by delegate {
        private var firstAttempt = true

        override suspend fun <V : Any> setIfAbsent(
            key: String,
            value: V,
            kType: KType,
            expiration: Duration?,
        ): Boolean {
            if (firstAttempt) {
                firstAttempt = false
                return false
            }
            return delegate.setIfAbsent(key, value, kType, expiration)
        }
    }

    @Test
    fun `should lock a key nobody holds`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val record = fixture.lock()

        then()
        assertNull(record)
    }

    @Test
    fun `should report a locked key as in progress`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.lock()

        whenn()
        val record = fixture.lock()

        then()
        assertTrue(record?.isInProgress == true)
    }

    @Test
    fun `should report the hash of the request that holds the lock`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.lock(requestHash = "first")

        whenn()
        val record = fixture.lock(requestHash = "second")

        then()
        assertEquals("first", record?.requestHash)
    }

    @Test
    fun `should report the hash of the request whose response is stored`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.lock(requestHash = "first")
        fixture.sut.storeResponse(fixture.resource, fixture.idempotencyKey, "first", "stored".toByteArray())

        whenn()
        val record = fixture.lock(requestHash = "second")

        then()
        assertEquals("first", record?.requestHash)
    }

    @Test
    fun `should return the stored response for a key whose request finished`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val response = "stored".toByteArray()
        fixture.lock()
        fixture.sut.storeResponse(fixture.resource, fixture.idempotencyKey, fixture.requestHash, response)

        whenn()
        val record = fixture.lock()

        then()
        assertFalse(record?.isInProgress ?: true)
        assertArrayEquals(response, record?.response)
    }

    @Test
    fun `should keep a stored response until five minutes have passed`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val response = "stored".toByteArray()
        fixture.lock()
        fixture.sut.storeResponse(fixture.resource, fixture.idempotencyKey, fixture.requestHash, response)
        fixture.timeSource += 5.minutes - 1.seconds

        whenn()
        val record = fixture.lock()

        then()
        assertArrayEquals(response, record?.response)
    }

    @Test
    fun `should forget a stored response after five minutes`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.lock()
        fixture.sut.storeResponse(
            fixture.resource,
            fixture.idempotencyKey,
            fixture.requestHash,
            "stored".toByteArray(),
        )
        fixture.timeSource += 5.minutes

        whenn()
        val record = fixture.lock()

        then()
        assertNull(record)
    }

    @Test
    fun `should keep a lock until three minutes have passed`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.lock()
        fixture.timeSource += 3.minutes - 1.seconds

        whenn()
        val record = fixture.lock()

        then()
        assertTrue(record?.isInProgress == true)
    }

    @Test
    fun `should free a lock its request never released after three minutes`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.lock()
        fixture.timeSource += 3.minutes

        whenn()
        val record = fixture.lock()

        then()
        assertNull(record)
    }

    @Test
    fun `should not release the lock another request took after the first one expired`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.lock(id = "first")
        fixture.timeSource += 3.minutes
        fixture.lock(id = "second")

        whenn()
        fixture.release(id = "first")
        val record = fixture.lock(id = "third")

        then()
        assertTrue(record?.isInProgress == true)
    }

    @Test
    fun `should keep the response of a request that outlived its lock`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val response = "stored".toByteArray()
        fixture.lock()
        fixture.timeSource += 3.minutes

        whenn()
        fixture.sut.storeResponse(fixture.resource, fixture.idempotencyKey, fixture.requestHash, response)
        val record = fixture.lock()

        then()
        assertArrayEquals(response, record?.response)
    }

    @Test
    fun `should let the key be locked again after release`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.lock()
        fixture.release()

        whenn()
        val record = fixture.lock()

        then()
        assertNull(record)
    }

    @Test
    fun `should give the lock to only one of two concurrent requests with the same key`() = runUnitTest {
        given()
        val fixture = SutFixture(cacheClient = SuspendingAfterReadCacheClient())

        whenn()
        val records = listOf(async { fixture.lock() }, async { fixture.lock() }).awaitAll()

        then()
        assertEquals(1, records.count { it == null })
        assertEquals(1, records.count { it?.isInProgress == true })
    }

    @Test
    fun `should lock again when the key expires between the failed lock and the read`() = runUnitTest {
        given()
        val fixture = SutFixture(cacheClient = KeyExpiredAfterFirstLockAttemptCacheClient())

        whenn()
        val record = fixture.lock()

        then()
        assertNull(record)
    }
}
