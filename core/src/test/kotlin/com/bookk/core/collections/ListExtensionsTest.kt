package com.bookk.core.collections

import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import kotlinx.coroutines.delay
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

internal class ListExtensionsTest {

    private class SutFixture {
        val calls = mutableListOf<Any>()
    }

    @Test
    fun `should run the onEmpty action for an empty list and return the list`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val list = emptyList<Int>()

        whenn()
        val returned = list.onEmpty { fixture.calls += "empty" }

        then()
        assertEquals(listOf<Any>("empty"), fixture.calls)
        assertSame(list, returned)
    }

    @Test
    fun `should not run the onEmpty action for a list with elements`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val list = listOf(1, 2)

        whenn()
        val returned = list.onEmpty { fixture.calls += "empty" }

        then()
        assertTrue(fixture.calls.isEmpty())
        assertSame(list, returned)
    }

    @Test
    fun `should pass a list with elements to the onNotEmpty action once and return the list`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val list = listOf(1, 2)

        whenn()
        val returned = list.onNotEmpty { fixture.calls.add(it) }

        then()
        assertSame(list, fixture.calls.single())
        assertSame(list, returned)
    }

    @Test
    fun `should not run the onNotEmpty action for an empty list`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val list = emptyList<Int>()

        whenn()
        val returned = list.onNotEmpty { fixture.calls.add(it) }

        then()
        assertTrue(fixture.calls.isEmpty())
        assertSame(list, returned)
    }

    @Test
    fun `should run the forEachReturning action for every element in order and return the list`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val list = listOf(1, 2, 3)

        whenn()
        val returned = list.forEachReturning { fixture.calls += it }

        then()
        assertEquals(listOf<Any>(1, 2, 3), fixture.calls)
        assertSame(list, returned)
    }

    @Test
    fun `should chain suspending actions`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val doubled = listOf(1, 2)
            .forEachReturning {
                delay(1.milliseconds)
                fixture.calls += it
            }
            .onNotEmpty { fixture.calls += "not empty" }
            .onEmpty { fixture.calls += "empty" }
            .map { it * 2 }

        then()
        assertEquals(listOf<Any>(1, 2, "not empty"), fixture.calls)
        assertEquals(listOf(2, 4), doubled)
    }
}
