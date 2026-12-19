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

rootProject.name = "bio-morse"

include(":app")
include(":core:morse_codec")
include(":core:audio_scheduler")
include(":core:audio_listener")
include(":core:channel")