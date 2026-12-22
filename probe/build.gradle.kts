import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Sétappont próba-kliens: csak fejlesztéshez és teszteléshez, soha nem kerül kiadásba. Egy külön app, amely
// ugyanúgy hívja a pontszolgáltatót, ahogy a játékok fogják, ugyanazzal a kliensosztállyal (../client).
plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "hu.ulpifex.setapont.probe"

    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "hu.ulpifex.setapont.probe"
        minSdk = 24
        targetSdk = 36
        versionCode = 1
        versionName = "1.0.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    sourceSets {
        getByName("main") {
            // The exact file the games copy, so the tests cover what they get.
            kotlin.directories.add("../client")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.junit)
    // Only to align androidx.test's coroutines and annotation versions with the ones the app already uses.
    androidTestImplementation(libs.kotlinx.coroutines.android)
    androidTestImplementation(libs.androidx.core.ktx)
}
