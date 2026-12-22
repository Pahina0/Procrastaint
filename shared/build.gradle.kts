import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidLibrary)
    alias(libs.plugins.room)
    alias(libs.plugins.ksp)
    alias(libs.plugins.ktorfit)
    alias(libs.plugins.serialization)
    alias(libs.plugins.aboutLibraries)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.composeMultiplatform)
}

kotlin {
    compilerOptions {
        // expect/actual classes are Beta; Room's generated database constructor needs them
        freeCompilerArgs.add("-Xexpect-actual-classes")
    }

    androidTarget {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_11)
        }
    }

    listOf(
        iosArm64(),
        iosSimulatorArm64()
    ).forEach { iosTarget ->
        iosTarget.binaries.framework {
            baseName = "shared"
            isStatic = true
            // Required when using NativeSQLiteDriver
            linkerOpts.add("-lsqlite3")
        }
    }
    sourceSets {
        commonMain.dependencies {
            // put your multiplatform dependencies here
            implementation(project.dependencies.platform(libs.koin.bom))
            implementation(libs.insert.koin.koin.core)
            implementation(libs.koin.core)

            // db
            implementation(libs.androidx.room.runtime)
            implementation(libs.androidx.sqlite.bundled)

            implementation(libs.kwhen)

            implementation(libs.kotlinx.datetime)

            // preferences
            implementation(libs.androidx.datastore.preferences)
            implementation(libs.androidx.datastore)

            implementation(libs.ktorfit.lib)
            implementation(libs.ktorfit.converters.flow)
            implementation(libs.ktor.client.content.negotiation)
            implementation(libs.ktor.serialization.kotlinx.json)
            implementation(libs.ktor.client.auth)
            implementation(libs.ktor.client.logging)
            implementation(libs.kotlinx.serialization.json)
            implementation(libs.compose.mp.runtime)
            api(libs.compose.mp.components.resources)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.ktor.client.mock)
        }
        iosMain.dependencies {
            implementation(libs.kotlinx.datetime)
        }
    }

    tasks.register("testClasses")
}

android {
    namespace = "ap.panini.procrastaint"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }
    defaultConfig {
        minSdk = 24

        val localProperties = Properties().apply {
            val localPropertiesFile = rootProject.file("local.properties")
            if (localPropertiesFile.exists()) {
                localPropertiesFile.inputStream().use { load(it) }
            }
        }

        val googleClientId: String = System.getenv("GOOGLE_CLIENT_ID")
            ?: System.getenv("ANDROID_CLIENT_ID")
            ?: localProperties.getProperty("GOOGLE_CLIENT_ID")
            ?: localProperties.getProperty("google.client.id")
            ?: (findProperty("GOOGLE_CLIENT_ID") as? String)
            ?: (findProperty("google.client.id") as? String)
            ?: "YOUR_GENERATED_CLIENT_ID"

        resValue("string", "android_client_id", googleClientId)
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    dependencies {
    }
}

dependencies {
    implementation(libs.androidx.sqlite.bundled.android)
    add("kspAndroid", libs.androidx.room.compiler)
    add("kspIosSimulatorArm64", libs.androidx.room.compiler)
    add("kspIosArm64", libs.androidx.room.compiler)
}

room {
    schemaDirectory("$projectDir/schemas")
}

compose.resources {
    publicResClass = true
    packageOfResClass = "ap.panini.procrastaint.resources"
    generateResClass = always
}
