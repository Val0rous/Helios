import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.google.android.secrets)
}

val localSecrets = Properties().apply {
    val file = rootProject.file("secrets.properties")
    if (file.isFile) {
        file.inputStream().use { load(it) }
    }
}

fun secretProp(name: String): String =
    localSecrets.getProperty(name)?.trim()?.removeSurrounding("\"") ?: ""

fun escapeBuildConfigString(value: String): String =
    value.replace("\\", "\\\\").replace("\"", "\\\"")

secrets {
    propertiesFileName = "secrets.properties"
    // Never compile build-time, non-Android, server-side, or debug-only tokens into every BuildConfig
    ignoreList.add("MAPBOX_DOWNLOADS_TOKEN")
    ignoreList.add("MAPBOX_PUBLIC_TOKEN")
    ignoreList.add("WEATHER_API_KEY")
    ignoreList.add("MAPS_API_KEY_IOS")
    ignoreList.add("CLOUDFLARE_WORKER_URL")
    ignoreList.add("CLOUDFLARE_DEV_APP_SECRET")
    ignoreList.add("HELIOS_WORKER_URL")
    ignoreList.add("HELIOS_WORKER_DEV_SECRET")
    ignoreList.add("PLAY_CLOUD_PROJECT_NUMBER")
}

android {
    namespace = "com.ephemeris.helios"
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "com.ephemeris.helios"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        buildConfigField(
            "String",
            "HELIOS_WORKER_URL",
            "\"${escapeBuildConfigString(secretProp("CLOUDFLARE_WORKER_URL").ifEmpty { secretProp("HELIOS_WORKER_URL") })}\""
        )
        buildConfigField(
            "long",
            "PLAY_CLOUD_PROJECT_NUMBER",
            "${secretProp("PLAY_CLOUD_PROJECT_NUMBER").toLongOrNull() ?: 0L}L"
        )
    }

    buildTypes {
        debug {
            // Debug-only shared secret for sideloaded local builds (never present in release APKs)
            buildConfigField(
                "String",
                "HELIOS_WORKER_DEV_SECRET",
                "\"${escapeBuildConfigString(secretProp("CLOUDFLARE_DEV_APP_SECRET").ifEmpty { secretProp("HELIOS_WORKER_DEV_SECRET") })}\""
            )
        }
        release {
            buildConfigField("String", "HELIOS_WORKER_DEV_SECRET", "\"\"")
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    sourceSets {
        getByName("main") {
            // Original Helios weather icon pack
            res.directories.add("src/main/res-weather/helios")
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material3.adaptive.navigation.suite)
    implementation(libs.google.material)
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    implementation(libs.bundles.navigation)
    implementation(libs.androidx.navigationevent)
    implementation(libs.androidx.navigationevent.compose)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.bundles.gpsmaps)
    implementation(libs.play.integrity)
    implementation(libs.material.icons.extended)
    implementation(libs.bundles.mapbox)
    implementation(libs.bundles.camerax)
    implementation(libs.okhttp)
    implementation(platform(libs.koin.bom))
    implementation(libs.koin.android)
    implementation(libs.koin.androidx.compose)
    // Optional: include if you inject ViewModels scoped to Navigation Compose graphs
    implementation(libs.koin.androidx.compose.navigation)
}