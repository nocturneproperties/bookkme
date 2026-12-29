package com.bookk.core.trace

import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.slf4j.MDC

internal class TraceTest {

    @Test
    fun `should start with a new id and no cause`() = runUnitTest {
        given()
        val step = "job:auth-deleteExpired"

        whenn()
        val traces = List(2) { Trace.start(step) }

        then()
        assertTrue(traces.all { Regex("[0-9a-f]{32}").matches(it.id) }) { "$traces" }
        assertNotEquals(traces[0].id, traces[1].id)
        assertEquals(step, traces[0].step)
        assertNull(traces[0].cause)
    }

    @Test
    fun `should keep the id and name the previous step as the cause`() = runUnitTest {
        given()
        val request = Trace.start("request:1")

        whenn()
        val event = request.next("event:2")

        then()
        assertEquals(Trace(id = request.id, step = "event:2", cause = "request:1"), event)
    }

    @Test
    fun `should read back the text it is stored as`() = runUnitTest {
        given()
        val first = Trace.start("request:1")
        val second = first.next("event:2")

        whenn()
        val read = listOf(first, second).map { Trace.parse(it.toString()) }

        then()
        assertEquals(listOf(first, second), read)
        assertEquals("${first.id} event:2 request:1", second.toString())
    }

    @Test
    fun `should refuse a text that isn't a trace`() = runUnitTest {
        given()
        val id = "0123456789abcdef0123456789abcdef"
        val texts = listOf(
            null,
            "",
            id,
            "$id request:1",
            "short request:1 -",
            "${id.uppercase()} request:1 -",
            "$id request:1 - more",
            "$id request:1\n[ERROR] -",
            "$id ${"a".repeat(101)} -",
        )

        whenn()
        val read = texts.map(Trace::parse)

        then()
        assertTrue(read.all { it == null }) { "$read" }
    }

    @Test
    fun `should be on every log line of its coroutines and gone afterwards`() = runUnitTest {
        given()
        val trace = Trace.start("request:1")

        whenn()
        val logged = withContext(trace) {
            val before = MDC.get(Trace.LOG_KEY)
            val elsewhere = withContext(Dispatchers.IO) {
                delay(1)
                MDC.get(Trace.LOG_KEY)
            }
            listOf(before, elsewhere, MDC.get(Trace.LOG_KEY))
        }

        then()
        assertEquals(List(3) { "$trace" }, logged)
        assertNull(MDC.get(Trace.LOG_KEY))
        assertNull(Trace.current())
    }

    @Test
    fun `should give way to an inner trace and come back after it`() = runUnitTest {
        given()
        val outer = Trace.start("request:1")
        val inner = outer.next("event:2")

        whenn()
        val logged = withContext(outer) {
            val during = withContext(inner) { Trace.current() to MDC.get(Trace.LOG_KEY) }
            listOf(during, Trace.current() to MDC.get(Trace.LOG_KEY))
        }

        then()
        assertEquals(listOf(inner to "$inner", outer to "$outer"), logged)
    }

    @Test
    fun `should never mix traces of coroutines that share threads`() = runUnitTest {
        given()
        val traces = List(50) { Trace.start("request:$it") }

        whenn()
        val seen = coroutineScope {
            traces.map { trace ->
                async(Dispatchers.Default + trace) {
                    List(20) {
                        delay(1)
                        MDC.get(Trace.LOG_KEY)
                    }.toSet()
                }
            }.awaitAll()
        }

        then()
        assertEquals(traces.map { setOf("$it") }, seen)
    }
}
