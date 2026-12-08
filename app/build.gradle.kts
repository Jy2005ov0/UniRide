plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "my.edu.utar.uniride"
    compileSdk = 34

    defaultConfig {
        applicationId = "my.edu.utar.uniride"
        minSdk = 26
        targetSdk = 34
        versionCode = 13
        versionName = "1.3.0"

        // Supabase project (set in gradle.properties). Left empty, the app keeps everything on the phone only.
        val supabaseUrl = (findProperty("uniride.supabaseUrl") as String?).orEmpty().trim().trimEnd('/')
        val supabaseKey = (findProperty("uniride.supabaseKey") as String?).orEmpty().trim()
        buildConfigField("String", "SUPABASE_URL", "\"$supabaseUrl\"")
        buildConfigField("String", "SUPABASE_KEY", "\"$supabaseKey\"")
    }

    buildFeatures {
        buildConfig = true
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
}

dependencies {
    // OpenStreetMap map view (free, no API key). Everything else uses the Android framework only.
    implementation("org.osmdroid:osmdroid-android:6.1.18")
}
