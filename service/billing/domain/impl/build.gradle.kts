plugins {
    alias(libs.plugins.bookk.domain.impl)
}

dependencies {
    implementation(projects.service.billing.domain.api)
}
