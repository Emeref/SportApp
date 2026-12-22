package com.example.sportapp.config

import androidx.compose.runtime.staticCompositionLocalOf
import com.example.sportapp.BuildConfig
import javax.inject.Inject
import javax.inject.Singleton

data class WearFeatureFlags(
    val isSupportBillingEnabled: Boolean = true,
    val isLiveTrackingEnabled: Boolean = true,
    val isWearTilesComplicationsEnabled: Boolean = true
)

interface WearFeatureFlagProvider {
    val flags: WearFeatureFlags

    val isSupportBillingEnabled: Boolean get() = flags.isSupportBillingEnabled
    val isLiveTrackingEnabled: Boolean get() = flags.isLiveTrackingEnabled
    val isWearTilesComplicationsEnabled: Boolean get() = flags.isWearTilesComplicationsEnabled
}

@Singleton
class BuildConfigWearFeatureFlagProvider @Inject constructor() : WearFeatureFlagProvider {
    override val flags: WearFeatureFlags = WearFeatureFlags(
        isSupportBillingEnabled = BuildConfig.FEATURE_SUPPORT_BILLING_ENABLED,
        isLiveTrackingEnabled = BuildConfig.FEATURE_LIVE_TRACKING_ENABLED,
        isWearTilesComplicationsEnabled = BuildConfig.FEATURE_WEAR_TILES_COMPLICATIONS_ENABLED
    )
}

class StaticWearFeatureFlagProvider(
    override val flags: WearFeatureFlags = WearFeatureFlags()
) : WearFeatureFlagProvider

val LocalWearFeatureFlags = staticCompositionLocalOf { WearFeatureFlags() }
