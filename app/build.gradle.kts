plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.compose")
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
        versionCode = 25
        versionName = "2.2.8"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures { compose = true }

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
