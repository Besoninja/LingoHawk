dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
    versionCatalogs {
        create("libs") { from(files("../gradle/libs.versions.toml")) }
    }
}

apply(from = "../gradle/patched-build-tools.settings.gradle.kts")

rootProject.name = "build-logic"
include(":convention")
