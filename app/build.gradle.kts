import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.baselineprofile)
}

// Optional: create keystore.properties (see README) to sign with your own key. It is ignored by git.
val signing = Properties().apply { rootProject.file("keystore.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) } }

android {
    namespace = "com.uxlancher.launcher"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        applicationId = "com.uxlancher.launcher"
        minSdk = 26
        targetSdk = 36
        versionCode = 3
        versionName = "1.2.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    flavorDimensions += "store"
    productFlavors {
        create("full") { dimension = "store"; versionNameSuffix = "-full" }
        create("play") { dimension = "store" }
    }
    signingConfigs { if (signing.isNotEmpty()) create("own") { storeFile = rootProject.file(signing.getProperty("storeFile")); storePassword = signing.getProperty("storePassword"); keyAlias = signing.getProperty("keyAlias"); keyPassword = signing.getProperty("keyPassword") } }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Without your own key the build is signed with the local debug key, which is enough to sideload it.
            signingConfig = signingConfigs.findByName("own") ?: signingConfigs.getByName("debug")
        }
    }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    // The on-device model library ships native code for these two only.
    defaultConfig { ndk { abiFilters += listOf("arm64-v8a", "x86_64") } }
    packaging { resources.excludes += setOf("META-INF/{AL2.0,LGPL2.1}", "META-INF/versions/9/previous-compilation-data.bin") }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        // Draw through the hardware pipeline, so that screenshots contain blur and shaders.
        unitTests.all { it.systemProperty("robolectric.pixelCopyRenderMode", "hardware"); it.systemProperty("roborazzi.test.record", "true"); it.maxHeapSize = "2g" }
    }
    lint { warningsAsErrors = false; abortOnError = true; checkDependencies = true; baseline = null }
}

// One measured profile serves both flavors.
baselineProfile { mergeIntoMain = true }

dependencies {
    implementation(project(":core"))
    implementation(project(":design"))
    implementation(project(":gestures"))
    implementation(project(":widgets"))
    implementation(project(":layouts"))
    implementation(project(":search"))
    implementation(project(":ai"))
    implementation(project(":settings"))
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.compose)
    implementation(libs.profileinstaller)
    implementation(libs.room.runtime)
    baselineProfile(project(":baselineprofile"))
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.compose.test.junit4)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    debugImplementation(libs.compose.test.manifest)
    androidTestImplementation(libs.compose.test.junit4)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.uiautomator)
}
