package com.bookk.appointments.domain.impl.operation

import com.bookk.appointments.domain.api.entity.BookingReference
import com.bookk.appointments.domain.datasource.BookingReferenceDataSource
import com.bookk.core.domain.entity.runSuspendCatching
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.random.Random
import kotlin.uuid.Uuid

internal class BookingReferencesTest {

    private class SutFixture {
        val referenceDataSource = mockk<BookingReferenceDataSource>()
        val sut = BookingReferences(referenceDataSource, Random(seed = 7))
    }

    @Test
    fun `should draw a six digit reference when none of the candidates is taken`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = Uuid.random()
        coEvery { fixture.referenceDataSource.getTaken(businessId, any()) } returns emptySet()

        whenn()
        val reference = fixture.sut.draw(businessId)

        then()
        assertTrue(BookingReference.isValid(reference))
    }

    @Test
    fun `should skip a candidate that another booking of the business already has`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = Uuid.random()
        val offered = mutableListOf<Collection<Int>>()
        coEvery { fixture.referenceDataSource.getTaken(businessId, any()) } answers {
            val candidates = secondArg<Collection<Int>>()
            offered += candidates
            setOf(candidates.first())
        }

        whenn()
        val reference = fixture.sut.draw(businessId)

        then()
        assertFalse(reference == offered.single().first())
        assertTrue(reference in offered.single())
    }

    @Test
    fun `should draw again when every candidate of a round is taken`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = Uuid.random()
        val rounds = mutableListOf<Collection<Int>>()
        coEvery { fixture.referenceDataSource.getTaken(businessId, any()) } answers {
            val candidates = secondArg<Collection<Int>>()
            rounds += candidates
            if (rounds.size == 1) candidates.toSet() else emptySet()
        }

        whenn()
        val reference = fixture.sut.draw(businessId)

        then()
        assertTrue(reference in rounds[1])
        assertFalse(reference in rounds[0])
    }

    @Test
    fun `should fail when no free reference is found`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = Uuid.random()
        coEvery { fixture.referenceDataSource.getTaken(businessId, any()) } answers {
            secondArg<Collection<Int>>().toSet()
        }

        whenn()
        val result = runSuspendCatching { fixture.sut.draw(businessId) }

        then()
        val failure = result.exceptionOrNull()
        assertTrue(failure is IllegalStateException)
        assertTrue(failure?.message.orEmpty().contains(businessId.toString()))
        coVerify(exactly = BookingReferences.MAX_ROUNDS) { fixture.referenceDataSource.getTaken(businessId, any()) }
    }

    @Test
    fun `should offer only six digit candidates`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = Uuid.random()
        val offered = mutableListOf<Int>()
        coEvery { fixture.referenceDataSource.getTaken(businessId, any()) } answers {
            val candidates = secondArg<Collection<Int>>()
            offered += candidates
            candidates.toSet()
        }

        whenn()
        runSuspendCatching { fixture.sut.draw(businessId) }

        then()
        assertTrue(offered.isNotEmpty())
        assertTrue(offered.all { BookingReference.isValid(it) })
    }
}
