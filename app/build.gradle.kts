plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "net.thirteenpoints.tapertv"
    compileSdk = 34

    defaultConfig {
        applicationId = "net.thirteenpoints.tapertv"
        minSdk = 23
        targetSdk = 34
        // CI run number, so every build installs over the last one.
        versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionName = "0.1." + (System.getenv("GITHUB_RUN_NUMBER") ?: "0")
    }

    signingConfigs {
        // One shared key checked into the repo so CI builds can update each other
        // on the TV. Sideload-only; swap for a real key before any store release.
        create("shared") {
            storeFile = rootProject.file("signing/taper-tv-debug.jks")
            storePassword = "tapertv"
            keyAlias = "tapertv"
            keyPassword = "tapertv"
        }
    }

    buildTypes {
        // CI builds this type (the workflow runs assembleDebug), so it is what every TV runs. It is set
        // up like a release: not debuggable, and shrunk and optimized by R8. A debuggable, unoptimized
        // Compose app runs several times slower, which a TV box's small CPU feels on every key press.
        getByName("debug") {
            isDebuggable = false
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("shared")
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
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.09.03"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("androidx.media3:media3-exoplayer:1.4.1")
    implementation("androidx.media3:media3-session:1.4.1")
    // The Recently Played row on the TV's home screen.
    implementation("androidx.tvprovider:tvprovider:1.0.0")
}
