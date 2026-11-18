plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// The permanent signing key is supplied by the GitHub build (repository secrets)
// or by environment variables on your own machine. Without it, release builds
// fall back to the debug key and must not be installed over a real build.
val keystorePath: String? = System.getenv("GARAGELOG_KEYSTORE_PATH")
val keystorePassword: String? = System.getenv("GARAGELOG_KEYSTORE_PASSWORD")

// GitHub's run number makes every build a newer version, so it installs as an update.
val buildNumber: Int = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1

android {
    namespace = "app.garagelog"
    compileSdk = 35

    defaultConfig {
        applicationId = "app.garagelog"
        minSdk = 26
        targetSdk = 35
        versionCode = buildNumber
        versionName = "2.0.$buildNumber"
    }

    signingConfigs {
        if (keystorePath != null && keystorePassword != null) {
            create("garagelog") {
                storeFile = file(keystorePath)
                storePassword = keystorePassword
                keyAlias = "garagelog"
                keyPassword = keystorePassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = if (keystorePath != null && keystorePassword != null) {
                signingConfigs.getByName("garagelog")
            } else {
                signingConfigs.getByName("debug")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            // Local test builds install alongside the real app instead of replacing it.
            applicationIdSuffix = ".debug"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    lint {
        checkReleaseBuilds = false
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    // Street map for picking gas stations (OpenStreetMap tiles; only loads when the map is open).
    implementation("org.osmdroid:osmdroid-android:6.1.20")
}
