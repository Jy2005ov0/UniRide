plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Push messages (Firebase Cloud Messaging) need app/google-services.json from the Firebase console.
// Without that file the app still builds; it just finds cancellations by checking every 15 minutes.
if (file("google-services.json").exists()) apply(plugin = "com.google.gms.google-services")

android {
    namespace = "my.edu.utar.uniride"
    compileSdk = 34

    defaultConfig {
        applicationId = "my.edu.utar.uniride"
        minSdk = 26
        targetSdk = 34
        versionCode = 16
        versionName = "1.3.3"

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
    // OpenStreetMap map view (free, no API key). Firebase is only used for push messages.
    implementation("org.osmdroid:osmdroid-android:6.1.18")
    // Push messages, so a passenger hears about a cancelled ride within seconds.
    implementation(platform("com.google.firebase:firebase-bom:33.1.2"))
    implementation("com.google.firebase:firebase-messaging")
}
