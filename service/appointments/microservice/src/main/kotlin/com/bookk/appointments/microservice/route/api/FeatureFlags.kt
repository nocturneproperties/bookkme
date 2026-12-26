package com.bookk.appointments.microservice.route.api

import com.bookk.appointments.domain.impl.di.AppointmentsScope
import com.bookk.appointments.microservice.route.AppointmentsRouting.Api
import com.bookk.core.service.di.injectScoped
import com.bookk.core.service.enity.respondWith
import io.ktor.server.resources.get
import io.ktor.server.routing.Route
import io.ktor.server.routing.application
import library.featureflag.GetAppFeatureFlags

internal fun Route.featureFlags() {
    /**
     * Get feature flags
     *
     * Summary: Get feature flags
     * Description: The appointments service's feature flags meant for the apps, the same for everyone, readable before signing in. A feature is on only when its flag is listed and enabled. A flag missing here is off, and an app skips a name it doesn't know. A flag only shows or hides something, the server enforces the rule itself.
     * Tag: appointments
     * Response: 200 application/protobuf [library.featureflag.FeatureFlagState]+ Feature flags by name
     */
    get<Api.Appointment.Flags> {
        val getAppFeatureFlags by application.injectScoped<GetAppFeatureFlags>(AppointmentsScope)

        call.respondWith(getAppFeatureFlags())
    }
}
