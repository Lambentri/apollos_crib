plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Versioned as :app is (app/build.gradle.kts has the why): the CI run number,
// and the tag's version or a timestamped dev one.
val buildTimestamp: Long =
    (System.getenv("SOURCE_DATE_EPOCH") ?: System.getenv("BUILD_TIMESTAMP"))
        ?.toLongOrNull()
        ?: (System.currentTimeMillis() / 1000)

android {
    namespace = "io.neiam.apolloscrib.introducer"
    compileSdk {
        version = release(36) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "io.neiam.apolloscrib.introducer"
        minSdk = 31
        targetSdk = 36
        versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "").toIntOrNull() ?: 1
        versionName = System.getenv("RELEASE_VERSION")?.takeIf { it.isNotBlank() }
            ?: "0.1.0-dev-$buildTimestamp"

        // The server a fresh install offers; any other can be typed in.
        buildConfigField("String", "DEFAULT_SERVER", "\"https://ac.neiam.org\"")
        // Where a phone without Apollo's Crib on it gets it.
        buildConfigField(
            "String", "INSTALL_URL", "\"https://gg.neiam.co/r/neiam/apollos_crib/packages\""
        )
    }

    buildTypes {
        release {
            optimization {
                enable = false
            }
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
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all { test ->
                // Google's mirror, as in :app: Maven Central answers CI with 429s.
                test.systemProperty(
                    "robolectric.dependency.repo.url",
                    "https://maven-central.storage-download.googleapis.com/maven2",
                )
                test.systemProperty("robolectric.dependency.repo.id", "google-central-mirror")
                // Pictures, not checks: only with -Pscreenshots, as in :app.
                if (project.hasProperty("screenshots")) {
                    test.systemProperty("robolectric.graphicsMode", "NATIVE")
                    test.systemProperty("robolectric.pixelCopyRenderMode", "hardware")
                    test.systemProperty("roborazzi.test.record", "true")
                    test.filter.includeTestsMatching("*.Screenshots")
                } else {
                    test.exclude("**/Screenshots*")
                }
            }
        }
    }
    lint {
        // As in :app: packaging, not a review gate.
        checkReleaseBuilds = false
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.browser)
    implementation(libs.zxing.core)
    // The palettes and B612, through the backdrop library as :app has them.
    implementation("org.neiam:neiam-backdrop:0.3.1")

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    // The ComponentActivity the Compose test rule launches.
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
