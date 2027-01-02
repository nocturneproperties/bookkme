plugins {
    alias(libs.plugins.bookk.domain.impl)
}

dependencies {
    implementation(projects.core)
    implementation(projects.core.data.eventstreaming.api)
    implementation(projects.core.domain.datasource)
    implementation(projects.service.authorization.client)
    implementation(projects.service.billing.client)
    implementation(projects.service.billing.domain.api)
    implementation(projects.service.billing.data.source)
    implementation(libs.app.store.server) {
        exclude(group = "org.bouncycastle")
    }
    implementation(libs.google.play.publisher)
    implementation(libs.kotlin.serialization.json)
    testImplementation(projects.core.data.eventstreaming.impl)
    testImplementation(testFixtures(projects.core))
    testImplementation(testFixtures(projects.core.data.eventstreaming.impl))
    testImplementation(testFixtures(projects.core.domain.datasource))
}
