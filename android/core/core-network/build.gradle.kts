plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

android {
    namespace = "com.holocall.network"
    compileSdk = 34

        defaultConfig {
            minSdk = 24
            // REST API lives on Vercel (serverless Nest + Neon). Render serves
            // ONLY the WebRTC signaling socket — pointing Retrofit at Render
            // made every auth request hang/fail on a sleeping service.
            buildConfigField("String", "API_BASE_URL", "\"https://holocall-backend.vercel.app/api/v1/\"")
            buildConfigField("String", "WS_SIGNALING_URL", "\"https://holocall-0968.onrender.com\"")
        }

        buildTypes {
            debug {
                buildConfigField("String", "API_BASE_URL", "\"https://holocall-backend.vercel.app/api/v1/\"")
                buildConfigField("String", "WS_SIGNALING_URL", "\"https://holocall-0968.onrender.com\"")
            }
        }

    buildFeatures {
        buildConfig = true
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
    // api() — not implementation(): HolocallApiClient's public surface returns
    // retrofit2.Response<T>, so every consumer (avatar-sdk, feature modules)
    // needs retrofit + okhttp on their compile classpath.
    api(libs.retrofit)
    api(libs.retrofit.converter.gson)
    api(libs.okhttp)
    implementation(libs.okhttp.logging)
    implementation(libs.coroutines.core)
    implementation(libs.coroutines.android)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.datastore.preferences)
    implementation(libs.timber)
}
