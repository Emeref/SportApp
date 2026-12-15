package com.example.sportapp.config

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.sportapp.R
import com.example.sportapp.presentation.settings.IconManager
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WearFeatureFlagGatingTest {

    @Test
    fun `Wear IconManager forces DefaultAlias tier 0 and default white logo when support_billing is disabled`() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        val enabledManager = IconManager(
            context = context,
            featureFlagProvider = StaticWearFeatureFlagProvider(WearFeatureFlags(isSupportBillingEnabled = true))
        )
        assertEquals(3, enabledManager.resolveEffectiveTier(3))
        assertEquals(R.drawable.logo_apki_zolte, enabledManager.getIconResourceForTier(3))

        val disabledManager = IconManager(
            context = context,
            featureFlagProvider = StaticWearFeatureFlagProvider(WearFeatureFlags(isSupportBillingEnabled = false))
        )
        assertEquals(0, disabledManager.resolveEffectiveTier(3))
        assertEquals(R.drawable.logo_apki_biale, disabledManager.getIconResourceForTier(3))
    }
}
