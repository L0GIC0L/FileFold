plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.roborazzi)
}

android {
    namespace = "io.github.l0gic0l.filefold"
    // Compose 1.13 needs the Android 17 QPR2 SDK (37.2) to compile against; this changes
    // nothing about which devices the app runs on.
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "io.github.l0gic0l.filefold"
        minSdk = 30
        targetSdk = 37
        versionCode = 12
        versionName = "1.11.0"
        manifestPlaceholders["label"] = "FileFold"
    }

    signingConfigs {
        // A development key kept in the repository, so every build, local or from CI, is signed
        // the same way and installs over the previous one. It is not a secret and protects
        // nothing: create a private key and use it here before publishing to an app store.
        create("dev") {
            storeFile = file("signing/dev.keystore")
            storePassword = "filefold-dev"
            keyAlias = "filefold"
            keyPassword = "filefold-dev"
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("dev")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("dev")
            // "-PidSuffix=.test" makes a copy that installs beside the released one, with data of its own. Tritomite only
            // answers apps signed like itself, so with "-PtestKey=<file>" the copy gets the key of Tritomite's test build.
            providers.gradleProperty("idSuffix").orNull?.let { applicationIdSuffix = it; manifestPlaceholders["label"] = "FileFold test" }
            providers.gradleProperty("testKey").orNull?.let { signingConfig = signingConfigs.getByName("debug") { storeFile = file(it) } }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        // For the screen tests.
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            // Android always stores file names as UTF-8. Match that on build
            // machines whose default locale is plain ASCII.
            it.environment("LC_ALL", "C.UTF-8")
            // Several test classes at once: the network ones spend most of their time waiting.
            it.maxParallelForks = 3
        }
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1,DEPENDENCIES,LICENSE*,NOTICE*}"
            // Bouncy Castle and JSch ship Java 9+ variants of some classes; Android uses the base ones.
            excludes += "/META-INF/versions/**"
            // Data for Bouncy Castle's post-quantum signatures and certificate path messages; smbj uses neither.
            excludes += "/org/bouncycastle/**/*.properties"
        }
    }
}

roborazzi {
    outputDir.set(file("src/test/screenshots"))
}

dependencies {
    implementation(project(":tritomite"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.window)
    implementation(libs.androidx.datastore.preferences)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.extended)
    implementation(libs.compose.adaptive)
    implementation(libs.compose.adaptive.layout)
    implementation(libs.compose.adaptive.navigation)
    debugImplementation(libs.compose.ui.tooling)

    implementation(libs.coil.compose)
    // Frames of videos as thumbnails.
    implementation(libs.coil.video)

    implementation(libs.commons.compress)
    implementation(libs.xz)
    implementation(libs.junrar)
    // Password-protected ZIP files, which Commons Compress cannot read or write.
    implementation(libs.zip4j)
    // Google's Material colour maths (Kotlin port): tonal palettes and harmonised colours.
    implementation(libs.material.color.utilities)

    // Network drives: SMB 2/3 (Windows shares and NAS boxes), SFTP over SSH, and FTP/FTPS.
    implementation(libs.smbj)
    implementation(libs.jsch)
    implementation(libs.commons.net)

    testImplementation(libs.junit)
    // Screen tests, on Android's own classes without a phone.
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    debugImplementation(libs.compose.ui.test.manifest)
    // Real SFTP and FTP servers run inside the tests, so the network code is tested end to end.
    testImplementation(libs.sshd.sftp)
    testImplementation(libs.ftpserver.core)
}
