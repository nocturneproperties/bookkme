plugins {
    alias(libs.plugins.bookk.data)
}

dependencies {
    implementation(projects.core)
    implementation(projects.core.domain.datasource)
    api(projects.core.data)
    implementation(projects.core.data.eventstreaming.api)
    implementation(projects.library.outbox)
    implementation(projects.core.data.cache.api)
    api(projects.service.authorization.domain.api)
    implementation(projects.service.authorization.data.source)
    implementation(libs.passkey)
    implementation(projects.library.encryption.impl)

    testImplementation(testFixtures(projects.core))
    testImplementation(testFixtures(projects.core.data))
    testImplementation(libs.testcontainers.junit)
    testImplementation(libs.flyway.core)
    testImplementation(testFixtures(projects.core.data.cache.impl))
    testImplementation(testFixtures(projects.library.encryption.api))
}
