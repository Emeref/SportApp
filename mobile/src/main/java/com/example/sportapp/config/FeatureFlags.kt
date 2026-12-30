package com.example.sportapp.config

import androidx.compose.runtime.staticCompositionLocalOf
import com.example.sportapp.BuildConfig
import javax.inject.Inject
import javax.inject.Singleton

data class AppFeatureFlags(
    val isStravaEnabled: Boolean = false,
    val isHealthConnectEnabled: Boolean = true,
    val isSupportBillingEnabled: Boolean = true,
    val isBillingTestUnlockEnabled: Boolean = true,
    val isLiveTrackingEnabled: Boolean = true,
    val isMapsEnabled: Boolean = true,
    val isWearTilesComplicationsEnabled: Boolean = true,
    val isExportFitEnabled: Boolean = true,
    val isExportGpxEnabled: Boolean = true,
    val isExportSaeEnabled: Boolean = true,
    val isActivityTrimEnabled: Boolean = true,
    val isActivityCompareEnabled: Boolean = true,
    val isLiveChartsEnabled: Boolean = true,
    val isPhoneWorkoutEnabled: Boolean = true
) {
    val isEffectiveLiveChartsEnabled: Boolean
        get() = isLiveTrackingEnabled && isLiveChartsEnabled

    val isEffectivePhoneWorkoutEnabled: Boolean
        get() = isLiveTrackingEnabled && isPhoneWorkoutEnabled
}

interface FeatureFlagProvider {
    val flags: AppFeatureFlags

    val isStravaEnabled: Boolean get() = flags.isStravaEnabled
    val isHealthConnectEnabled: Boolean get() = flags.isHealthConnectEnabled
    val isSupportBillingEnabled: Boolean get() = flags.isSupportBillingEnabled
    val isBillingTestUnlockEnabled: Boolean get() = flags.isBillingTestUnlockEnabled
    val isLiveTrackingEnabled: Boolean get() = flags.isLiveTrackingEnabled
    val isMapsEnabled: Boolean get() = flags.isMapsEnabled
    val isWearTilesComplicationsEnabled: Boolean get() = flags.isWearTilesComplicationsEnabled
    val isExportFitEnabled: Boolean get() = flags.isExportFitEnabled
    val isExportGpxEnabled: Boolean get() = flags.isExportGpxEnabled
    val isExportSaeEnabled: Boolean get() = flags.isExportSaeEnabled
    val isActivityTrimEnabled: Boolean get() = flags.isActivityTrimEnabled
    val isActivityCompareEnabled: Boolean get() = flags.isActivityCompareEnabled
    val isLiveChartsEnabled: Boolean get() = flags.isLiveChartsEnabled
    val isPhoneWorkoutEnabled: Boolean get() = flags.isPhoneWorkoutEnabled
    val isEffectivePhoneWorkoutEnabled: Boolean get() = flags.isEffectivePhoneWorkoutEnabled
}

@Singleton
class BuildConfigFeatureFlagProvider @Inject constructor() : FeatureFlagProvider {
    override val flags: AppFeatureFlags = AppFeatureFlags(
        isStravaEnabled = BuildConfig.FEATURE_STRAVA_ENABLED,
        isHealthConnectEnabled = BuildConfig.FEATURE_HEALTH_CONNECT_ENABLED,
        isSupportBillingEnabled = BuildConfig.FEATURE_SUPPORT_BILLING_ENABLED,
        isBillingTestUnlockEnabled = BuildConfig.FEATURE_BILLING_TEST_UNLOCK_ENABLED,
        isLiveTrackingEnabled = BuildConfig.FEATURE_LIVE_TRACKING_ENABLED,
        isMapsEnabled = BuildConfig.FEATURE_MAPS_ENABLED,
        isWearTilesComplicationsEnabled = BuildConfig.FEATURE_WEAR_TILES_COMPLICATIONS_ENABLED,
        isExportFitEnabled = BuildConfig.FEATURE_EXPORT_FIT_ENABLED,
        isExportGpxEnabled = BuildConfig.FEATURE_EXPORT_GPX_ENABLED,
        isExportSaeEnabled = BuildConfig.FEATURE_EXPORT_SAE_ENABLED,
        isActivityTrimEnabled = BuildConfig.FEATURE_ACTIVITY_TRIM_ENABLED,
        isActivityCompareEnabled = BuildConfig.FEATURE_ACTIVITY_COMPARE_ENABLED,
        isLiveChartsEnabled = BuildConfig.FEATURE_LIVE_CHARTS_ENABLED,
        isPhoneWorkoutEnabled = BuildConfig.FEATURE_PHONE_WORKOUT_ENABLED
    )
}

class StaticFeatureFlagProvider(
    override val flags: AppFeatureFlags = AppFeatureFlags()
) : FeatureFlagProvider

val LocalFeatureFlags = staticCompositionLocalOf { AppFeatureFlags() }
