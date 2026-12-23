plugins {
    alias(libs.plugins.bookk.microservice)
}

group = "com.bookk.server.microservice.debug"

application {
    mainClass.set("com.bookk.debug.microservice.DebugMicroserviceKt")
}

dependencies {
    implementation(projects.core.domain)
    implementation(projects.core.domain.datasource)
    implementation(projects.core.data.cache.impl)
    implementation(projects.core.data.eventstreaming.api)
    implementation(projects.core.service)
    implementation(projects.library.email.api)
    implementation(projects.library.outbox)
    implementation(projects.library.signing.impl)
    implementation(projects.library.validation)
    implementation(projects.service.authorization.client)
    implementation(projects.service.authorization.data)
    implementation(projects.service.authorization.data.source)
    implementation(projects.service.authorization.domain.api)
    implementation(projects.service.authorization.domain.impl)
    implementation(projects.service.user.client)
    testImplementation(testFixtures(projects.core))
    testImplementation(testFixtures(projects.core.domain.datasource))
    testImplementation(testFixtures(projects.core.service))
    testImplementation(testFixtures(projects.library.outbox))
}
