// Top-level build file for HOLOCALL Android Application
plugins {
    id("com.android.application") version "8.2.0" apply false
    id("com.android.library") version "8.2.0" apply false
    id("org.jetbrains.kotlin.android") version "1.9.21" apply false
    id("com.google.dagger.hilt.android") version "2.50" apply false
    id("com.google.devtools.ksp") version "1.9.21-1.0.16" apply false
    id("com.google.gms.google-services") version "4.4.0" apply false
}

buildscript {
    repositories {
        google()
        mavenCentral()
    }
}

// NOTE: repositories are managed centrally in settings.gradle.kts
// (dependencyResolutionManagement, FAIL_ON_PROJECT_REPOS) — do NOT add
// project-level repositories here or Gradle aborts configuration.

// Compose version alignment (fixes device crash: NoSuchMethodError
// KeyframesSpec$KeyframeEntity.at from material3's CircularProgressIndicator —
// a material3 / animation-core mismatch). These constraints force the
// canonical matched pair in every module, regardless of what any library
// drags in transitively.
subprojects {
    dependencies {
        constraints {
            implementation("androidx.compose.animation:animation-core:1.6.7")
            implementation("androidx.compose.animation:animation:1.6.7")
            implementation("androidx.compose.material3:material3:1.2.1")
            implementation("androidx.compose.ui:ui:1.6.7")
            implementation("androidx.compose.foundation:foundation:1.6.7")
        }
    }
}

tasks.register("clean", Delete::class) {
    delete(rootProject.layout.buildDirectory)
}
