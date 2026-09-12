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

rootProject.name = "PaceWatch"

include(":app", ":core", ":backup", ":phone")

// Release acceptance owns its test dependencies and runs outside the optimized app.
if (providers.gradleProperty("releaseAcceptance").isPresent) include(":release-probe")
