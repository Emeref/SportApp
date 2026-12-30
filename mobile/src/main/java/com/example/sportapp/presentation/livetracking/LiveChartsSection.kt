package com.example.sportapp.presentation.livetracking

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.sportapp.LocalMobileTexts
import com.example.sportapp.data.model.ZoneStat
import com.example.sportapp.presentation.stats.ThresholdLineDecoration
import com.example.sportapp.presentation.stats.ZoneBackgroundDecoration
import com.patrykandpatrick.vico.compose.axis.axisLabelComponent
import com.patrykandpatrick.vico.compose.axis.horizontal.rememberBottomAxis
import com.patrykandpatrick.vico.compose.axis.vertical.rememberStartAxis
import com.patrykandpatrick.vico.compose.chart.Chart
import com.patrykandpatrick.vico.compose.chart.layout.fullWidth
import com.patrykandpatrick.vico.compose.chart.line.lineChart
import com.patrykandpatrick.vico.compose.chart.line.lineSpec
import com.patrykandpatrick.vico.compose.chart.scroll.rememberChartScrollSpec
import com.patrykandpatrick.vico.compose.component.lineComponent
import com.patrykandpatrick.vico.compose.component.shape.shader.fromBrush
import com.patrykandpatrick.vico.core.axis.AxisItemPlacer
import com.patrykandpatrick.vico.core.chart.decoration.Decoration
import com.patrykandpatrick.vico.core.chart.layout.HorizontalLayout
import com.patrykandpatrick.vico.core.chart.scale.AutoScaleUp
import com.patrykandpatrick.vico.core.chart.values.AxisValuesOverrider
import com.patrykandpatrick.vico.core.component.shape.ShapeComponent
import com.patrykandpatrick.vico.core.component.shape.Shapes
import com.patrykandpatrick.vico.core.component.shape.shader.DynamicShaders
import com.patrykandpatrick.vico.core.entry.ChartEntryModel
import com.patrykandpatrick.vico.core.entry.ChartEntryModelProducer
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.roundToLong

