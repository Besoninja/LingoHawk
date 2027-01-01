pluginManagement {
    includeBuild("build-logic")
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // sherpa-onnx publishes its Android library only as a GitHub release file. Only this one
        // module may come from there, and its checksum is pinned like every other.
        exclusiveContent {
            forRepository {
                ivy("https://github.com/k2-fsa/sherpa-onnx/releases/download/") {
                    name = "sherpaOnnxReleases"
                    patternLayout { artifact("v[revision]/[module]-[revision].[ext]") }
                    metadataSources { artifact() }
                }
            }
            filter { includeModule("com.k2fsa", "sherpa-onnx") }
        }
    }
}

apply(from = "gradle/patched-build-tools.settings.gradle.kts")

rootProject.name = "lingohawk"

enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")

include(":core:model")
include(":core:domain")
include(":core:data")
include(":core:translation")
include(":core:translation-mlkit")
include(":core:speech-sherpa")
include(":core:designsystem")
include(":feature:translate")
include(":translator")
