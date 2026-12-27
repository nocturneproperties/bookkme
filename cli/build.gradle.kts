import com.bookk.build_src.task.EmbedFiles

plugins {
    alias(libs.plugins.bookk.kotlin)
    id("org.graalvm.buildtools.native")
    application
}

version = "0.2.0"

application {
    mainClass.set("com.bookk.cli.MainKt")
}

dependencies {
    implementation(libs.clikt.core)
    testImplementation(testFixtures(projects.core))
    testImplementation(libs.kotlin.test.junit5)
    testImplementation(libs.mockk)
    testImplementation(libs.testcontainers.junit)
    testImplementation(libs.flyway.core)
    testRuntimeOnly(libs.flyway.mysql)
    testRuntimeOnly(libs.mariadb.jdbc)
}

val deploymentFolder = layout.projectDirectory.dir("deployment")
val listDeploymentFiles = listOf("git", "ls-files", "--cached", "--others", "--exclude-standard", "--")
val deploymentFiles = providers.exec {
    workingDir = deploymentFolder.asFile
    commandLine(listDeploymentFiles + listOf("ansible", "prod"))
}

val embedDeployment = tasks.register<EmbedFiles>("embedDeployment") {
    description = "Packs the deployment files Git tracks, so ignored files such as the vault are never embedded."
    folder = deploymentFolder
    paths = deploymentFiles.standardOutput.asText.map { it.lines().filter(String::isNotBlank) }
    archive = layout.buildDirectory.file("embedded/deployment/deployment.zip")
}

val writeVersion = tasks.register<WriteProperties>("writeVersion") {
    description = "Writes the CLI version, and whether this is a release, into the binary."
    destinationFile = layout.buildDirectory.file("embedded/version/version.properties")
    property("version", project.version)
    property("release", providers.gradleProperty("cli.release").orElse("false"))
}

tasks.processResources {
    from(embedDeployment)
    from(writeVersion)
    from(layout.projectDirectory.file("install.sh"))
}

val devFolder = rootProject.layout.projectDirectory.dir("deployment/dev")
val devStackFiles = fileTree(devFolder) { include("*.sh", "*.yml", "service/*.env") }

tasks.test {
    useJUnitPlatform()
    inputs.file(rootProject.layout.projectDirectory.file("gradle.properties"))
    inputs.files(devStackFiles).withPropertyName("devStackFiles").withPathSensitivity(PathSensitivity.RELATIVE)
}

graalvmNative {
    toolchainDetection = false
    metadataRepository { enabled = false }
    binaries.named("main") {
        imageName = "bookkme"
        buildArgs.add("-march=compatibility")
    }
}