@Composable
fun LiveChartsTabContent(
    uiState: LiveChartsUiState,
    producers: Map<String, ChartEntryModelProducer>,
    isPaused: Boolean,
    onToggleShowAll: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    waitingDataText: String? = null
) {
    val texts = LocalMobileTexts.current

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        if (isPaused) {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text(
                    text = texts.LIVE_TRACKING_PAUSED,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(vertical = 8.dp, horizontal = 12.dp)
                )
            }
        } else if (uiState.isSignalStale) {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text(
                    text = texts.LIVE_CHARTS_STALE_SIGNAL,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(vertical = 6.dp, horizontal = 12.dp)
                )
            }
        }

        if (uiState.hiddenOptionalCount > 0) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = !uiState.showAllCharts,
                    onClick = { onToggleShowAll(false) },
                    label = { Text(texts.LIVE_CHARTS_FILTER_KEY, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                )
                FilterChip(
                    selected = uiState.showAllCharts,
                    onClick = { onToggleShowAll(true) },
                    label = { Text(texts.LIVE_CHARTS_FILTER_ALL, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                )
            }
        }

        when {
            !uiState.hasEnabledCharts || (uiState.totalSampleCount > 0 && uiState.cards.isEmpty()) -> {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = texts.LIVE_CHARTS_NO_ENABLED,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            }

            uiState.totalSampleCount == 0 && uiState.cards.all { it.sampleState == LiveChartSampleState.EMPTY } -> {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = waitingDataText ?: texts.LIVE_CHARTS_WAITING_DATA,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            }

            else -> {
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    items(uiState.cards, key = { it.spec.id }) { card ->
                        val producer = producers[card.spec.id]
                        if (producer != null) {
                            LiveChartCard(
                                card = card,
                                producer = producer,
                                hrZoneBands = uiState.hrZoneBands
                            )
                        }
                    }

                    if (uiState.hasTimeGaps) {
                        item(key = "live_charts_gap_hint") {
                            Text(
                                text = texts.LIVE_CHARTS_GAP_HINT,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 8.dp, horizontal = 12.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun LiveChartCard(
    card: LiveChartCardUiModel,
    producer: ChartEntryModelProducer,
    hrZoneBands: List<ZoneStat>,
    modifier: Modifier = Modifier
) {
    val texts = LocalMobileTexts.current
    val unit = card.spec.unitResolver(texts)
    val title = card.spec.titleResolver(texts)
    val isHrChart = card.spec.id == LiveChartCatalog.CHART_ID_BPM
    val isSinglePoint = card.sampleState == LiveChartSampleState.SINGLE_POINT

    val valueColor = MaterialTheme.colorScheme.primary
    val unitColor = MaterialTheme.colorScheme.onSurfaceVariant
    val valueText = remember(card.latestValue, card.spec.id, unit, valueColor, unitColor) {
        val formatted = formatLiveMetricValue(card.latestValue, card.spec.id)
        buildAnnotatedString {
            withStyle(SpanStyle(color = valueColor, fontWeight = FontWeight.Bold)) {
                append(formatted)
            }
            if (formatted != "--" && unit.isNotEmpty()) {
                append(" ")
                withStyle(
                    SpanStyle(
                        color = unitColor,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                ) {
                    append(unit)
                }
            }
        }
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 36.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (isHrChart && card.currentHrZone != null) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Surface(
                            color = card.currentHrZone.color.copy(alpha = 0.25f),
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = card.currentHrZone.name,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = card.currentHrZone.color,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = valueText,
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1
                )
            }

            Spacer(modifier = Modifier.height(4.dp))

            if (card.sampleState == LiveChartSampleState.EMPTY) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(192.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = texts.LIVE_CHARTS_COLLECTING,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                val primaryColor = MaterialTheme.colorScheme.primary
                val lines = remember(card.spec.id, primaryColor, isSinglePoint) {
                    listOf(
                        lineSpec(
                            lineColor = primaryColor,
                            lineBackgroundShader = DynamicShaders.fromBrush(
                                Brush.verticalGradient(
                                    colors = listOf(primaryColor.copy(alpha = 0.35f), Color.Transparent)
                                )
                            ),
                            point = if (isSinglePoint) {
                                ShapeComponent(shape = Shapes.pillShape, color = primaryColor.toArgb())
                            } else {
                                null
                            },
                            pointSize = if (isSinglePoint) 6.dp else 0.dp
                        )
                    )
                }

                val thresholdLineComponent = lineComponent(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                    thickness = 1.dp
                )
                val chartDecorations = remember(isHrChart, hrZoneBands, thresholdLineComponent) {
                    if (!isHrChart || hrZoneBands.isEmpty()) {
                        emptyList()
                    } else {
                        val list = mutableListOf<Decoration>()
                        hrZoneBands.forEach { stat ->
                            list.add(
                                ZoneBackgroundDecoration(
                                    minYValue = stat.minBpm.toFloat(),
                                    maxYValue = stat.maxBpm.toFloat(),
                                    zoneColor = stat.zone.color.copy(alpha = 0.28f)
                                )
                            )
                            list.add(
                                ThresholdLineDecoration(
                                    thresholdValue = stat.maxBpm.toFloat(),
                                    lineComponent = thresholdLineComponent
                                )
                            )
                        }
                        list
                    }
                }

                val isDecimalChart = card.spec.id == LiveChartCatalog.CHART_ID_PRESSURE ||
                    card.spec.id == LiveChartCatalog.CHART_ID_SPEED_GPS ||
                    card.spec.id == LiveChartCatalog.CHART_ID_SPEED_STEPS ||
                    card.spec.id == LiveChartCatalog.CHART_ID_CALORIES_MIN

                val axisValuesOverrider = remember(card.spec.id, card.spec.useDataYRange, isSinglePoint, hrZoneBands, isDecimalChart) {
                    object : AxisValuesOverrider<ChartEntryModel> {
                        override fun getMaxY(model: ChartEntryModel): Float {
                            val rawMax = if (model.maxY.isNaN()) 0f else model.maxY
                            val rawMin = if (model.minY.isNaN()) 0f else model.minY
                            if (isHrChart && hrZoneBands.isNotEmpty()) {
                                val zoneMax = hrZoneBands.last().maxBpm.toFloat()
                                return maxOf(rawMax, zoneMax, 1f)
                            }
                            if (card.spec.id == LiveChartCatalog.CHART_ID_PRESSURE) {
                                return ceil(rawMax.toDouble()).toFloat() + 1f
                            }
                            if (card.spec.useDataYRange) {
                                return if (rawMax <= rawMin) rawMin + 1f else ceil(rawMax.toDouble()).toFloat() + 1f
                            }
                            val minNonZeroMax = if (isDecimalChart) 1f else 4f
                            return when {
                                rawMax <= 0f -> minNonZeroMax
                                rawMax <= rawMin -> rawMin + minNonZeroMax
                                !isDecimalChart && rawMax < 4f -> 4f
                                else -> rawMax
                            }
                        }

                        override fun getMinY(model: ChartEntryModel): Float {
                            val rawMin = if (model.minY.isNaN()) 0f else model.minY
                            if (isHrChart) return 0f
                            if (card.spec.id == LiveChartCatalog.CHART_ID_PRESSURE) {
                                return floor(rawMin.toDouble()).toFloat() - 1f
                            }
                            if (card.spec.useDataYRange) {
                                return floor(rawMin.toDouble()).toFloat() - 1f
                            }
                            return 0f
                        }

                        override fun getMinX(model: ChartEntryModel): Float =
                            if (isSinglePoint || model.minX == model.maxX) model.minX - 0.5f else model.minX

                        override fun getMaxX(model: ChartEntryModel): Float =
                            if (isSinglePoint || model.minX == model.maxX) model.maxX + 0.5f else model.maxX
                    }
                }

                val decimalSymbols = remember { DecimalFormatSymbols(Locale.US).apply { groupingSeparator = ' ' } }
                val valueFormatter = remember(card.spec.id, isDecimalChart) {
                    if (isDecimalChart) {
                        DecimalFormat("#,###.#", decimalSymbols)
                    } else {
                        DecimalFormat("#,###", decimalSymbols)
                    }
                }

                val spanBuckets = (card.maxBucket - card.minBucket).coerceAtLeast(1)
                val effectiveSteps = (spanBuckets / card.xStep.coerceAtLeast(1)).coerceAtLeast(1)
                val xSpacing = if (isSinglePoint) 1 else (effectiveSteps / 4).coerceAtLeast(1)
                val horizontalItemPlacer = remember(xSpacing) {
                    AxisItemPlacer.Horizontal.default(
                        spacing = xSpacing,
                        offset = 0,
                        shiftExtremeTicks = true,
                        addExtremeLabelPadding = true
                    )
                }

                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(192.dp)
                ) {
                    val chartWidthDp = (maxWidth - 48.dp).coerceAtLeast(80.dp)
                    val calculatedSpacing = chartWidthDp / spanBuckets.toFloat()

                    Chart(
                        chart = lineChart(
                            lines = lines,
                            axisValuesOverrider = axisValuesOverrider,
                            spacing = calculatedSpacing,
                            decorations = chartDecorations
                        ),
                        chartModelProducer = producer,
                        marker = null,
                        startAxis = rememberStartAxis(
                            label = axisLabelComponent(
                                color = MaterialTheme.colorScheme.onSurface,
                                textSize = 9.sp
                            ),
                            valueFormatter = { value, _ -> valueFormatter.format(value) },
                            itemPlacer = AxisItemPlacer.Vertical.default(maxItemCount = 5),
                            guideline = null
                        ),
                        bottomAxis = rememberBottomAxis(
                            label = axisLabelComponent(
                                color = MaterialTheme.colorScheme.onSurface,
                                textSize = 9.sp
                            ).apply { ellipsize = null },
                            valueFormatter = { value, _ ->
                                LiveChartSeriesBuilder.formatLiveElapsedTime(
                                    value.roundToLong() * LiveMetricParser.BUCKET_SECONDS
                                )
                            },
                            itemPlacer = horizontalItemPlacer,
                            guideline = null
                        ),
                        chartScrollSpec = rememberChartScrollSpec<ChartEntryModel>(isScrollEnabled = false),
                        isZoomEnabled = false,
                        diffAnimationSpec = null,
                        runInitialAnimation = false,
                        autoScaleUp = AutoScaleUp.Full,
                        horizontalLayout = HorizontalLayout.fullWidth(
                            unscalableStartPadding = if (isSinglePoint) 16.dp else 0.dp,
                            unscalableEndPadding = 16.dp
                        ),
                        modifier = Modifier.fillMaxSize()
                    )

                    if (isSinglePoint) {
                        Text(
                            text = texts.LIVE_CHARTS_COLLECTING,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(end = 12.dp, top = 4.dp)
                        )
                    }
                }
            }
        }
    }
}

private fun formatLiveMetricValue(value: Float?, chartId: String): String {
    if (value == null || !value.isFinite()) return "--"
    return when (chartId) {
        LiveChartCatalog.CHART_ID_BPM,
        LiveChartCatalog.CHART_ID_ALTITUDE,
        LiveChartCatalog.CHART_ID_STEPS_MIN,
        LiveChartCatalog.CHART_ID_DISTANCE_GPS,
        LiveChartCatalog.CHART_ID_DISTANCE_STEPS,
        LiveChartCatalog.CHART_ID_TOTAL_ASCENT,
        LiveChartCatalog.CHART_ID_TOTAL_DESCENT,
        LiveChartCatalog.CHART_ID_CALORIES_SUM -> value.roundToInt().toString()
        else -> String.format(Locale.US, "%.1f", value)
    }
}
