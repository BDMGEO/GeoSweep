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

rootProject.name = "GeoSweep"

include(
    ":app",
    ":core-ogc",
    ":core-location",
    ":core-database",
    ":feature-map",
    ":feature-auto",
    ":feature-widget",
)
