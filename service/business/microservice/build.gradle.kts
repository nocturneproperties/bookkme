plugins {
    alias(libs.plugins.bookk.microservice)
}

group = "com.bookk.server.microservice.business"

application {
    mainClass.set("com.bookk.business.BusinessMicroserviceKt")
}

ktor {
    openApi {
        enabled = true
        codeInferenceEnabled = false
        onlyCommented = false
    }
}

dependencies {
    implementation(projects.library.actionconfirmation.impl)
    implementation(projects.core.service)
    implementation(projects.core.data.eventstreaming.api)
    implementation(projects.core.data.eventstreaming.impl)
    implementation(projects.library.outbox)
    implementation(projects.library.idempotency)
    implementation(projects.core.data.cache.impl)
    implementation(projects.library.signing.api)
    implementation(projects.library.signing.impl)
    implementation(projects.library.signing.route)
    implementation(projects.library.scheduler)
    implementation(projects.library.export.api)
    implementation(projects.library.export.route)
    implementation(projects.service.business.data)
    implementation(projects.service.business.domain.api)
    implementation(projects.service.business.domain.impl)
    testImplementation(libs.joda.money)
    testImplementation(testFixtures(projects.core))
    testImplementation(testFixtures(projects.core.service))
    testImplementation(testFixtures(projects.library.outbox))
    testImplementation(testFixtures(projects.library.encryption.impl))
    testImplementation(testFixtures(projects.library.scheduler))
}
