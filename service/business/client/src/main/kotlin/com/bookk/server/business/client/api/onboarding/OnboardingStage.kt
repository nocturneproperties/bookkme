package com.bookk.server.business.client.api.onboarding

enum class OnboardingStage(val label: String) {
    CREATED("created"),
    APPOINTMENTS_ENABLED("appointments_enabled"),
    HAS_SERVICE("has_service"),
    WORK_HOURS_SET("work_hours_set"),
    HAS_LINK("has_link"),
    BOOKING_REQUESTED("booking_requested"),
    HAS_APPOINTMENT("has_appointment"),
}
