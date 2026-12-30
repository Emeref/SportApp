package com.example.sportapp.presentation.stats

import android.content.res.Configuration
import android.graphics.Paint
import android.graphics.RectF
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.style.ForegroundColorSpan
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import com.example.sportapp.LocalMobileTexts
import com.example.sportapp.data.LapManager
import com.example.sportapp.data.db.WorkoutEntity
import com.example.sportapp.data.model.HeartRateZone
import com.example.sportapp.data.model.HeartRateZoneResult
import com.example.sportapp.data.model.ZoneStat
import com.example.sportapp.data.model.getLocalizedActivityName
import com.patrykandpatrick.vico.compose.axis.axisLabelComponent
import com.patrykandpatrick.vico.compose.axis.horizontal.rememberBottomAxis
import com.patrykandpatrick.vico.compose.axis.vertical.rememberStartAxis
import com.patrykandpatrick.vico.compose.chart.Chart
import com.patrykandpatrick.vico.compose.chart.layout.fullWidth
import com.patrykandpatrick.vico.compose.chart.line.lineChart
import com.patrykandpatrick.vico.compose.chart.line.lineSpec
import com.patrykandpatrick.vico.compose.chart.scroll.ChartScrollState
import com.patrykandpatrick.vico.compose.chart.scroll.rememberChartScrollSpec
import com.patrykandpatrick.vico.compose.chart.scroll.rememberChartScrollState
import com.patrykandpatrick.vico.compose.component.lineComponent
import com.patrykandpatrick.vico.compose.component.shape.shader.fromBrush
import com.patrykandpatrick.vico.compose.component.shapeComponent
import com.patrykandpatrick.vico.compose.component.textComponent
import com.patrykandpatrick.vico.core.axis.AxisItemPlacer
import com.patrykandpatrick.vico.core.chart.decoration.Decoration
import com.patrykandpatrick.vico.core.chart.draw.ChartDrawContext
import com.patrykandpatrick.vico.core.chart.scale.AutoScaleUp
import com.patrykandpatrick.vico.core.chart.layout.HorizontalLayout
import com.patrykandpatrick.vico.core.chart.values.AxisValuesOverrider
import com.patrykandpatrick.vico.core.component.Component
import com.patrykandpatrick.vico.core.component.marker.MarkerComponent
import com.patrykandpatrick.vico.core.component.shape.ShapeComponent
import com.patrykandpatrick.vico.core.component.shape.Shapes
import com.patrykandpatrick.vico.core.component.shape.cornered.Corner
import com.patrykandpatrick.vico.core.component.shape.cornered.MarkerCorneredShape
import com.patrykandpatrick.vico.core.component.shape.shader.DynamicShaders
import com.patrykandpatrick.vico.core.context.DrawContext
import com.patrykandpatrick.vico.core.dimensions.MutableDimensions
import com.patrykandpatrick.vico.core.entry.ChartEntryModel
import com.patrykandpatrick.vico.core.entry.ChartEntryModelProducer
import com.patrykandpatrick.vico.core.marker.Marker
import com.patrykandpatrick.vico.core.marker.MarkerLabelFormatter
import com.patrykandpatrick.vico.core.marker.MarkerVisibilityChangeListener
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale
import java.text.SimpleDateFormat
import java.util.Date
import java.util.TimeZone
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.sqrt
import kotlin.math.atan2
import kotlin.math.roundToLong

class ThresholdLineDecoration(
    private val thresholdValue: Float,
    private val lineComponent: Component
) : Decoration {
    override fun onDrawAboveChart(context: ChartDrawContext, bounds: RectF) {
        val chartValues = context.chartValuesProvider.getChartValues()
        val minY = chartValues.minY
        val maxY = chartValues.maxY
        val yRange = maxY - minY
        if (yRange <= 0f) return
        
        val relativeY = (thresholdValue - minY) / yRange
        val drawY = bounds.bottom - (relativeY * bounds.height())
        
        if (drawY >= bounds.top && drawY <= bounds.bottom) {
            lineComponent.draw(context, bounds.left, drawY, bounds.right, drawY)
        }
    }
}

