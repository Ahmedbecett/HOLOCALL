pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "HOLOCALL"

include(":app")
include(":core:core-network")
include(":core:core-database")
include(":core:core-design")
include(":core:core-common")
include(":feature:feature-auth")
include(":feature:feature-home")
include(":feature:feature-contacts")
include(":feature:feature-calls")
include(":feature:feature-messages")
include(":feature:feature-profile")
include(":feature:feature-settings")
include(":feature:feature-ai")
include(":avatar-sdk")
