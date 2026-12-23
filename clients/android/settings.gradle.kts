pluginManagement {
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
plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // neiam-theme-android: the shader backgrounds.
        maven("https://gg.neiam.co/pkg/maven/neiam/neiam-theme-android")
    }
}

rootProject.name = "ApollosCribSmartspacer"
include(":app")
// The sibling that hands connections out: signs in, draws pairing QRs.
include(":introducer")
