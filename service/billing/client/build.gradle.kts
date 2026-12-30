plugins {
    alias(libs.plugins.bookk.client)
}

dependencies {
    api(projects.core.domain)
    api(projects.core.data.eventstreaming.api)
    api(projects.service.billing.domain.api)

    testImplementation(testFixtures(projects.core))
}
