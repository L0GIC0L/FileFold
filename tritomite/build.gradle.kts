plugins {
    alias(libs.plugins.android.library)
}

// The apps carry copies of these sources, so there is nothing here but Kotlin, coroutines and Android.
android {
    namespace = "com.l0gic0l.tritomite.client"
    compileSdk = 37
    defaultConfig { minSdk = 26 }
    buildFeatures { aidl = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    api(libs.kotlinx.coroutines.android)
}
