plugins {
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.compose.multiplatform) apply false
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.room) apply false
    alias(libs.plugins.ktor) apply false
}

val kotlinVersion = libs.versions.kotlin.get()

subprojects {
    configurations.configureEach {
        if (name.contains("wasm", ignoreCase = true)) {
            resolutionStrategy.eachDependency {
                if (requested.group == "org.jetbrains.kotlin" && requested.name.startsWith("kotlin-stdlib")) {
                    useVersion(kotlinVersion)
                    because("Align kotlin-stdlib with locked Kotlin compiler version $kotlinVersion for wasmJs")
                }
            }
        }
    }
}
