plugins {
    alias(libs.plugins.bookk.kotlin)
    id("org.graalvm.buildtools.native")
    application
}

version = "0.1.0"

application {
    mainClass.set("com.bookk.cli.MainKt")
}

dependencies {
    implementation(libs.clikt.core)
    testImplementation(libs.kotlin.test.junit5)
}

val embedDeployment = tasks.register<Zip>("embedDeployment") {
    description = "Packs the deployment files that are embedded in the binary."
    from(layout.projectDirectory.dir("src/main/deployment"))
    archiveFileName = "deployment.zip"
    destinationDirectory = layout.buildDirectory.dir("embedded/deployment")
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
}

val writeVersion = tasks.register<WriteProperties>("writeVersion") {
    description = "Writes the CLI version that is embedded in the binary."
    destinationFile = layout.buildDirectory.file("embedded/version/version.properties")
    property("version", project.version)
}

tasks.processResources {
    from(embedDeployment)
    from(writeVersion)
}

tasks.test {
    useJUnitPlatform()
}

graalvmNative {
    toolchainDetection = false
    metadataRepository { enabled = false }
    binaries.named("main") {
        imageName = "bookkme"
        buildArgs.add("-march=compatibility")
    }
}
