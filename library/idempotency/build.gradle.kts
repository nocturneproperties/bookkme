plugins {
    alias(libs.plugins.bookk.domain.api)
}

dependencies {
    implementation(libs.kotlin.coroutines)
    api(libs.ktor.core)
    api(projects.core.domain)
    implementation(libs.ktor.auth)
    implementation(libs.kotlin.serialization.json)

    testImplementation(testFixtures(projects.core))
    testImplementation(libs.ktor.test)
}
