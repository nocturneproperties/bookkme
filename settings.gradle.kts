enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")
pluginManagement {
    includeBuild("build-src")
    repositories {
        mavenCentral()
        google()
        gradlePluginPortal()
    }
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "0.8.0"
}

dependencyResolutionManagement {
    @Suppress("UnstableApiUsage")
    repositories {
        mavenCentral()
        google()
        mavenLocal()
    }
}

rootProject.name = "bookk-server"

include(":deployment")

// Core
include(":core")
include(":core:domain")
include(":core:domain:datasource")
include(":core:i18n")
include(":core:data")
include(":core:data:cache:api")
include(":core:data:cache:impl")
include(":core:data:eventstreaming:api")
include(":core:data:eventstreaming:impl")
include(":core:service")
include(":core:client")

// Library
include(":library:money")
include(":library:idempotency")
include(":library:permissions")
include(":library:validation")
include(":library:scheduler")
include(":library:schedule")
include(":library:signing:api")
include(":library:signing:impl")
include(":library:signing:route")
include(":library:actionconfirmation:api")
include(":library:actionconfirmation:impl")
include(":library:export:api")
include(":library:export:impl")
include(":library:export:route")
include(":library:email:api")
include(":library:email:impl")
include(":library:encryption:api")
include(":library:encryption:impl")
include(":library:featureflag:api")
include(":library:featureflag:impl")
include(":library:outbox")

// Authorization
include(":service:authorization:microservice")
include(":service:authorization:domain:api")
include(":service:authorization:domain:impl")
include(":service:authorization:data:source")
include(":service:authorization:data")
include(":service:authorization:client")

// User
include(":service:user:microservice")
include(":service:user:domain:api")
include(":service:user:domain:impl")
include(":service:user:data:source")
include(":service:user:data")
include(":service:user:client")

// Business
include(":service:business:microservice")
include(":service:business:domain:api")
include(":service:business:domain:impl")
include(":service:business:data:source")
include(":service:business:data")
include(":service:business:client")

// Appointments
include(":service:appointments:microservice")
include(":service:appointments:domain:api")
include(":service:appointments:domain:impl")
include(":service:appointments:data:source")
include(":service:appointments:data")
include(":service:appointments:client")

// Notifications
include(":service:notifications:microservice")
include(":service:notifications:domain:api")
include(":service:notifications:domain:impl")
include(":service:notifications:data:source")
include(":service:notifications:data")
include(":service:notifications:client")

// Billing
include(":service:billing:microservice")
include(":service:billing:domain:api")
include(":service:billing:domain:impl")
include(":service:billing:data")
include(":service:billing:data:source")
include(":service:billing:client")

// Debug, runs only in dev
include(":service:debug:microservice")

// Operator command-line tool, released on its own
include(":cli")
