plugins {
    alias(libs.plugins.bookk.domain.api)
}

dependencies {
    api(projects.core.domain)
    implementation(libs.ktor.http)
    testImplementation(testFixtures(projects.core))
}
