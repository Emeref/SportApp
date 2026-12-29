import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.hilt)
    alias(libs.plugins.ksp)
}

android {
    namespace = "com.example.sportapp"
    compileSdk = 36

    val localProperties = Properties()
    val localPropertiesFile = rootProject.file("local.properties")
    if (localPropertiesFile.exists()) {
        localPropertiesFile.inputStream().use { localProperties.load(it) }
    }
    fun secretOrEnv(propKey: String, envKey: String): String {
        return localProperties.getProperty(propKey)?.trim()?.takeIf { it.isNotEmpty() }
            ?: System.getenv(envKey)?.trim().orEmpty()
    }

    defaultConfig {
        applicationId = "com.example.sportapp"
        minSdk = 30
        targetSdk = 35
        val baseVersionCode = (project.findProperty("APP_BASE_VERSION_CODE") as? String)?.toIntOrNull() ?: 1
        require(baseVersionCode in 1..9_999) { "APP_BASE_VERSION_CODE must be in 1..9999 to prevent versionCode collision with :mobile" }
        val appVersionName = (project.findProperty("APP_VERSION_NAME") as? String) ?: "0.1.0"
        versionCode = 20_000 + baseVersionCode
        versionName = appVersionName

        val featureProperties = Properties()
        val featurePropertiesFile = rootProject.file("feature-flags.properties")
        if (featurePropertiesFile.exists()) {
            featurePropertiesFile.inputStream().use { featureProperties.load(it) }
        }
        fun featureFlag(key: String, defaultValue: Boolean): Boolean {
            val raw = localProperties.getProperty(key)?.trim()?.takeIf { it.isNotEmpty() }
                ?: featureProperties.getProperty(key)?.trim()?.takeIf { it.isNotEmpty() }
            return raw?.toBooleanStrictOrNull() ?: defaultValue
        }

        val isSupportBillingEnabled = featureFlag("feature.support_billing.enabled", true)
        val isLiveTrackingEnabled = featureFlag("feature.live_tracking.enabled", true)
        val isWearTilesComplicationsEnabled = featureFlag("feature.wear_tiles_complications.enabled", true)

        manifestPlaceholders["ENABLE_WEAR_TILES_COMPLICATIONS"] = isWearTilesComplicationsEnabled.toString()

        buildConfigField("boolean", "FEATURE_SUPPORT_BILLING_ENABLED", isSupportBillingEnabled.toString())
        buildConfigField("boolean", "FEATURE_LIVE_TRACKING_ENABLED", isLiveTrackingEnabled.toString())
        buildConfigField("boolean", "FEATURE_WEAR_TILES_COMPLICATIONS_ENABLED", isWearTilesComplicationsEnabled.toString())

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    val releaseStoreFilePath = secretOrEnv("RELEASE_STORE_FILE", "RELEASE_STORE_FILE")
    val releaseStorePassword = secretOrEnv("RELEASE_STORE_PASSWORD", "RELEASE_STORE_PASSWORD")
    val releaseKeyAlias = secretOrEnv("RELEASE_KEY_ALIAS", "RELEASE_KEY_ALIAS")
    val releaseKeyPassword = secretOrEnv("RELEASE_KEY_PASSWORD", "RELEASE_KEY_PASSWORD")
    val hasReleaseSigning = releaseStoreFilePath.isNotEmpty() &&
        releaseStorePassword.isNotEmpty() &&
        releaseKeyAlias.isNotEmpty() &&
        releaseKeyPassword.isNotEmpty() &&
        file(releaseStoreFilePath).exists()

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(releaseStoreFilePath)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    kotlinOptions {
        jvmTarget = "11"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                it.systemProperty(
                    "robolectric.dependency.repo.url",
                    "https://maven-central.storage-download.googleapis.com/maven2"
                )
                it.systemProperty("robolectric.dependency.repo.id", "central")
                it.testLogging {
                    events("passed", "skipped", "failed")
                    exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
                    showStandardStreams = true
                    showCauses = true
                    showStackTraces = true
                }
            }
        }
    }
}

dependencies {
    implementation(libs.play.services.wearable)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.wear.compose.material)
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.wear.compose.foundation)
    implementation(libs.androidx.wear.compose.navigation)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.gson)
    implementation(libs.androidx.wear.tooling.preview)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.tiles)
    implementation(libs.androidx.tiles.material)
    implementation(libs.androidx.tiles.tooling.preview)
    implementation(libs.androidx.protolayout)
    implementation(libs.androidx.protolayout.material)
    implementation(libs.androidx.protolayout.expression)
    implementation(libs.horologist.compose.tools)
    implementation(libs.horologist.tiles)
    implementation(libs.androidx.watchface.complications.data.source.ktx)
    implementation(libs.kotlinx.coroutines.play.services)
    
    // Ambient Mode & Ongoing Activity
    implementation(libs.androidx.wear.core)
    implementation(libs.androidx.wear.ongoing)
    
    // Hilt
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.androidx.hilt.navigation.compose)

    // Location (GPS tracking on Wear; map rendering is mobile-only)
    implementation(libs.play.services.location)

    // Room
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation("androidx.test:core:1.5.0")
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.mockk)
    testImplementation(libs.mockk.android)
    testImplementation(libs.turbine)

    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.ui.test.junit4)
    debugImplementation(libs.androidx.ui.tooling)
    debugImplementation(libs.androidx.ui.test.manifest)
    debugImplementation(libs.androidx.tiles.tooling)
}
