package library.outbox.di

import com.bookk.core.data.eventstreaming.EventMonitor
import com.bookk.core.data.eventstreaming.EventRelay
import com.bookk.core.data.eventstreaming.EventStreaming
import com.bookk.core.data.eventstreaming.StandardEventProducer
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import io.micrometer.core.instrument.MeterRegistry
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import io.mockk.mockk
import library.outbox.OutboxEventProducer
import library.outbox.OutboxMonitor
import library.outbox.OutboxRelay
import library.outbox.personal.NoPersonalDataCipher
import library.outbox.personal.PersonalDataCipher
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.koin.core.qualifier.named
import org.koin.dsl.koinApplication
import org.koin.dsl.module

internal class OutboxModuleTest {

    private class SutFixture {
        val qualifier = named("outbox-test")
        val transportModule = module {
            scope(qualifier) {
                scoped<TransactionManager> { mockk() }
                scoped<EventStreaming.RawProducer<String>> { mockk() }
                scoped<PersonalDataCipher> { NoPersonalDataCipher }
                scoped<MeterRegistry> { SimpleMeterRegistry() }
            }
        }
        val scope = koinApplication { modules(transportModule, outboxModule(qualifier, "user")) }
            .koin
            .createScope("outbox-test-scope", qualifier)
    }

    @Test
    fun `should make the outbox producer the scope's event producer`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val producer = fixture.scope.get<StandardEventProducer>()

        then()
        assertTrue(producer is OutboxEventProducer)
    }

    @Test
    fun `should register the relay so event handling starts it`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val relay = fixture.scope.getOrNull<EventRelay>()

        then()
        assertTrue(relay is OutboxRelay)
    }

    @Test
    fun `should register the monitor so event handling starts it`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val monitor = fixture.scope.getOrNull<EventMonitor>()

        then()
        assertTrue(monitor is OutboxMonitor)
    }
}
