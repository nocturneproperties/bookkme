package com.bookk.auth.data.datasource

import com.bookk.auth.domain.api.recovery.entity.AccountRecoveryAttempt
import com.bookk.core.data.cache.test.InMemoryCacheClient
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlin.time.TestTimeSource

internal class AccountRecoveryDataSourceImplTest {

    private class SutFixture {
        val timeSource = TestTimeSource()
        val sut = AccountRecoveryDataSourceImpl(InMemoryCacheClient(timeSource = timeSource))
        val attempt = AccountRecoveryAttempt.stub(allowedUntil = Instant.parse("2026-12-26T10:00:00.123456Z"))
    }

    @Test
    fun `should return the attempt saved for a passkey challenge`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.sut.saveAttempt("request", fixture.attempt)

        whenn()
        val found = fixture.sut.getAttempt("request")
        val other = fixture.sut.getAttempt("another request")

        then()
        assertEquals(fixture.attempt, found)
        assertNull(other)
    }

    @Test
    fun `should forget the attempt when its passkey challenge expires`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.sut.saveAttempt("request", fixture.attempt)
        fixture.timeSource += 10.minutes - 1.seconds
        val beforeExpiry = fixture.sut.getAttempt("request")
        fixture.timeSource += 1.seconds

        whenn()
        val afterExpiry = fixture.sut.getAttempt("request")

        then()
        assertEquals(fixture.attempt, beforeExpiry)
        assertNull(afterExpiry)
    }
}
