plugins {
    alias(libs.plugins.bookk.microservice)
}

group = "com.bookk.server.microservice.billing"

application {
    mainClass.set("com.bookk.billing.microservice.BillingMicroserviceKt")
}

dependencies {
    implementation(projects.core.service)
    implementation(projects.core.data.eventstreaming.api)
    implementation(projects.core.data.eventstreaming.impl)
    implementation(projects.core.data.cache.impl)
    implementation(projects.library.outbox)
    implementation(projects.library.scheduler)
    implementation(projects.service.billing.client)
    implementation(projects.service.billing.data)
    implementation(projects.service.billing.domain.api)
    implementation(projects.service.billing.domain.impl)
    testImplementation(testFixtures(projects.core))
    testImplementation(testFixtures(projects.core.service))
    testImplementation(testFixtures(projects.library.outbox))
    testImplementation(testFixtures(projects.library.scheduler))
    testImplementation(projects.service.billing.data.source)
    testImplementation(projects.core.data)
    testImplementation(projects.core.domain.datasource)
    testImplementation(libs.testcontainers.junit)
}
