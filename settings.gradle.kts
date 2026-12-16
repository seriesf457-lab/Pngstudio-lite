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
        // O LiveKit usa uma dependência hospedada no JitPack
        maven("https://jitpack.io")
    }
}

rootProject.name = "PngTuberFlutuante"
include(":app")
