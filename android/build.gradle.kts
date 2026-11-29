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
//
// Compose version alignment: every module imports compose-bom (libs.versions.toml),
// which is the official alignment mechanism for ui/animation/material3 —
// it fixes the device crash "NoSuchMethodError KeyframesSpec$KeyframeEntity.at"
// (material3 vs animation-core mismatch from BOM 2024.01.00). Cross-project
// constraint blocks are intentionally NOT used here: generated configuration
// accessors don't exist in the root script scope.

tasks.register("clean", Delete::class) {
    delete(rootProject.layout.buildDirectory)
}
