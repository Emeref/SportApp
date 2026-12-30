package com.example.sportapp.presentation.livetracking

import com.example.sportapp.MobileTexts
import com.example.sportapp.data.model.WorkoutDefinition
import com.example.sportapp.data.model.WorkoutSensor
import com.example.sportapp.presentation.settings.WidgetItem
import com.example.sportapp.presentation.stats.ActivityDetailSettingsManager

enum class LiveChartPriority {
    CORE,
    SECONDARY,
    CUMULATIVE,
    UNSUPPORTED
}

data class LiveChartSpec(
    val id: String,
    val sensorId: String?,
    val priority: LiveChartPriority,
    val useDataYRange: Boolean,
    val smoothingWindow: Int,
    val unitResolver: (MobileTexts) -> String,
    val titleResolver: (MobileTexts) -> String
)

data class LiveChartResolution(
    val visibleSpecs: List<LiveChartSpec>,
    val hiddenOptionalCount: Int
)

object LiveChartCatalog {
    const val CHART_ID_MAP = "map"
    const val CHART_ID_BPM = "bpm"
    const val CHART_ID_SPEED_GPS = "predkosc"
    const val CHART_ID_ALTITUDE = "wysokosc"
    const val CHART_ID_STEPS_MIN = "kroki_min"
    const val CHART_ID_SPEED_STEPS = "predkosc_kroki"
    const val CHART_ID_CALORIES_MIN = "kalorie_min"
    const val CHART_ID_PRESSURE = "pressure"
    const val CHART_ID_DISTANCE_GPS = "gps_dystans"
    const val CHART_ID_DISTANCE_STEPS = "odl_kroki"
    const val CHART_ID_TOTAL_ASCENT = "przewyzszenia_gora"
    const val CHART_ID_TOTAL_DESCENT = "przewyzszenia_dol"
    const val CHART_ID_CALORIES_SUM = "kalorie_suma"
    const val CHART_ID_AVG_STEP_LENGTH = "avg_step_length_over_time"

    val ALL_SPECS: List<LiveChartSpec> = listOf(
        LiveChartSpec(
            id = CHART_ID_BPM,
            sensorId = WorkoutSensor.HEART_RATE.id,
            priority = LiveChartPriority.CORE,
            useDataYRange = false,
            smoothingWindow = 1,
            unitResolver = { it.UNIT_BPM },
            titleResolver = { it.SENSOR_HEART_RATE }
        ),
        LiveChartSpec(
            id = CHART_ID_SPEED_GPS,
            sensorId = WorkoutSensor.SPEED_GPS.id,
            priority = LiveChartPriority.CORE,
            useDataYRange = false,
            smoothingWindow = 3,
            unitResolver = { it.UNIT_KM_H },
            titleResolver = { it.SENSOR_SPEED_GPS }
        ),
        LiveChartSpec(
            id = CHART_ID_ALTITUDE,
            sensorId = WorkoutSensor.ALTITUDE.id,
            priority = LiveChartPriority.CORE,
            useDataYRange = true,
            smoothingWindow = 3,
            unitResolver = { it.UNIT_M_ASL },
            titleResolver = { it.SENSOR_ALTITUDE }
        ),
        LiveChartSpec(
            id = CHART_ID_STEPS_MIN,
            sensorId = WorkoutSensor.STEPS_PER_MINUTE.id,
            priority = LiveChartPriority.CORE,
            useDataYRange = false,
            smoothingWindow = 1,
            unitResolver = { it.UNIT_STEP_MIN },
            titleResolver = { it.SENSOR_STEPS_MIN }
        ),
        LiveChartSpec(
            id = CHART_ID_SPEED_STEPS,
            sensorId = WorkoutSensor.SPEED_STEPS.id,
            priority = LiveChartPriority.SECONDARY,
            useDataYRange = false,
            smoothingWindow = 3,
            unitResolver = { it.UNIT_KM_H },
            titleResolver = { it.SENSOR_SPEED_STEPS }
        ),
        LiveChartSpec(
            id = CHART_ID_CALORIES_MIN,
            sensorId = WorkoutSensor.CALORIES_PER_MINUTE.id,
            priority = LiveChartPriority.SECONDARY,
            useDataYRange = false,
            smoothingWindow = 5,
            unitResolver = { it.UNIT_KCAL_MIN },
            titleResolver = { it.SENSOR_CALORIES_MIN }
        ),
        LiveChartSpec(
            id = CHART_ID_PRESSURE,
            sensorId = WorkoutSensor.PRESSURE.id,
            priority = LiveChartPriority.SECONDARY,
            useDataYRange = true,
            smoothingWindow = 1,
            unitResolver = { it.UNIT_HPA },
            titleResolver = { it.SENSOR_PRESSURE }
        ),
        LiveChartSpec(
            id = CHART_ID_DISTANCE_GPS,
            sensorId = WorkoutSensor.DISTANCE_GPS.id,
            priority = LiveChartPriority.CUMULATIVE,
            useDataYRange = false,
            smoothingWindow = 1,
            unitResolver = { it.UNIT_M },
            titleResolver = { it.SENSOR_DISTANCE_GPS }
        ),
        LiveChartSpec(
            id = CHART_ID_DISTANCE_STEPS,
            sensorId = WorkoutSensor.DISTANCE_STEPS.id,
            priority = LiveChartPriority.CUMULATIVE,
            useDataYRange = false,
            smoothingWindow = 1,
            unitResolver = { it.UNIT_M },
            titleResolver = { it.SENSOR_DISTANCE_STEPS }
        ),
        LiveChartSpec(
            id = CHART_ID_TOTAL_ASCENT,
            sensorId = WorkoutSensor.TOTAL_ASCENT.id,
            priority = LiveChartPriority.CUMULATIVE,
            useDataYRange = false,
            smoothingWindow = 1,
            unitResolver = { it.UNIT_M },
            titleResolver = { it.SENSOR_TOTAL_ASCENT }
        ),
        LiveChartSpec(
            id = CHART_ID_TOTAL_DESCENT,
            sensorId = WorkoutSensor.TOTAL_DESCENT.id,
            priority = LiveChartPriority.CUMULATIVE,
            useDataYRange = false,
            smoothingWindow = 1,
            unitResolver = { it.UNIT_M },
            titleResolver = { it.SENSOR_TOTAL_DESCENT }
        ),
        LiveChartSpec(
            id = CHART_ID_CALORIES_SUM,
            sensorId = WorkoutSensor.CALORIES_SUM.id,
            priority = LiveChartPriority.CUMULATIVE,
            useDataYRange = false,
            smoothingWindow = 1,
            unitResolver = { it.UNIT_KCAL },
            titleResolver = { it.SENSOR_CALORIES_SUM }
        ),
        LiveChartSpec(
            id = CHART_ID_AVG_STEP_LENGTH,
            sensorId = null,
            priority = LiveChartPriority.UNSUPPORTED,
            useDataYRange = false,
            smoothingWindow = 1,
            unitResolver = { it.UNIT_M },
            titleResolver = { it.SENSOR_AVG_STEP_LENGTH }
        )
    )

