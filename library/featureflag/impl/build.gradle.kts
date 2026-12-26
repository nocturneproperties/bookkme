plugins {
    alias(libs.plugins.bookk.data)
    alias(libs.plugins.kotlin.fixtures)
}

dependencies {
    api(projects.library.featureflag.api)
    implementation(projects.core.domain.datasource)
    implementation(projects.core.data)

    testFixturesImplementation(projects.library.featureflag.api)
    testFixturesImplementation(projects.core.data)
    testFixturesApi(testFixtures(projects.core))
    testFixturesApi(libs.testcontainers.junit)
    testFixturesApi(libs.kotlin.test.junit5)

    testImplementation(testFixtures(projects.core))
    testImplementation(testFixtures(projects.core.data))
    testImplementation(testFixtures(projects.core.domain.datasource))
}
