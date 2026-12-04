package com.bookk.server.business.client.api.onboarding

import io.micrometer.core.instrument.Gauge
import io.micrometer.core.instrument.MeterRegistry
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

class OnboardingStageGauges(private val meterRegistry: MeterRegistry) {

    private val counts = ConcurrentHashMap<OnboardingStage, AtomicLong>()

    fun record(stageCounts: Map<OnboardingStage, Long>) {
        stageCounts.forEach { (stage, count) ->
            counts.computeIfAbsent(stage, ::register).set(count)
        }
    }

    private fun register(stage: OnboardingStage): AtomicLong {
        val count = AtomicLong()
        Gauge.builder(METRIC, count) { it.toDouble() }
            .description("Businesses, demo ones excluded, that reached an onboarding stage")
            .tag(STAGE_TAG, stage.label)
            .strongReference(true)
            .register(meterRegistry)
        return count
    }

    companion object {
        const val METRIC = "onboarding.businesses"
        const val STAGE_TAG = "stage"
    }
}
