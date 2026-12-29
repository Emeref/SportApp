package com.example.sportapp.presentation.livetracking

import com.example.sportapp.data.model.BaseType
import com.example.sportapp.data.model.SensorConfig
import com.example.sportapp.data.model.WorkoutDefinition
import com.example.sportapp.data.model.WorkoutSensor
import com.example.sportapp.presentation.settings.WidgetItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveChartCatalogTest {

    private val gpsWorkout = WorkoutDefinition(
        id = 1L,
        name = "Cycling",
        iconName = "Bike",
        baseType = BaseType.CYCLING,
        sensors = listOf(
            SensorConfig(WorkoutSensor.MAP.id, isVisible = true, isRecording = true),
            SensorConfig(WorkoutSensor.HEART_RATE.id, isVisible = true, isRecording = true),
            SensorConfig(WorkoutSensor.SPEED_GPS.id, isVisible = true, isRecording = true),
            SensorConfig(WorkoutSensor.ALTITUDE.id, isVisible = true, isRecording = true),
            SensorConfig(WorkoutSensor.DISTANCE_GPS.id, isVisible = true, isRecording = true),
            SensorConfig(WorkoutSensor.PRESSURE.id, isVisible = true, isRecording = true),
            SensorConfig(WorkoutSensor.TOTAL_DESCENT.id, isVisible = true, isRecording = true)
        )
    )

    private val indoorStepsWorkout = WorkoutDefinition(
        id = 2L,
        name = "Treadmill",
        iconName = "Run",
        baseType = BaseType.RUNNING,
        sensors = listOf(
            SensorConfig(WorkoutSensor.HEART_RATE.id, isVisible = true, isRecording = true),
            SensorConfig(WorkoutSensor.STEPS_PER_MINUTE.id, isVisible = true, isRecording = true),
            SensorConfig(WorkoutSensor.SPEED_STEPS.id, isVisible = true, isRecording = true),
            SensorConfig(WorkoutSensor.CALORIES_PER_MINUTE.id, isVisible = true, isRecording = true),
            SensorConfig(WorkoutSensor.DISTANCE_STEPS.id, isVisible = true, isRecording = true)
        )
    )

    private val hrOnlyWorkout = WorkoutDefinition(
        id = 3L,
        name = "Gym",
        iconName = "Gym",
        baseType = BaseType.OTHER,
        sensors = listOf(
            SensorConfig(WorkoutSensor.HEART_RATE.id, isVisible = true, isRecording = true),
            SensorConfig(WorkoutSensor.CALORIES_PER_MINUTE.id, isVisible = true, isRecording = true)
        )
    )

    @Test
    fun `GPS outdoor KEY filter keeps core trends in user order and excludes map, unsupported and cumulative charts`() {
        val settings = listOf(
            WidgetItem("map", "Map", true),
            WidgetItem("wysokosc", "Alt", true),
            WidgetItem("avg_step_length_over_time", "StepLen", true),
            WidgetItem("bpm", "HR", true),
            WidgetItem("predkosc", "Speed", true),
            WidgetItem("gps_dystans", "Dist", true),
            WidgetItem("pressure", "Press", true),
            WidgetItem("przewyzszenia_dol", "Desc", true)
        )

        val keyRes = LiveChartCatalog.resolveVisibleCharts(gpsWorkout, settings, showAll = false)
        assertEquals(listOf("wysokosc", "bpm", "predkosc"), keyRes.visibleSpecs.map { it.id })
        assertEquals(3, keyRes.hiddenOptionalCount)

        val allRes = LiveChartCatalog.resolveVisibleCharts(gpsWorkout, settings, showAll = true)
        assertEquals(
            listOf("wysokosc", "bpm", "predkosc", "gps_dystans", "pressure", "przewyzszenia_dol"),
            allRes.visibleSpecs.map { it.id }
        )
        assertEquals(3, allRes.hiddenOptionalCount)
        assertFalse(allRes.visibleSpecs.any { it.id == "map" || it.id == "avg_step_length_over_time" })
    }

    @Test
    fun `indoor workout promotes speedSteps when speedGps is absent and hides caloriesMin when other trends exist`() {
        val keyRes = LiveChartCatalog.resolveVisibleCharts(indoorStepsWorkout, emptyList(), showAll = false)
        assertEquals(listOf("bpm", "kroki_min", "predkosc_kroki"), keyRes.visibleSpecs.map { it.id })
        assertTrue(keyRes.hiddenOptionalCount >= 2)
    }

    @Test
    fun `HR and calories-only workout promotes caloriesMin as key fallback`() {
        val keyRes = LiveChartCatalog.resolveVisibleCharts(hrOnlyWorkout, emptyList(), showAll = false)
        assertEquals(listOf("bpm", "kalorie_min"), keyRes.visibleSpecs.map { it.id })
        assertEquals(0, keyRes.hiddenOptionalCount)
    }

    @Test
    fun `disabled detail charts and non-recording sensors are filtered out`() {
        val settings = listOf(
            WidgetItem("bpm", "HR", false),
            WidgetItem("predkosc", "Speed", true),
            WidgetItem("wysokosc", "Alt", true)
        )
        val nonRecordingDef = gpsWorkout.copy(
            sensors = listOf(
                SensorConfig(WorkoutSensor.HEART_RATE.id, isVisible = true, isRecording = true),
                SensorConfig(WorkoutSensor.SPEED_GPS.id, isVisible = true, isRecording = false),
                SensorConfig(WorkoutSensor.ALTITUDE.id, isVisible = true, isRecording = true)
            )
        )

        val res = LiveChartCatalog.resolveVisibleCharts(nonRecordingDef, settings, showAll = true)
        assertEquals(listOf("wysokosc"), res.visibleSpecs.map { it.id })
    }

    @Test
    fun `falls back to eligible optional charts when all core charts are disabled`() {
        val settings = listOf(
            WidgetItem("bpm", "HR", false),
            WidgetItem("predkosc", "Speed", false),
            WidgetItem("wysokosc", "Alt", false),
            WidgetItem("pressure", "Pressure", true),
            WidgetItem("gps_dystans", "Dist", true)
        )

        val res = LiveChartCatalog.resolveVisibleCharts(gpsWorkout, settings, showAll = false)
        assertEquals(listOf("pressure", "gps_dystans"), res.visibleSpecs.map { it.id })
        assertEquals(0, res.hiddenOptionalCount)
    }
}
