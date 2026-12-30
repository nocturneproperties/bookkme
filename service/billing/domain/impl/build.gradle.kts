plugins {
    alias(libs.plugins.bookk.domain.impl)
}

dependencies {
    implementation(projects.core)
    implementation(projects.core.domain.datasource)
    implementation(projects.service.billing.client)
    implementation(projects.service.billing.domain.api)
    implementation(projects.service.billing.data.source)
    testImplementation(testFixtures(projects.core))
    testImplementation(testFixtures(projects.core.domain.datasource))
}