class ZoneBackgroundDecoration(
    private val minYValue: Float,
    private val maxYValue: Float,
    private val zoneColor: Color
) : Decoration {
    private val paint = Paint().apply { style = Paint.Style.FILL }

    override fun onDrawBehindChart(context: ChartDrawContext, bounds: RectF) {
        val chartValues = context.chartValuesProvider.getChartValues()
        val minY = chartValues.minY
        val maxY = chartValues.maxY
        val yRange = maxY - minY
        if (yRange <= 0f) return
        
        val relativeMinY = (minYValue - minY) / yRange
        val relativeMaxY = (maxYValue - minY) / yRange
        
        val top = (bounds.bottom - (relativeMaxY * bounds.height())).coerceAtLeast(bounds.top)
        val bottom = (bounds.bottom - (relativeMinY * bounds.height())).coerceAtMost(bounds.bottom)
        
        if (top < bottom) {
            paint.color = zoneColor.toArgb()
            context.canvas.drawRect(bounds.left, top, bounds.right, bottom, paint)
        }
    }
}

internal const val DEFAULT_CHART_UNSCALABLE_END_PADDING_DP = 24f
internal const val DEFAULT_CHART_BASE_AXIS_RESERVE_DP = 64f
internal const val DEFAULT_CHART_EXTREME_LABEL_PADDING_PER_SIDE_DP = 24f
internal const val DEFAULT_CHART_MAX_FILL_RATIO = 0.65f
internal const val DEFAULT_CHART_MIN_WIDTH_DP = 40f

/**
 * Computes a conservative per-step X spacing so Vico 1.14's `AutoScaleUp.Full` always scales
 * the chart up to fit exact chart bounds (`maxScrollDistance == 0f`) in default view (`1x`),
 * accounting for both `fontScale`-dependent Y-axis width and `HorizontalAxis`'s
 * `addExtremeLabelPadding`, locking horizontal scrolling until the user pinches to zoom (`> 1x`).
 */
internal fun computeLockedDefaultSpacingDp(
    maxWidthDp: Float,
    effectiveSteps: Int,
    unscalableStartPaddingDp: Float = 0f,
    unscalableEndPaddingDp: Float = DEFAULT_CHART_UNSCALABLE_END_PADDING_DP,
    fontScale: Float = 1f,
    hasSinglePointMarker: Boolean = false
): Float {
    val safeSteps = effectiveSteps.coerceAtLeast(1)
    val safeFontScale = fontScale.coerceIn(1f, 2.5f)
    val estimatedAxisWidthDp = DEFAULT_CHART_BASE_AXIS_RESERVE_DP * safeFontScale
    val effectiveStartPadding = maxOf(
        unscalableStartPaddingDp.coerceAtLeast(0f),
        DEFAULT_CHART_EXTREME_LABEL_PADDING_PER_SIDE_DP * safeFontScale
    )
    val effectiveEndPadding = maxOf(
        unscalableEndPaddingDp.coerceAtLeast(0f),
        DEFAULT_CHART_EXTREME_LABEL_PADDING_PER_SIDE_DP * safeFontScale
    )
    val pointMarkerReserveDp = if (hasSinglePointMarker) 8f else 0f
    val unscalableTotal = effectiveStartPadding + effectiveEndPadding + pointMarkerReserveDp

    val byAxisReserve = maxWidthDp - estimatedAxisWidthDp - unscalableTotal
    val byRatio = (maxWidthDp - unscalableTotal) * DEFAULT_CHART_MAX_FILL_RATIO
    val conservativeWidth = minOf(byAxisReserve, byRatio).coerceAtLeast(DEFAULT_CHART_MIN_WIDTH_DP)
    return (conservativeWidth / safeSteps.toFloat()).coerceAtLeast(1e-5f)
}

internal data class CompareTooltipRow(
    val formattedValue: String,
    val color: Color
)

/**
 * Resolves exact raw tooltip rows for all compared series in their corresponding series colors,
 * falling back to [compareRawSeries] at the active X index or `"--"` if one activity ended earlier
 * or had a missing reading at that timestamp.
 */
