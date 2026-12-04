package com.bookk.server.business.client.api.onboarding

import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

internal class OnboardingStageGaugesTest {

    private class SutFixture {
        val meterRegistry = SimpleMeterRegistry()
        val sut = OnboardingStageGauges(meterRegistry)

        fun gaugeValue(stage: OnboardingStage): Double? {
            return meterRegistry.find(OnboardingStageGauges.METRIC)
                .tag(OnboardingStageGauges.STAGE_TAG, stage.label)
                .gauge()
                ?.value()
        }
    }

    @Test
    fun `should report each recorded stage under its label`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        fixture.sut.record(mapOf(OnboardingStage.CREATED to 12, OnboardingStage.HAS_SERVICE to 5))

        then()
        assertEquals(12.0, fixture.gaugeValue(OnboardingStage.CREATED))
        assertEquals(5.0, fixture.gaugeValue(OnboardingStage.HAS_SERVICE))
    }

    @Test
    fun `should replace a stage's count on the next record`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.sut.record(mapOf(OnboardingStage.HAS_LINK to 3))

        whenn()
        fixture.sut.record(mapOf(OnboardingStage.HAS_LINK to 4))

        then()
        assertEquals(4.0, fixture.gaugeValue(OnboardingStage.HAS_LINK))
    }

    @Test
    fun `should not report a stage before it was counted`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        fixture.sut.record(mapOf(OnboardingStage.CREATED to 1))

        then()
        assertNull(fixture.gaugeValue(OnboardingStage.HAS_APPOINTMENT))
    }

    @Test
    fun `should give every stage a distinct label`() = runUnitTest {
        given()
        val stages = OnboardingStage.entries

        whenn()
        val labels = stages.map { it.label }.toSet()

        then()
        assertEquals(stages.size, labels.size)
    }
}
