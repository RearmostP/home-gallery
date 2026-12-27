plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.rearmostp.homegallery.compose"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.rearmostp.homegallery.compose"
        minSdk = 26
        targetSdk = 34
        versionCode = 46
        versionName = "1.21.3"
        // ה-AAR של tsnet בנוי ל-arm64-v8a בלבד.
        ndk { abiFilters += "arm64-v8a" }
    }

    signingConfigs {
        create("release") {
            // מפתח debug משותף עם גרסת ה-WebView, כדי שעדכונים יותקנו מעל.
            storeFile = file("../debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("release")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
    packaging {
        resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.09.02")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("androidx.work:work-runtime-ktx:2.9.0")
    // צומת Tailscale מוטמע (tsnet): AAR בנוי + קוד Kotlin של הספרייה
    // תחת src/main/java/dev/tsnetandroid (הועתק מ-tsnet-android/android;
    // מודול ספרייה עם AAR מקומי נכשל ב-AGP 8.5, לכן הכול בתוך ה-app).
    implementation(files("libs/tsnetandroid.aar"))
}
