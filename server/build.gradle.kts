import java.io.File
import java.time.Instant

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ktor)
}

group = "com.gympro.server"
version = "1.5.1"

application {
    mainClass.set("com.gympro.server.ApplicationKt")
}

tasks.named<JavaExec>("run") {
    val mode = providers.environmentVariable("GYM_ENV").getOrElse("development")
    if (mode.equals("development", ignoreCase = true)) {
        environment.putIfAbsent("GYM_DEMO_SEED", "true")
        if ("GYM_BACKUP_ENCRYPTION_KEY" !in environment) {
            environment.putIfAbsent("GYM_ALLOW_PLAINTEXT_BACKUP", "true")
        }
    }
    val wasmDistRoot = rootProject.file("composeApp/build/dist/wasmJs")
    val webDir = listOf("productionExecutable", "developmentExecutable")
        .map { File(wasmDistRoot, it) }
        .firstOrNull { File(it, "index.html").isFile }
    if (webDir != null) {
        environment("GYM_WEB_DIR", webDir.absolutePath)
    }
}

kotlin {
    jvmToolchain(17)
}

ktor {
    fatJar {
        archiveFileName.set("gympro-server-all.jar")
    }
}

tasks.withType<org.gradle.jvm.tasks.Jar>().configureEach {
    manifest {
        attributes(
            "Implementation-Title" to "GymPro Server",
            "Implementation-Version" to project.version.toString(),
            "Build-Timestamp" to Instant.now().toString(),
        )
    }
}

dependencies {
    implementation(projects.shared.domain)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.datetime)
    implementation(libs.kotlinx.serialization.json)

    implementation(libs.ktor.server.core)
    implementation(libs.ktor.server.netty)
    implementation(libs.ktor.server.auth)
    implementation(libs.ktor.server.auth.jwt)
    implementation(libs.ktor.server.compression)
    implementation(libs.ktor.server.content.negotiation)
    implementation(libs.ktor.server.websockets)
    implementation(libs.ktor.server.status.pages)
    implementation(libs.ktor.server.call.logging)
    implementation(libs.ktor.server.cors)
    implementation(libs.ktor.serialization.kotlinx.json)

    implementation(libs.exposed.core)
    implementation(libs.exposed.jdbc)
    implementation(libs.hikaricp)
    implementation(libs.flyway.core)
    implementation(libs.sqlite.jdbc)
    implementation(libs.argon2.jvm)
    implementation(libs.logback.classic)

    testImplementation(libs.ktor.server.test.host)
    testImplementation(libs.ktor.client.content.negotiation)
    testImplementation(libs.ktor.serialization.kotlinx.json)
    testImplementation(kotlin("test"))
    testImplementation(libs.kotlinx.coroutines.test)
}
