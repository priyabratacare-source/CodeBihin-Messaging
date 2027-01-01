plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.gms.google-services")
}

android {
    namespace = "in.codebihin.messaging"
    compileSdk = 35

    defaultConfig {
        applicationId = "in.codebihin.messaging"
        minSdk = 23
        targetSdk = 34
        versionCode = 14
        versionName = "2.8.3"

        // Real-device ABI support only: 32-bit armeabi-v7a (Infinix Smart 6 HD / Android Go)
        // + 64-bit arm64-v8a (modern phones). Drops x86/x86_64 emulator libs to cut APK size sharply.
        ndk {
            abiFilters += listOf("armeabi-v7a", "arm64-v8a")
        }

        // Set via local.properties, Gradle property, or CI secret once Web OAuth Client ID is added in Firebase Console
        val webClientId = (project.findProperty("CODEBIHIN_WEB_CLIENT_ID") as String?) ?: ""
        buildConfigField("String", "GOOGLE_WEB_CLIENT_ID", "\"$webClientId\"")
        buildConfigField("String", "SUPPORT_EMAIL", "\"admin@codebihin.in\"")
        buildConfigField("String", "OWNER_PORTAL_URL", "\"https://owner.messaging.codebihin.in\"")
        buildConfigField("String", "SUPABASE_URL", "\"https://wfjwiezwzidjuggetowf.supabase.co\"")
        buildConfigField("String", "SUPABASE_PUBLISHABLE_KEY", "\"sb_publishable_76hxPZ2HxDJuQbRMiYJp1Q_7OxP3DCv\"")
    }

    val ksPath = System.getenv("CODEBIHIN_KEYSTORE_PATH")
    val ksPass = System.getenv("CODEBIHIN_KEYSTORE_PASS")
    val ksAlias = System.getenv("CODEBIHIN_KEY_ALIAS")
    val ksKeyPass = System.getenv("CODEBIHIN_KEY_PASS")
    val hasReleaseKs = !ksPath.isNullOrBlank() && file(ksPath).exists() && !ksPass.isNullOrBlank() && !ksAlias.isNullOrBlank() && !ksKeyPass.isNullOrBlank()

    signingConfigs {
        if (hasReleaseKs) {
            create("release") {
                storeFile = file(ksPath!!)
                storePassword = ksPass
                keyAlias = ksAlias
                keyPassword = ksKeyPass
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
            }
        }
        getByName("debug") {
            enableV1Signing = true
            enableV2Signing = true
        }
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            // Deterministic permanent release keystore from CI secrets; falls back to debug locally
            signingConfig = if (hasReleaseKs) signingConfigs.getByName("release") else signingConfigs.getByName("debug")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")

    // Coroutines + Firebase Play Services await()
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.9.0")

    // Firebase (100% free Spark mode — Auth, Firestore, FCM)
    implementation(platform("com.google.firebase:firebase-bom:33.7.0"))
    implementation("com.google.firebase:firebase-auth")
    implementation("com.google.firebase:firebase-firestore")
    implementation("com.google.firebase:firebase-messaging")

    // Android Credential Manager + Google Sign-In
    implementation("androidx.credentials:credentials:1.3.0")
    implementation("androidx.credentials:credentials-play-services-auth:1.3.0")
    implementation("com.google.android.libraries.identity.googleid:googleid:1.1.1")

    // Google Identity AuthorizationClient (narrow drive.file scope for user's own Drive)
    implementation("com.google.android.gms:play-services-auth:21.2.0")

    // WebRTC for real-time audio & video calling
    implementation("io.github.webrtc-sdk:android:125.6422.06")

    testImplementation("junit:junit:4.13.2")
    debugImplementation("androidx.compose.ui:ui-tooling")
}