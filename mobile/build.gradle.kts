import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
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
        require(baseVersionCode in 1..9_999) { "APP_BASE_VERSION_CODE must be in 1..9999 to prevent versionCode collision with :wear" }
        val appVersionName = (project.findProperty("APP_VERSION_NAME") as? String) ?: "0.1.0"
        versionCode = 10_000 + baseVersionCode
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

        val isStravaEnabled = featureFlag("feature.strava.enabled", false)
        val isHealthConnectEnabled = featureFlag("feature.health_connect.enabled", true)
        val isSupportBillingEnabled = featureFlag("feature.support_billing.enabled", true)
        val isBillingTestUnlockEnabled = featureFlag("feature.billing_test_unlock.enabled", true)
        val isLiveTrackingEnabled = featureFlag("feature.live_tracking.enabled", true)
        val isLiveChartsEnabled = featureFlag("feature.live_charts.enabled", true)
        val isPhoneWorkoutEnabled = featureFlag("feature.phone_workout.enabled", true)
        val isMapsEnabled = featureFlag("feature.maps.enabled", true)
        val isWearTilesComplicationsEnabled = featureFlag("feature.wear_tiles_complications.enabled", true)
        val isExportFitEnabled = featureFlag("feature.export_fit.enabled", true)
        val isExportGpxEnabled = featureFlag("feature.export_gpx.enabled", true)
        val isExportSaeEnabled = featureFlag("feature.export_sae.enabled", true)
        val isActivityTrimEnabled = featureFlag("feature.activity_trim.enabled", true)
        val isActivityCompareEnabled = featureFlag("feature.activity_compare.enabled", true)

        val mapsApiKey = if (isMapsEnabled) secretOrEnv("MAPS_API_KEY", "MAPS_API_KEY") else ""
        val stravaClientId = if (isStravaEnabled) secretOrEnv("clientId", "STRAVA_CLIENT_ID") else ""
        val stravaClientSecret = if (isStravaEnabled) secretOrEnv("clientSecret", "STRAVA_CLIENT_SECRET") else ""

        manifestPlaceholders["MAPS_API_KEY"] = mapsApiKey
        manifestPlaceholders["ENABLE_STRAVA_DEEPLINK"] = isStravaEnabled.toString()
        manifestPlaceholders["ENABLE_HEALTH_CONNECT"] = isHealthConnectEnabled.toString()
        manifestPlaceholders["ENABLE_LIVE_TRACKING"] = isLiveTrackingEnabled.toString()
        manifestPlaceholders["ENABLE_PHONE_WORKOUT"] = (isLiveTrackingEnabled && isPhoneWorkoutEnabled).toString()

        buildConfigField("String", "STRAVA_CLIENT_ID", "\"${stravaClientId.replace("\"", "\\\"")}\"")
        buildConfigField("String", "STRAVA_CLIENT_SECRET", "\"${stravaClientSecret.replace("\"", "\\\"")}\"")

        buildConfigField("boolean", "FEATURE_STRAVA_ENABLED", isStravaEnabled.toString())
        buildConfigField("boolean", "FEATURE_HEALTH_CONNECT_ENABLED", isHealthConnectEnabled.toString())
        buildConfigField("boolean", "FEATURE_SUPPORT_BILLING_ENABLED", isSupportBillingEnabled.toString())
        buildConfigField("boolean", "FEATURE_BILLING_TEST_UNLOCK_ENABLED", isBillingTestUnlockEnabled.toString())
        buildConfigField("boolean", "FEATURE_LIVE_TRACKING_ENABLED", isLiveTrackingEnabled.toString())
        buildConfigField("boolean", "FEATURE_LIVE_CHARTS_ENABLED", isLiveChartsEnabled.toString())
        buildConfigField("boolean", "FEATURE_PHONE_WORKOUT_ENABLED", isPhoneWorkoutEnabled.toString())
        buildConfigField("boolean", "FEATURE_MAPS_ENABLED", isMapsEnabled.toString())
        buildConfigField("boolean", "FEATURE_WEAR_TILES_COMPLICATIONS_ENABLED", isWearTilesComplicationsEnabled.toString())
        buildConfigField("boolean", "FEATURE_EXPORT_FIT_ENABLED", isExportFitEnabled.toString())
        buildConfigField("boolean", "FEATURE_EXPORT_GPX_ENABLED", isExportGpxEnabled.toString())
        buildConfigField("boolean", "FEATURE_EXPORT_SAE_ENABLED", isExportSaeEnabled.toString())
        buildConfigField("boolean", "FEATURE_ACTIVITY_TRIM_ENABLED", isActivityTrimEnabled.toString())
        buildConfigField("boolean", "FEATURE_ACTIVITY_COMPARE_ENABLED", isActivityCompareEnabled.toString())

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
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.play.services.wearable)
    implementation(libs.material)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.kotlinx.coroutines.play.services)
    
    // Serialization
    implementation(libs.kotlinx.serialization.json)

    // Hilt
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.androidx.hilt.navigation.compose)

    // Maps & Location
    implementation(libs.play.services.maps)
    implementation(libs.play.services.location)
    implementation(libs.maps.compose)

    // DataStore & Gson
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.gson)

    // Vico Charts
    implementation(libs.vico.compose)
    implementation(libs.vico.compose.m3)
    implementation(libs.vico.core)

    // Room
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)

    // Health Connect
    implementation(libs.androidx.health.connect.client)

    // WorkManager
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.hilt.work)
    ksp(libs.androidx.hilt.compiler)

    // Network
    implementation(libs.retrofit.core)
    implementation(libs.retrofit.gson)
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging)

    // Browser (Custom Tabs)
    implementation(libs.androidx.browser)

    // Google Play Billing
    implementation(libs.billing.ktx)

    // FIT SDK
    implementation(libs.fit.sdk)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation("androidx.test:core:1.5.0")
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.mockito.core)
    testImplementation(libs.mockito.kotlin)
    testImplementation(libs.mockk)
    testImplementation(libs.mockk.android)
    testImplementation(libs.turbine)
    testImplementation("androidx.work:work-testing:2.9.0")
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.ui.test.junit4)

    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.ui.test.junit4)
    debugImplementation(libs.androidx.ui.tooling)
    debugImplementation(libs.androidx.ui.test.manifest)
}