    private val specsById: Map<String, LiveChartSpec> = ALL_SPECS.associateBy { it.id }

    fun getSpec(chartId: String): LiveChartSpec? = specsById[chartId]

    fun resolveVisibleCharts(
        definition: WorkoutDefinition?,
        detailChartSettings: List<WidgetItem>,
        showAll: Boolean,
        excludeSensorIds: Set<String> = emptySet()
    ): LiveChartResolution {
        val orderedSettings = detailChartSettings.ifEmpty { ActivityDetailSettingsManager.DEFAULT_CHARTS }
        val recordingSensorIds: Set<String>? = definition?.sensors
            ?.filter { it.isRecording }
            ?.map { it.sensorId }
            ?.toSet()

        val eligibleSpecs = orderedSettings
            .asSequence()
            .filter { it.isEnabled }
            .filter { it.id != CHART_ID_MAP }
            .mapNotNull { specsById[it.id] }
            .filter { it.priority != LiveChartPriority.UNSUPPORTED }
            .filter { spec ->
                spec.sensorId == null || spec.sensorId !in excludeSensorIds
            }
            .filter { spec ->
                recordingSensorIds == null || (spec.sensorId != null && spec.sensorId in recordingSensorIds)
            }
            .toList()

        val eligibleIds = eligibleSpecs.map { it.id }.toSet()
        val hasGpsSpeed = CHART_ID_SPEED_GPS in eligibleIds
        val hasOtherTrendBesidesBpm = eligibleSpecs.any { spec ->
            spec.id != CHART_ID_BPM && (
                spec.priority == LiveChartPriority.CORE ||
                    (spec.id == CHART_ID_SPEED_STEPS && !hasGpsSpeed)
                )
        }

        val coreSpecs = eligibleSpecs.filter { spec ->
            when {
                spec.priority == LiveChartPriority.CORE -> true
                spec.id == CHART_ID_SPEED_STEPS && !hasGpsSpeed -> true
                spec.id == CHART_ID_CALORIES_MIN && !hasOtherTrendBesidesBpm -> true
                else -> false
            }
        }

        if (coreSpecs.isEmpty() && eligibleSpecs.isNotEmpty()) {
            return LiveChartResolution(
                visibleSpecs = eligibleSpecs,
                hiddenOptionalCount = 0
            )
        }

        val optionalCount = (eligibleSpecs.size - coreSpecs.size).coerceAtLeast(0)
        val visible = if (showAll) eligibleSpecs else coreSpecs
        return LiveChartResolution(
            visibleSpecs = visible,
            hiddenOptionalCount = optionalCount
        )
    }
}
