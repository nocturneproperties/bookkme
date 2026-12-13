plugins {
    alias(libs.plugins.bookk.domain.api)
}

dependencies {
    api(libs.joda.money)

    testImplementation(testFixtures(projects.core))
}
