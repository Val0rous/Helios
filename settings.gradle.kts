import java.util.Properties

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

val secretsProperties = Properties().apply {
    val secretsFile = File(rootDir, "secrets.properties")
    if (secretsFile.isFile) {
        secretsFile.inputStream().use { load(it) }
    }
}

val mapboxDownloadsToken: String = secretsProperties
    .getProperty("MAPBOX_DOWNLOADS_TOKEN")
    ?.trim()
    ?.takeIf { it.isNotEmpty() }
    ?: providers.gradleProperty("MAPBOX_DOWNLOADS_TOKEN").getOrElse("")

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
//        maven { url = java.net.URI("https://jitpack.io") }
        maven {
            url = uri("https://api.mapbox.com/downloads/v2/releases/maven")
            credentials {
                username = "mapbox"
                // Loaded from secrets.properties (fallback: Gradle property)
                password = mapboxDownloadsToken
            }
            authentication {
                create<BasicAuthentication>("basic")
            }
        }
    }
}

rootProject.name = "Helios"
include(":app")