internal fun resolveCompareTooltipRows(
    markedEntries: List<Marker.EntryModel>,
    compareColors: List<Color>,
    compareRawSeries: List<List<Float?>>?,
    unit: String,
    formatter: DecimalFormat
): List<CompareTooltipRow> {
    val xIndex = markedEntries.firstOrNull()?.entry?.x?.toInt()
    return compareColors.mapIndexed { seriesIdx, color ->
        val targetArgb = color.toArgb()
        val matchedEntry = markedEntries.firstOrNull { it.color == targetArgb }
            ?: if (markedEntries.size == compareColors.size) markedEntries.getOrNull(seriesIdx) else null

        val rawValue: Float? = when {
            matchedEntry != null -> matchedEntry.entry.tooltipValue().takeIf { it.isFinite() }
            xIndex != null -> compareRawSeries
                ?.getOrNull(seriesIdx)
                ?.getOrNull(xIndex)
                ?.takeIf { it.isFinite() }
            else -> null
        }

        val formatted = if (rawValue != null) {
            if (unit.isNotEmpty()) "${formatter.format(rawValue)} $unit" else formatter.format(rawValue)
        } else {
            if (unit.isNotEmpty()) "-- $unit" else "--"
        }
        CompareTooltipRow(formattedValue = formatted, color = color)
    }
}

