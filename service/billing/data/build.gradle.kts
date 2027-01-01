plugins {
    alias(libs.plugins.bookk.data)
}

dependencies {
    api(projects.core.data)
    implementation(projects.core.data.eventstreaming.api)
    implementation(projects.core.domain.datasource)
    implementation(projects.library.encryption.impl)
    implementation(projects.library.featureflag.impl)
    implementation(projects.library.outbox)
    implementation(projects.service.billing.domain.api)
    implementation(projects.service.billing.data.source)
    testImplementation(testFixtures(projects.core))
    testImplementation(testFixtures(projects.core.data))
    testImplementation(testFixtures(projects.library.encryption.api))
    testImplementation(testFixtures(projects.library.featureflag.impl))
    testImplementation(libs.testcontainers.junit)
    testImplementation(libs.flyway.core)
}
