package com.example.sportapp.presentation.stats

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MapMarkerHelperTest {

    @Test
    fun `computeFinishFlagGeometry preserves 459x621 aspect ratio and aligns anchor to pole bottom without halo`() {
        val geom = MapMarkerHelper.computeFinishFlagGeometry(
            rawWidthPx = 459,
            rawHeightPx = 621,
            targetHeightPx = 100,
            haloPaddingPx = 0
        )

        assertEquals(74, geom.scaledWidthPx)
        assertEquals(100, geom.scaledHeightPx)
        assertEquals(74, geom.totalWidthPx)
        assertEquals(100, geom.totalHeightPx)
        assertEquals(MapMarkerHelper.FINISH_FLAG_POLE_CENTER_X_RATIO, geom.anchor.x, 0.001f)
        assertEquals(1.0f, geom.anchor.y, 0.0001f)
    }

    @Test
    fun `computeFinishFlagGeometry compensates anchor U for horizontal halo padding and keeps V at 1_0`() {
        val geom = MapMarkerHelper.computeFinishFlagGeometry(
            rawWidthPx = 459,
            rawHeightPx = 621,
            targetHeightPx = 100,
            haloPaddingPx = 4
        )

        // scaledW = 74, pad = 4 -> totalW = 82, totalH = 104 (no bottom pad)
        assertEquals(74, geom.scaledWidthPx)
        assertEquals(82, geom.totalWidthPx)
        assertEquals(104, geom.totalHeightPx)
        val expectedU = (4f + 74f * MapMarkerHelper.FINISH_FLAG_POLE_CENTER_X_RATIO) / 82f
        assertEquals(expectedU, geom.anchor.x, 0.0001f)
        assertEquals(1.0f, geom.anchor.y, 0.0001f)
        // Pole stays strongly left of center (unlike broken 0.5f) and right of 0.0f edge
        assertTrue("anchor.x should be in (0.07, 0.20), got ${geom.anchor.x}", geom.anchor.x in 0.07f..0.20f)
    }

    @Test
    fun `computeFinishFlagGeometry clamps degenerate inputs safely`() {
        val geom = MapMarkerHelper.computeFinishFlagGeometry(
            rawWidthPx = 0,
            rawHeightPx = -10,
            targetHeightPx = 0,
            haloPaddingPx = -3,
            poleCenterXRatio = -0.5f
        )

        assertTrue(geom.totalWidthPx >= 1)
        assertTrue(geom.totalHeightPx >= 1)
        assertEquals(0, geom.paddingPx)
        assertEquals(0f, geom.anchor.x, 0.0001f)
        assertEquals(1.0f, geom.anchor.y, 0.0001f)
    }

    @Test
    fun `createFinishFlagAsset decodes finish_flag drawable with proportional non-square bitmap and pole anchor`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val asset = MapMarkerHelper.createFinishFlagAsset(
            context = context,
            targetHeightPx = 100,
            haloPaddingPx = 4
        )

        assertTrue("Output bitmap must not be recycled", !asset.bitmap.isRecycled)
        assertTrue("Proportional flag must be taller than wide", asset.bitmap.height > asset.bitmap.width)
        assertEquals(1.0f, asset.anchor.y, 0.0001f)
        assertTrue("Pole anchor must sit under left flagpole, got ${asset.anchor.x}", asset.anchor.x in 0.07f..0.18f)
        asset.bitmap.recycle()
    }
}
