plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.chaquopy)
}

android {
    namespace = "app.radiolab"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "app.radiolab.edu"
        minSdk = 26
        targetSdk = 36
        versionCode = 8
        versionName = "2.5.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Every architecture carries its own copy of Python and its packages: published APKs hold one, chosen with -Pabi.
        ndk { abiFilters += (findProperty("abi") as String? ?: "arm64-v8a,x86_64").split(",") }
    }

    signingConfigs {
        // Public test key, the same for every build, so a new version installs
        // over the previous one. Do not use it to publish the app in a store.
        getByName("debug") {
            storeFile = rootProject.file("signing/debug.keystore")
            storePassword = "android"
            keyAlias = "radiolab-debug"
            keyPassword = "android"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    // The tests run on the kind of build that is published: a debuggable one starts and draws more slowly.
    testBuildType = "release"

    // Simulated devices, shared with the tests of the core.
    for (tests in listOf("test", "androidTest")) sourceSets.named(tests) { kotlin.directories += "../core/src/simulated/kotlin" }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    // No dependency list encrypted for Google Play inside the APK.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    lint {
        abortOnError = true
        warningsAsErrors = false
    }
}

chaquopy {
    defaultConfig {
        // The newest Python with SciPy, pandas and Matplotlib built for Android: see ARCHITECTURE.md.
        version = "3.10"
        pip { install("-r", "../python/requirements.txt") }
    }
    sourceSets { getByName("main") { srcDir("../python/src") } }
}

dependencies {
    implementation(project(":core"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.viewmodel)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.sora.editor)
    ksp(libs.androidx.room.compiler)

    testImplementation(libs.junit)

    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.androidx.test.runner)
    // An empty activity for the tests of single screens. It has to be inside the app, so only builds made for the tests carry it.
    if (hasProperty("uiTests")) releaseImplementation(libs.compose.ui.test.manifest)
}
