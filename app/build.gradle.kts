plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.dolcenoia.launcher"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.dolcenoia.launcher"
        minSdk = 28          // lock-task features need Android 9+
        targetSdk = 35
        versionCode = 1
        versionName = "0.1"
        // Developer testing only: ./gradlew -PkeepAdbWhileLocked=true ... leaves USB debugging usable
        // during lockdown. Never ship a build with this on: adb can end lock-task mode.
        val keepAdb = (project.findProperty("keepAdbWhileLocked") as String?)?.toBoolean() ?: false
        buildConfigField("boolean", "KEEP_ADB_WHILE_LOCKED", keepAdb.toString())
    }
    buildTypes {
        release { isMinifyEnabled = false }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true; buildConfig = true }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.10.01")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material:material-icons-extended")

    testImplementation("junit:junit:4.13.2")
}
