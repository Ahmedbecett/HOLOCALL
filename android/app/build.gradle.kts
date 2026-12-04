plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
    // FCM push is live: android/app/google-services.json (project holocall-d288b) is committed.
    id("com.google.gms.google-services")
}

android {
    namespace = "com.holocall.app"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.holocall.app"
        minSdk = 24  // Android 7.0+ — broadest device coverage (fixes "app not compatible")
        targetSdk = 34
        versionCode = 24
        versionName = "1.6.1"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        vectorDrawables {
            useSupportLibrary = true
        }

        // API Configuration
        // Live backend: Render free instance (auto-deploys from main).
        // Local dev alternative: http://10.0.2.2:3000/api/v1/ (emulator)
        buildConfigField("String", "API_BASE_URL", "\"https://holocall-backend.vercel.app/api/v1/\"")
        buildConfigField("String", "STUN_SERVER", "\"stun:stun.l.google.com:19302\"")
        // Socket.IO signaling (namespace /signaling is joined by the client)
        buildConfigField("String", "WS_SIGNALING_URL", "\"https://holocall-0968.onrender.com\"")
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
            buildConfigField("String", "API_BASE_URL", "\"https://holocall-backend.vercel.app/api/v1/\"")
            buildConfigField("String", "WS_SIGNALING_URL", "\"https://holocall-0968.onrender.com\"")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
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

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.7"
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    // Per-ABI splits + universal: the release publishes SMALL per-device
    // APKs (~45MB — reliable to download on weak connections) AND the
    // universal (~94MB) as a fallback. The user's device (ITEL A665L) is
    // arm64-v8a per its crash report, so it grabs HOLOCALL-arm64.apk.
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64")
            isUniversalApk = true
        }
    }
}

dependencies {
    // Project modules
    implementation(project(":core:core-network"))
    implementation(project(":core:core-database"))
    implementation(project(":core:core-design"))
    implementation(project(":core:core-common"))
    implementation(project(":feature:feature-auth"))
    implementation(project(":feature:feature-home"))
    implementation(project(":feature:feature-contacts"))
    implementation(project(":feature:feature-calls"))
    implementation(project(":feature:feature-messages"))
    implementation(project(":feature:feature-profile"))
    implementation(project(":feature:feature-settings"))
    implementation(project(":feature:feature-ai"))
    implementation(project(":avatar-sdk"))

    // MediaPipe Tasks Vision (Apache-2.0) — SelfieSegmenter for Holographic Presence (Phase C).
    implementation(libs.mediapipe.tasks.vision)

    // ARCore (Google, free) — AR Holographic Presence: plane detection,
    // anchors, instant placement, depth (Phase C).
    implementation(libs.ar.core)

    // AndroidX Core
    implementation(libs.core.ktx)
    implementation(libs.lifecycle.runtime.ktx)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.activity.compose)

    // Compose
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
    implementation(libs.compose.animation)
    implementation(libs.compose.foundation)

    // Navigation
    implementation(libs.navigation.compose)

    // Hilt
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.hilt.navigation.compose)

    // Image Loading
    implementation(libs.coil.compose)

    // Permissions
    implementation(libs.accompanist.permissions)

    // Logging
    // Phase B2: on-device face tracking feeds the peer hologram (head yaw/roll + smile)
    implementation(libs.mlkit.face)
    implementation(libs.timber)

    // Firebase Cloud Messaging (push notifications)
    // google-services.json is committed + the google-services plugin is applied,
    // so incoming-call pushes work out of the box (project holocall-d288b).
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.messaging)

    // Direct HTTP for device token registration from the FCM service
    implementation(libs.okhttp)

    // A2 real depth: TensorFlow Lite (MiDaS Small runs on-device, NNAPI -> CPU)
    implementation(libs.tensorflow.lite)

    // WebRTC peer connections (org.webrtc namespace via stream-webrtc-android)
    implementation(libs.webrtc)

    // Socket.IO signaling client (backend gateway is Socket.IO v4)
    implementation(libs.socket.io.client)

    // Testing
    testImplementation(libs.junit)
    testImplementation(libs.mockk)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.turbine)
    androidTestImplementation(libs.junit.ext)
    androidTestImplementation(libs.espresso.core)
    debugImplementation(libs.compose.ui.tooling)
}
