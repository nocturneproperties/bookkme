plugins {
    alias(libs.plugins.bookk.data)
}

dependencies {
    api(projects.core.data)
    implementation(projects.core.data.eventstreaming.api)
    implementation(projects.core.domain.datasource)
    implementation(projects.library.outbox)
    implementation(projects.service.billing.domain.api)
}
