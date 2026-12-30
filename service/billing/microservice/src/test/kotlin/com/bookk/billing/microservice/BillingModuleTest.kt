package com.bookk.billing.microservice

import com.bookk.billing.domain.api.operation.GetSubscriptionPlans
import com.bookk.billing.domain.impl.di.BillingScope
import com.bookk.core.data.eventstreaming.EventRelay
import com.bookk.core.data.eventstreaming.ExhaustedEventReplayer
import com.bookk.core.data.eventstreaming.StandardEventProducer
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import library.outbox.OutboxEventProducer
import library.outbox.OutboxRelay
import library.outbox.test.serviceScopeWithMockedInfrastructure
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.koin.core.module.Module
import org.koin.core.scope.Scope

internal class BillingModuleTest {

    private class SutFixture(serviceModule: Module) {
        val scope: Scope = serviceScopeWithMockedInfrastructure(BillingScope, serviceModule)
    }

    @Test
    fun `should send events through the outbox in the standalone microservice`() = runUnitTest {
        given()
        val fixture = SutFixture(billingModule())

        whenn()
        val producer = fixture.scope.get<StandardEventProducer>()

        then()
        assertTrue(producer is OutboxEventProducer)
    }

    @Test
    fun `should start the outbox relay with event handling in the standalone microservice`() = runUnitTest {
        given()
        val fixture = SutFixture(billingModule())

        whenn()
        val relay = fixture.scope.getOrNull<EventRelay>()

        then()
        assertTrue(relay is OutboxRelay)
    }

    @Test
    fun `should send events through the outbox in the monolith`() = runUnitTest {
        given()
        val fixture = SutFixture(billingEmbeddedModule())

        whenn()
        val producer = fixture.scope.get<StandardEventProducer>()

        then()
        assertTrue(producer is OutboxEventProducer)
    }

    @Test
    fun `should start the outbox relay with event handling in the monolith`() = runUnitTest {
        given()
        val fixture = SutFixture(billingEmbeddedModule())

        whenn()
        val relay = fixture.scope.getOrNull<EventRelay>()

        then()
        assertTrue(relay is OutboxRelay)
    }

    @Test
    fun `should replay parked events in the standalone microservice`() = runUnitTest {
        given()
        val fixture = SutFixture(billingModule())

        whenn()
        val replayer = fixture.scope.getOrNull<ExhaustedEventReplayer>()

        then()
        assertNotNull(replayer)
    }

    @Test
    fun `should replay parked events in the monolith`() = runUnitTest {
        given()
        val fixture = SutFixture(billingEmbeddedModule())

        whenn()
        val replayer = fixture.scope.getOrNull<ExhaustedEventReplayer>()

        then()
        assertNotNull(replayer)
    }

    @Test
    fun `should need no subscription while no store is connected`() = runUnitTest {
        given()
        val fixtures = listOf(billingModule(), billingEmbeddedModule()).map { SutFixture(it) }

        whenn()
        val plans = fixtures.map { it.scope.get<GetSubscriptionPlans>().invoke().getOrThrow() }

        then()
        assertEquals(listOf(false, false), plans.map { it.subscriptionNeeded })
    }
}
