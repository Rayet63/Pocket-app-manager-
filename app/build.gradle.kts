import java.io.File
import java.io.FileInputStream
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.compose")
}

// Release signing lives outside the repository so the keystore and password never reach Git.
// Create ~/.keys/pocket-keystore.properties (or copy the sample) to enable release signing.
val signingPropertiesFile = File(System.getProperty("user.home"), ".keys/pocket-keystore.properties")
val signingProperties = Properties().apply {
    if (signingPropertiesFile.exists()) {
        FileInputStream(signingPropertiesFile).use { load(it) }
    }
}

android {
    namespace = "dev.antigem.appmanager"
    compileSdk = 37
    buildToolsVersion = "36.0.0"
    packaging {
        resources.excludes += listOf("META-INF/LICENSE.md", "META-INF/NOTICE.md", "org/bouncycastle/pqc/**", "org/bouncycastle/x509/CertPathReviewerMessages*")
    }

    defaultConfig {
        applicationId = "dev.antigem.appmanager"
        minSdk = 26
        targetSdk = 35
        versionCode = 28
        versionName = "2.2.9"
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures { compose = true }

    signingConfigs {
        if (signingPropertiesFile.exists()) {
            create("release") {
                storeFile = File(signingProperties.getProperty("storeFile"))
                storePassword = signingProperties.getProperty("storePassword")
                keyAlias = signingProperties.getProperty("keyAlias")
                keyPassword = signingProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            // Falls back to the debug key for local builds on machines without the release key.
            signingConfig = if (signingPropertiesFile.exists()) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }

}

dependencies {
    implementation("org.jetbrains.compose.runtime:runtime:1.11.1")
    implementation("org.jetbrains.compose.ui:ui:1.11.1")
    implementation("org.jetbrains.compose.foundation:foundation:1.11.1")
    implementation("org.jetbrains.compose.material3:material3:1.9.0")
    implementation("org.jetbrains.compose.components:components-ui-tooling-preview:1.11.1")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.core:core-ktx:1.19.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
    implementation("com.github.MuntashirAkon:libadb-android:3.1.1")
    // libadb reflectively looks up Conscrypt's TLS exporter. Android 17's
    // platform provider no longer exposes the signature libadb expects.
    implementation("org.conscrypt:conscrypt-android:2.7.0")
    implementation("org.bouncycastle:bcpkix-jdk15to18:1.81")
    debugImplementation("org.jetbrains.compose.ui:ui-tooling:1.11.1")
}
