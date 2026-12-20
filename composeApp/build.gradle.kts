import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kotlin.compose)
}

kotlin {
    jvm("desktop") {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }
    androidTarget {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }
    @OptIn(ExperimentalWasmDsl::class)
    wasmJs {
        browser {
            commonWebpackConfig {
                outputFileName = "gympro-web.js"
            }
        }
        binaries.executable()
    }

    sourceSets {
        commonMain.dependencies {
            implementation(projects.shared.domain)
            implementation(projects.shared.data)
            implementation(compose.runtime)
            implementation(compose.foundation)
            implementation(compose.material3)
            implementation(compose.ui)
            implementation(compose.components.resources)
            implementation(libs.compose.material.icons.extended)
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.lifecycle.viewmodel.compose)
            implementation(libs.lifecycle.runtime.compose)
            implementation(libs.koin.core)
            implementation(libs.koin.compose)
            implementation(libs.koin.compose.viewmodel)
        }
        val desktopMain by getting {
            dependencies {
                implementation(compose.desktop.currentOs)
                implementation(libs.kotlinx.coroutines.swing)
            }
        }
        val desktopTest by getting {
            dependencies {
                implementation(libs.kotlinx.coroutines.test)
                implementation(libs.kotlinx.serialization.json)
                implementation(libs.ktor.client.cio)
                implementation(libs.room.runtime)
                implementation(libs.sqlite.bundled)
            }
        }
        androidMain.dependencies {
            implementation(libs.androidx.activity.compose)
            implementation(libs.androidx.core.ktx)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}

android {
    namespace = "com.gympro.app"
    compileSdk = 35

    sourceSets {
        getByName("debug") {
            manifest.srcFile("src/androidDebug/AndroidManifest.xml")
            res.srcDirs("src/androidDebug/res")
        }
    }

    defaultConfig {
        applicationId = "com.gympro.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 8
        versionName = "1.5.1"
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
    fun signingValue(name: String): String? =
        providers.environmentVariable(name).orElse(providers.gradleProperty(name)).orNull
            ?.takeIf { it.isNotBlank() }

    val keystore = signingValue("GYM_ANDROID_KEYSTORE_PATH")?.let { rootProject.file(it) }
    val keystorePassword = signingValue("GYM_ANDROID_KEYSTORE_PASSWORD")
    val releaseAlias = signingValue("GYM_ANDROID_KEY_ALIAS")
    val releasePassword = signingValue("GYM_ANDROID_KEY_PASSWORD")
    if (keystore?.isFile == true && keystorePassword != null && releaseAlias != null && releasePassword != null) {
        signingConfigs.create("release") {
            storeFile = keystore
            storePassword = keystorePassword
            keyAlias = releaseAlias
            keyPassword = releasePassword
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = signingConfigs.findByName("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

compose.desktop {
    application {
        mainClass = "com.gympro.app.MainKt"
        nativeDistributions {
            targetFormats(TargetFormat.Msi, TargetFormat.Exe)
            packageName = "GymProAdmin"
            packageVersion = "1.5.1"
            vendor = "GymPro"
            description = "مدیریت باشگاه بدنسازی (GymPro Admin)"
            modules(
                "java.instrument",
                "java.logging",
                "java.naming",
                "java.sql",
                "jdk.crypto.ec",
                "jdk.unsupported",
            )
            windows {
                menuGroup = "GymPro"
                shortcut = true
                perUserInstall = true
                dirChooser = true
                upgradeUuid = "8f4b2c7e-6d3a-4b1e-9c5f-2a8e4d7c1b90"
            }
        }
    }
}

tasks.withType<Test>().configureEach {
    listOf("gympro.e2e.url", "gympro.e2e.backupDir").forEach { prop ->
        System.getProperty(prop)?.takeIf { it.isNotBlank() }?.let { value ->
            systemProperty(prop, value)
        }
    }
    testLogging {
        events("passed", "skipped", "failed")
        showStandardStreams = true
    }
}
