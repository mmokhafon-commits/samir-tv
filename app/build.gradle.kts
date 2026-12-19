
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.samir.tv"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.samir.tv"
        minSdk = 23
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    val media3Version = "1.11.1"

    implementation(
        "androidx.media3:media3-exoplayer:$media3Version"
    )

    implementation(
        "androidx.media3:media3-exoplayer-hls:$media3Version"
    )

    implementation(
        "androidx.media3:media3-ui:$media3Version"
    )
}
