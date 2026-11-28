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
            minSdk = 26
            buildConfigField("String", "API_BASE_URL", "\"https://holocall-0968.onrender.com/api/v1/\"")
            buildConfigField("String", "WS_SIGNALING_URL", "\"https://holocall-0968.onrender.com\"")
        }

        buildTypes {
            debug {
                buildConfigField("String", "API_BASE_URL", "\"https://holocall-0968.onrender.com/api/v1/\"")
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
    implementation(libs.retrofit)
    implementation(libs.retrofit.converter.gson)
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging)
    implementation(libs.coroutines.core)
    implementation(libs.coroutines.android)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.datastore.preferences)
    implementation(libs.timber)
}