@Composable
fun CommonChartSection(
    title: String,
    producer: ChartEntryModelProducer,
    unit: String = "",
    overallRawData: List<Any>? = null,
    detailTimes: List<String>? = null,
    isScrollEnabled: Boolean = true,
    isZoomEnabled: Boolean = true,
    hrZoneResult: HeartRateZoneResult? = null,
    lineColors: List<Color>? = null,
    compareRawSeries: List<List<Float?>>? = null,
    isTimestampX: Boolean = false,
    onMarkerShown: ((Int?) -> Unit)? = null,
    useDataYRange: Boolean = false,
    xSpanOverride: Int? = null,
    pointCountOverride: Int? = null,
    chartScrollStateOverride: ChartScrollState? = null
) {
    val totalPoints = pointCountOverride ?: detailTimes?.size ?: overallRawData?.size ?: 0
    val effectiveSteps = (xSpanOverride ?: (totalPoints - 1)).coerceAtLeast(1)
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val chartHeight = when {
        overallRawData != null || isTimestampX -> if (isLandscape) 220.dp else 320.dp
        else -> if (isLandscape) 180.dp else 200.dp
    }
    val axisValuesOverrider = remember(hrZoneResult, unit, totalPoints, title, useDataYRange) {
        object : AxisValuesOverrider<ChartEntryModel> {
            override fun getMaxY(model: ChartEntryModel): Float {
                val max = if (model.maxY.isNaN()) 0f else model.maxY
                
                if (useDataYRange && max > 0f) {
                    return ceil(max.toDouble()).toFloat() + 1f
                }

                if (max <= 0f) return if (unit == "bpm") 180f else if (unit == "hPa") 1025f else 1f
                
                if (hrZoneResult != null) {
                    val zoneMax = hrZoneResult.zones.last().maxBpm.toFloat()
                    return if (max > zoneMax) max else zoneMax
                }
                
                if (unit == "hPa") {
                    return ceil(max.toDouble()).toFloat() + 1f
                }
                
                // Ograniczenie od góry do najwyższej wartości z wykresu
                return max
            }
            override fun getMinY(model: ChartEntryModel): Float {
                val min = if (model.minY.isNaN()) 0f else model.minY
                
                if (useDataYRange) {
                    return min
                }

                if (unit == "hPa") {
                    return floor(min.toDouble()).toFloat() - 1f
                }
                // Ograniczenie od dołu do 0
                return 0f
            }
            override fun getMinX(model: ChartEntryModel): Float = if (totalPoints == 1 || model.minX == model.maxX) model.minX - 0.5f else model.minX
            override fun getMaxX(model: ChartEntryModel): Float = if (totalPoints == 1 || model.minX == model.maxX) model.maxX + 0.5f else model.maxX
        }
    }

    val primaryColor = MaterialTheme.colorScheme.primary
    val lines = remember(lineColors, primaryColor, totalPoints) {
        lineColors?.map { color ->
            lineSpec(
                lineColor = color,
                lineBackgroundShader = null,
                point = if (totalPoints == 1) ShapeComponent(shape = Shapes.pillShape, color = color.toArgb()) else null,
                pointSize = if (totalPoints == 1) 4.dp else 0.dp
            )
        } ?: listOf(
            lineSpec(
                lineColor = primaryColor,
                lineBackgroundShader = DynamicShaders.fromBrush(
                    Brush.verticalGradient(colors = listOf(primaryColor.copy(alpha = 0.4f), Color.Transparent))
                ),
                point = if (totalPoints == 1) ShapeComponent(shape = Shapes.pillShape, color = primaryColor.toArgb()) else null,
                pointSize = if (totalPoints == 1) 4.dp else 0.dp
            )
        )
    }

    val thresholdLineComponent = lineComponent(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f), thickness = 1.dp)
    
    val chartDecorations = remember(hrZoneResult, thresholdLineComponent) {
        if (hrZoneResult == null) {
            emptyList()
        } else {
            val decorations = mutableListOf<Decoration>()
            hrZoneResult.zones.forEach { stat ->
                decorations.add(ZoneBackgroundDecoration(stat.minBpm.toFloat(), stat.maxBpm.toFloat(), stat.zone.color.copy(alpha = 0.5f)))
                decorations.add(ThresholdLineDecoration(stat.maxBpm.toFloat(), thresholdLineComponent))
            }
            decorations
        }
    }

    val timestampSdf = remember(isTimestampX) { 
        SimpleDateFormat("dd.MM", Locale.getDefault()).apply {
            if (isTimestampX) timeZone = TimeZone.getTimeZone("UTC")
        }
    }
    val formatter = remember(unit, title) {
        val symbols = DecimalFormatSymbols(Locale.US).apply { groupingSeparator = ' ' }
        if (unit == "hPa" || title.contains("kroku", ignoreCase = true) || title.contains("step", ignoreCase = true))
            DecimalFormat("#,##0.##", symbols)
        else DecimalFormat("#,##0.#", symbols)
    }

    val currentOnMarkerShown by rememberUpdatedState(onMarkerShown)
    val marker = rememberMarkerCustom(
        overallRawData = overallRawData,
        detailTimes = detailTimes,
        unit = unit,
        compareColors = lineColors,
        compareRawSeries = compareRawSeries,
        isTimestampX = isTimestampX
    )
    val hasMarkerCallback = onMarkerShown != null
    val markerVisibilityChangeListener = remember(hasMarkerCallback) {
        if (!hasMarkerCallback) {
            null
        } else {
            object : MarkerVisibilityChangeListener {
                private var lastReportedIndex: Int? = null

                override fun onMarkerShown(marker: Marker, markerEntryModels: List<Marker.EntryModel>) {
                    reportIndex(markerEntryModels.firstOrNull()?.entry?.x?.toInt())
                }

                override fun onMarkerMoved(marker: Marker, markerEntryModels: List<Marker.EntryModel>) {
                    reportIndex(markerEntryModels.firstOrNull()?.entry?.x?.toInt())
                }

                override fun onMarkerHidden(marker: Marker) {
                    if (lastReportedIndex != null) {
                        lastReportedIndex = null
                        currentOnMarkerShown?.invoke(null)
                    }
                }

                private fun reportIndex(index: Int?) {
                    if (index != lastReportedIndex) {
                        lastReportedIndex = index
                        currentOnMarkerShown?.invoke(index)
                    }
                }
            }
        }
    }

    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 0.dp)) {
        if (title.isNotEmpty()) {
            Text(text = title, style = MaterialTheme.typography.titleSmall)
        }
        
        val fontScale = LocalDensity.current.fontScale
        BoxWithConstraints(modifier = Modifier.fillMaxWidth().height(chartHeight)) {
            val isSinglePoint = totalPoints == 1
            val unscalableStartPaddingDp = if (isSinglePoint) 16f else 0f
            val unscalableEndPaddingDp = DEFAULT_CHART_UNSCALABLE_END_PADDING_DP
            val calculatedSpacing = computeLockedDefaultSpacingDp(
                maxWidthDp = this.maxWidth.value,
                effectiveSteps = effectiveSteps,
                unscalableStartPaddingDp = unscalableStartPaddingDp,
                unscalableEndPaddingDp = unscalableEndPaddingDp,
                fontScale = fontScale,
                hasSinglePointMarker = isSinglePoint
            ).dp

            val horizontalItemPlacer = remember(effectiveSteps, isTimestampX) {
                val labelSpacing = if (effectiveSteps > 1) (effectiveSteps / 5).coerceAtLeast(1) else 1
                AxisItemPlacer.Horizontal.default(
                    spacing = labelSpacing,
                    offset = 0,
                    shiftExtremeTicks = true,
                    addExtremeLabelPadding = true
                )
            }

            key(configuration.orientation, this.maxWidth.value.toInt(), effectiveSteps) {
                val chartScrollState = chartScrollStateOverride ?: rememberChartScrollState()
                Chart(
                    chart = lineChart(
                        lines = lines,
                        axisValuesOverrider = axisValuesOverrider,
                        spacing = calculatedSpacing,
                        decorations = chartDecorations
                    ),
                    chartModelProducer = producer,
                    marker = marker,
                    markerVisibilityChangeListener = markerVisibilityChangeListener,
                    startAxis = rememberStartAxis(
                        label = axisLabelComponent(color = MaterialTheme.colorScheme.onSurface),
                        valueFormatter = { value, _ ->
                            if (unit == "hPa" || unit == "km/h" || unit == "kcal" || unit == "m") formatter.format(value)
                            else formatter.format(value.toLong())
                        },
                        itemPlacer = AxisItemPlacer.Vertical.default(maxItemCount = 9),
                        guideline = null
                    ),
                    bottomAxis = rememberBottomAxis(
                        label = axisLabelComponent(color = MaterialTheme.colorScheme.onSurface, textSize = 8.sp).apply { ellipsize = null },
                        valueFormatter = { value, _ ->
                            if (isTimestampX) {
                                val timestamp = value.toDouble().roundToLong() * 86400000L
                                timestampSdf.format(Date(timestamp))
                            } else {
                                val index = value.toInt()
                                if (!detailTimes.isNullOrEmpty() && index in detailTimes.indices) formatToRelativeTime(index, detailTimes)
                                else if (!overallRawData.isNullOrEmpty() && index in overallRawData.indices) {
                                    val timestamp = when (val data = overallRawData[index]) {
                                        is WorkoutEntity -> data.startTime
                                        is Map<*, *> -> {
                                            try { SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).parse(data["data"]?.toString() ?: "")?.time } catch (_: Exception) { null }
                                        }
                                        else -> null
                                    }
                                    if (timestamp != null) SimpleDateFormat("MM-dd", Locale.US).format(Date(timestamp)) else ""
                                } else ""
                            }
                        },
                        itemPlacer = horizontalItemPlacer,
                        guideline = null
                    ),
                    chartScrollSpec = rememberChartScrollSpec<ChartEntryModel>(isScrollEnabled = isScrollEnabled),
                    chartScrollState = chartScrollState,
                    isZoomEnabled = isZoomEnabled,
                    autoScaleUp = AutoScaleUp.Full,
                    horizontalLayout = HorizontalLayout.fullWidth(
                        unscalableStartPadding = unscalableStartPaddingDp.dp,
                        unscalableEndPadding = unscalableEndPaddingDp.dp
                    ),
                    getXStep = { 1f },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}

private fun formatToRelativeTime(index: Int, allTimes: List<String>): String {
    if (allTimes.isEmpty() || index !in allTimes.indices) return "0:00"
    val startMs = LapManager.parseElapsedMillis(allTimes[0])
    val currentMs = LapManager.parseElapsedMillis(allTimes[index])
    val diffSeconds = ((currentMs - startMs) / 1000L).coerceAtLeast(0L)
    val hours = diffSeconds / 3600L
    val minutes = (diffSeconds % 3600L) / 60L
    val seconds = diffSeconds % 60L
    return if (hours > 0L) String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    else String.format(Locale.US, "%d:%02d", minutes, seconds)
}

@Composable
fun rememberMarkerCustom(
    overallRawData: List<Any>?,
    detailTimes: List<String>?,
    unit: String,
    compareColors: List<Color>? = null,
    compareRawSeries: List<List<Float?>>? = null,
    isTimestampX: Boolean = false
): Marker {
    val texts = LocalMobileTexts.current
    val labelBackgroundColor = MaterialTheme.colorScheme.surface
    val labelTextColor = MaterialTheme.colorScheme.onSurface
    val primaryColor = MaterialTheme.colorScheme.primary
    
    val formatter = remember(unit) {
        val symbols = DecimalFormatSymbols(Locale.US).apply { groupingSeparator = ' ' }
        if (unit == "hPa" || unit == "m") DecimalFormat("#,##0.##", symbols)
        else DecimalFormat("#,##0.#", symbols)
    }
    val outputSdf = remember(isTimestampX) { 
        SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            if (isTimestampX) timeZone = TimeZone.getTimeZone("UTC")
        }
    }
    val inputSdf = remember { SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US) }

    val isDetail = detailTimes != null
    val lineCount = if (compareColors != null) compareColors.size + 1 else if (isDetail) 2 else if (isTimestampX) 2 else 3

    val label = textComponent(
        color = labelTextColor,
        background = shapeComponent(
            shape = MarkerCorneredShape(Corner.FullyRounded),
            color = labelBackgroundColor,
            strokeColor = primaryColor,
            strokeWidth = 2.dp
        ),
        padding = MutableDimensions(horizontalDp = 12f, verticalDp = 8f),
        textAlignment = Layout.Alignment.ALIGN_CENTER,
        lineCount = lineCount
    )
    val indicator = shapeComponent(shape = Shapes.pillShape, color = primaryColor)
    val guideline = lineComponent(color = primaryColor.copy(alpha = 0.5f), thickness = 2.dp)
    
    return remember(label, indicator, guideline, overallRawData, detailTimes, unit, compareColors, compareRawSeries, isTimestampX) {
        MarkerComponent(label, indicator, guideline).apply {
            labelFormatter = MarkerLabelFormatter { markedEntries, _ ->
                if (compareColors != null && markedEntries.isNotEmpty()) {
                    val sb = SpannableStringBuilder()
                    val rows = resolveCompareTooltipRows(
                        markedEntries = markedEntries,
                        compareColors = compareColors,
                        compareRawSeries = compareRawSeries,
                        unit = unit,
                        formatter = formatter
                    )
                    rows.forEach { row ->
                        val start = sb.length
                        sb.append("${row.formattedValue}\n")
                        sb.setSpan(ForegroundColorSpan(row.color.toArgb()), start, sb.length, 0)
                    }
                    val index = markedEntries.first().entry.x.toInt()
                    if (detailTimes != null && index in detailTimes.indices) sb.append(detailTimes[index])
                    sb
                } else {
                    val entry = markedEntries.firstOrNull() ?: return@MarkerLabelFormatter ""
                    val value = formatter.format(entry.entry.tooltipValue())
                    if (isTimestampX) {
                        val timestamp = entry.entry.x.toDouble().roundToLong() * 86400000L
                        "${outputSdf.format(Date(timestamp))}\n$value $unit"
                    } else if (detailTimes != null) {
                        val index = entry.entry.x.toInt()
                        if (index in detailTimes.indices) "$value $unit\n${detailTimes[index]}" else ""
                    } else if (overallRawData != null) {
                        val index = entry.entry.x.toInt()
                        if (index in overallRawData.indices) {
                            when (val data = overallRawData[index]) {
                                is WorkoutEntity -> {
                                    val localizedName = getLocalizedActivityName(data.activityName, texts)
                                    "$localizedName\n${outputSdf.format(Date(data.startTime))}\n$value $unit"
                                }
                                is Map<*, *> -> {
                                    val rawName = data["nazwa aktywnosci"]?.toString() ?: ""
                                    val name = getLocalizedActivityName(rawName, texts)
                                    val rawDate = data["data"]?.toString() ?: ""
                                    val formattedDate = try { inputSdf.parse(rawDate)?.let { outputSdf.format(it) } ?: rawDate } catch (_: Exception) { rawDate }
                                    "$name\n$formattedDate\n$value $unit"
                                }
                                else -> "$value $unit"
                            }
                        } else ""
                    } else ""
                }
            }
        }
    }
}

