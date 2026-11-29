// `-PcoreOnly` builds only the plain Kotlin module (no Android SDK, no Google Maven): handy to run its tests anywhere.
val coreOnly = providers.gradleProperty("coreOnly").isPresent

pluginManagement {
    repositories {
        if (!providers.gradleProperty("coreOnly").isPresent) google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        if (!providers.gradleProperty("coreOnly").isPresent) google()
        mavenCentral()
    }
}

rootProject.name = "Jade"

include(":core")
if (!coreOnly) include(":app")
