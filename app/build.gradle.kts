import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// 和风天气凭据只放在 local.properties，不进源码、不参与同步。
val localProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

android {
    namespace = "com.he.launcher"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.he.launcher"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"

        buildConfigField(
            "String",
            "QWEATHER_HOST",
            "\"${localProperties.getProperty("qweather.host") ?: ""}\"",
        )
        buildConfigField(
            "String",
            "QWEATHER_KEY",
            "\"${localProperties.getProperty("qweather.key") ?: ""}\"",
        )
        // 天气位置：经度,纬度；留空回退到北京。真实位置只放 local.properties，不进仓库。
        buildConfigField(
            "String",
            "QWEATHER_LOCATION",
            "\"${localProperties.getProperty("qweather.location") ?: "116.41,39.92"}\"",
        )
        buildConfigField(
            "String",
            "QWEATHER_PLACE",
            "\"${localProperties.getProperty("qweather.place") ?: "北京"}\"",
        )
    }

    buildTypes {
        release {
            isMinifyEnabled = false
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
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation(platform("androidx.compose:compose-bom:2024.10.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
}