@Composable
fun DonutChart(stats: List<ZoneStat>, modifier: Modifier = Modifier) {
    var selectedZone by remember { mutableStateOf<ZoneStat?>(null) }
    val density = LocalDensity.current

    Box(contentAlignment = Alignment.Center, modifier = modifier) {
        Canvas(modifier = Modifier
            .fillMaxSize()
            .pointerInput(stats) {
                detectTapGestures { offset ->
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val x = offset.x - center.x
                    val y = offset.y - center.y
                    val radius = size.width / 2f
                    val distance = sqrt((x * x + y * y).toDouble())

                    if (distance <= radius) {
                        var touchAngle = Math.toDegrees(atan2(y.toDouble(), x.toDouble())).toFloat()
                        if (touchAngle < 0) touchAngle += 360f
                        val adjustedAngle = (touchAngle + 90f) % 360f
                        var currentAngle = 0f
                        var found = false
                        stats.forEach { stat ->
                            val sweepAngle = (stat.percentage / 100f) * 360f
                            if (adjustedAngle >= currentAngle && adjustedAngle < currentAngle + sweepAngle) {
                                selectedZone = if (selectedZone == stat) null else stat
                                found = true
                            }
                            currentAngle += sweepAngle
                        }
                        if (!found) selectedZone = null
                    } else {
                        selectedZone = null
                    }
                }
            }
        ) {
            var startAngle = -90f
            stats.forEach { stat ->
                val sweepAngle = (stat.percentage / 100f) * 360f
                if (sweepAngle > 0) {
                    val isSelected = selectedZone == stat
                    drawArc(
                        color = if (isSelected) stat.zone.color.copy(alpha = 0.8f) else stat.zone.color,
                        startAngle = startAngle,
                        sweepAngle = sweepAngle,
                        useCenter = true,
                        size = Size(size.width, size.height)
                    )
                    if (isSelected) {
                        drawArc(
                            color = Color.White.copy(alpha = 0.5f),
                            startAngle = startAngle,
                            sweepAngle = sweepAngle,
                            useCenter = true,
                            style = Stroke(width = 4f),
                            size = Size(size.width, size.height)
                        )
                    }
                    startAngle += sweepAngle
                }
            }
        }

        selectedZone?.let { stat ->
            val texts = LocalMobileTexts.current
            val (zoneName, zoneDesc) = when (stat.zone) {
                com.example.sportapp.data.model.HeartRateZone.Z0 -> texts.ZONE_Z0 to texts.HR_EFFECT_Z0
                com.example.sportapp.data.model.HeartRateZone.Z1 -> texts.ZONE_Z1 to texts.HR_EFFECT_Z1
                com.example.sportapp.data.model.HeartRateZone.Z2 -> texts.ZONE_Z2 to texts.HR_EFFECT_Z2
                com.example.sportapp.data.model.HeartRateZone.Z3 -> texts.ZONE_Z3 to texts.HR_EFFECT_Z3
                com.example.sportapp.data.model.HeartRateZone.Z4 -> texts.ZONE_Z4 to texts.HR_EFFECT_Z4
                com.example.sportapp.data.model.HeartRateZone.Z5 -> texts.ZONE_Z5 to texts.HR_EFFECT_Z5
            }

            val yOffset = with(density) { -70.dp.roundToPx() }
            Popup(
                alignment = Alignment.TopCenter,
                offset = IntOffset(0, yOffset),
                onDismissRequest = { selectedZone = null }
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    tonalElevation = 6.dp,
                    shadowElevation = 6.dp
                ) {
                    Column(modifier = Modifier.padding(8.dp)) {
                        Text(
                            text = zoneName,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = stat.zone.color
                        )
                        Text(
                            text = "${formatDuration(stat.durationSeconds)}: $zoneDesc",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

private fun formatDuration(seconds: Long): String {
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    val s = seconds % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    else String.format(Locale.US, "%02d:%02d", m, s)
}
