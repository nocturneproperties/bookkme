plugins {
    alias(libs.plugins.bookk.domain.api)
}

dependencies {
    api(projects.core.domain)
    api(projects.library.featureflag.api)
    implementation(libs.ktor.http)
    testImplementation(testFixtures(projects.core))
}
