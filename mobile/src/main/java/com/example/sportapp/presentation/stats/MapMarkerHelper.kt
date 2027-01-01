package com.example.sportapp.presentation.stats

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.sportapp.R
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.compose.MarkerState
import com.google.maps.android.compose.rememberMarkerState
import kotlin.math.roundToInt

/**
 * Geometria i punkt zakotwiczenia przeskalowanej ikonki mety (`finish_flag.png`).
 */
data class FinishFlagGeometry(
    val scaledWidthPx: Int,
    val scaledHeightPx: Int,
    val totalWidthPx: Int,
    val totalHeightPx: Int,
    val paddingPx: Int,
    val anchor: Offset
)

/**
 * Gotowa bitmapa flagi mety z obrysem kontrastowym i precyzyjnym punktem zakotwiczenia
 * dokładnie pod podstawą masztu („nóżki flagi”).
 */
data class FinishFlagMarkerAsset(
    val bitmap: Bitmap,
    val anchor: Offset
)

object MapMarkerHelper {
    /**
     * Zmierzony środek podstawy masztu w oryginalnym zasobie `res/drawable/finish_flag.png`
     * (459×621 px; kolumny masztu x ∈ [21..45], dół masztu y = 620 -> (21 + 45 + 1) / (2 * 459)).
     */
    const val FINISH_FLAG_POLE_CENTER_X_RATIO: Float = 33.5f / 459f

    val DEFAULT_FINISH_FLAG_HEIGHT: Dp = 38.dp
    val COMPACT_FINISH_FLAG_HEIGHT: Dp = 30.dp
    val DEFAULT_FINISH_FLAG_HALO: Dp = 1.5.dp

    /**
     * Wylicza proporcjonalny rozmiar bitmapy flagi oraz dokładny znormalizowany punkt zakotwiczenia
     * (u, v) tak, aby koniec polilinii trasy wypadał bezpośrednio pod podstawą masztu (`v = 1.0f`).
     */
    fun computeFinishFlagGeometry(
        rawWidthPx: Int,
        rawHeightPx: Int,
        targetHeightPx: Int,
        haloPaddingPx: Int,
        poleCenterXRatio: Float = FINISH_FLAG_POLE_CENTER_X_RATIO
    ): FinishFlagGeometry {
        val safeRawW = rawWidthPx.coerceAtLeast(1)
        val safeRawH = rawHeightPx.coerceAtLeast(1)
        val scaledH = targetHeightPx.coerceAtLeast(1)
        val aspect = safeRawW.toFloat() / safeRawH.toFloat()
        val scaledW = (scaledH * aspect).roundToInt().coerceAtLeast(1)
        val pad = haloPaddingPx.coerceAtLeast(0)

        val totalW = scaledW + pad * 2
        // Brak dolnego marginesu (bottomPad = 0), aby czubek nóżki stykał się bez przerwy z linią trasy.
        val totalH = scaledH + pad

        val clampedRatio = poleCenterXRatio.coerceIn(0f, 1f)
        val poleCenterPx = pad + scaledW * clampedRatio
        val anchorU = (poleCenterPx / totalW.toFloat()).coerceIn(0f, 1f)

        return FinishFlagGeometry(
            scaledWidthPx = scaledW,
            scaledHeightPx = scaledH,
            totalWidthPx = totalW,
            totalHeightPx = totalH,
            paddingPx = pad,
            anchor = Offset(anchorU, 1.0f)
        )
    }

    /**
     * Dekoduje `finish_flag.png`, zachowuje proporcje i nakłada subtelny jasny obrys
     * zapewniający kontrast czarnego masztu zarówno na ciemnej, jasnej, jak i satelitarnej mapie.
     */
    fun createFinishFlagAsset(
        context: Context,
        targetHeightPx: Int,
        haloPaddingPx: Int
    ): FinishFlagMarkerAsset {
        val raw = BitmapFactory.decodeResource(context.resources, R.drawable.finish_flag)
            ?: return FinishFlagMarkerAsset(
                bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888),
                anchor = Offset(FINISH_FLAG_POLE_CENTER_X_RATIO, 1.0f)
            )

        val geometry = computeFinishFlagGeometry(
            rawWidthPx = raw.width,
            rawHeightPx = raw.height,
            targetHeightPx = targetHeightPx,
            haloPaddingPx = haloPaddingPx
        )

        val scaled = Bitmap.createScaledBitmap(
            raw,
            geometry.scaledWidthPx,
            geometry.scaledHeightPx,
            true
        )
        if (scaled !== raw) {
            raw.recycle()
        }

        val output = Bitmap.createBitmap(
            geometry.totalWidthPx,
            geometry.totalHeightPx,
            Bitmap.Config.ARGB_8888
        )
        val canvas = Canvas(output)
        val pad = geometry.paddingPx.toFloat()

        if (geometry.paddingPx > 0) {
            val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                colorFilter = PorterDuffColorFilter(
                    Color.argb(235, 245, 245, 245),
                    PorterDuff.Mode.SRC_IN
                )
            }
            val diag = pad * 0.7071f
            // Obrys po bokach i od góry (bez wychodzenia poniżej podstawy nóżki)
            val offsets = arrayOf(
                -pad to 0f,
                pad to 0f,
                0f to -pad,
                -diag to -diag,
                diag to -diag
            )
            for ((dx, dy) in offsets) {
                canvas.drawBitmap(scaled, pad + dx, pad + dy, haloPaint)
            }
        }

        val fgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(scaled, pad, pad, fgPaint)
        scaled.recycle()

        return FinishFlagMarkerAsset(
            bitmap = output,
            anchor = geometry.anchor
        )
    }
}

@Composable
fun rememberFinishFlagMarkerAsset(
    heightDp: Dp = MapMarkerHelper.DEFAULT_FINISH_FLAG_HEIGHT,
    haloDp: Dp = MapMarkerHelper.DEFAULT_FINISH_FLAG_HALO
): FinishFlagMarkerAsset {
    val context = LocalContext.current
    val density = LocalDensity.current
    val heightPx = remember(density, heightDp) { with(density) { heightDp.roundToPx() }.coerceAtLeast(1) }
    val haloPx = remember(density, haloDp) { with(density) { haloDp.roundToPx() }.coerceAtLeast(0) }
    return remember(context, heightPx, haloPx) {
        MapMarkerHelper.createFinishFlagAsset(
            context = context,
            targetHeightPx = heightPx,
            haloPaddingPx = haloPx
        )
    }
}

/**
 * Tworzy i utrzymuje [MarkerState] zsynchronizowany z aktualną pozycją [position]
 * (np. gdy końcowy punkt trasy zmienia się po przycięciu treningu).
 */
@Composable
fun rememberSyncedMarkerState(position: LatLng): MarkerState {
    val state = rememberMarkerState(position = position)
    LaunchedEffect(position) {
        if (state.position != position) {
            state.position = position
        }
    }
    return state
}
