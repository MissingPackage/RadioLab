plugins {
    alias(libs.plugins.kotlin.jvm)
}

// Maths and protocols: pure Kotlin, no Android, so the tests run in moments on the JVM.
kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

// Simulated devices, shared with the tests that run on the phone.
sourceSets { test { kotlin.srcDir("src/simulated/kotlin") } }

dependencies {
    testImplementation(libs.junit)
}
