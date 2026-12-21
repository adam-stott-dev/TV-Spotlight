plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

import java.util.Properties

// Version comes from CI (run number) so every release on main updates in place.
val buildNumber = (System.getenv("BUILD_NUMBER") ?: "1").toInt()

// TMDB key: from the TMDB_KEY environment variable (CI secret) or tmdb.key in local.properties.
// Never committed. The app copies it into its settings, where it can be changed.
val localProps = Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}
val tmdbKey = (System.getenv("TMDB_KEY") ?: localProps.getProperty("tmdb.key") ?: "").trim()

android {
    namespace = "io.github.adamstottdev.tvspotlight"
    compileSdk = 35

    defaultConfig {
        applicationId = "io.github.adamstottdev.tvspotlight"
        minSdk = 26
        targetSdk = 35
        versionCode = buildNumber
        versionName = "0.1.$buildNumber"

        buildConfigField("boolean", "FILMS_AND_TV", "true")
        buildConfigField("String", "TMDB_KEY", "\"$tmdbKey\"")
    }

    signingConfigs {
        create("release") {
            val ks = System.getenv("SIGNING_KEYSTORE_PATH")
            if (ks != null) {
                storeFile = file(ks)
                storePassword = System.getenv("SIGNING_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("SIGNING_KEY_ALIAS")
                keyPassword = System.getenv("SIGNING_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = if (System.getenv("SIGNING_KEYSTORE_PATH") != null) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        buildConfig = true
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("androidx.preference:preference-ktx:1.2.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("io.github.adam-stott-dev:android-app-auto-update:1.1.1")
    // Talks to the TV's own adb (network debugging) to open settings Android hides from apps.
    implementation("dev.mobile:dadb:2.0.0")

    testImplementation("junit:junit:4.13.2")
}
