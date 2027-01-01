package com.example.sportapp.data

import androidx.annotation.Keep
import com.example.sportapp.data.db.PeriodStatsAggregate
import com.example.sportapp.data.db.WorkoutEntity
import com.example.sportapp.data.db.WorkoutPointEntity
import com.example.sportapp.data.model.BaseType
import com.example.sportapp.data.model.SensorConfig
import com.example.sportapp.data.model.WorkoutDefinition
import com.example.sportapp.data.model.WorkoutLap
import com.example.sportapp.data.model.WorkoutSensor
import com.example.sportapp.data.strava.api.StravaUploadResponse
import com.example.sportapp.data.strava.model.StravaAthlete
import com.example.sportapp.data.strava.model.StravaTokenResponse
import com.example.sportapp.presentation.livetracking.LiveMetricsBackfillPayload
import com.example.sportapp.presentation.livetracking.LiveMetricsPayload
import com.example.sportapp.presentation.livetracking.LiveTraceBackfillPayload
import com.example.sportapp.presentation.settings.AppMapType
import com.example.sportapp.presentation.settings.ExportFormat
import com.example.sportapp.presentation.settings.Gender
import com.example.sportapp.presentation.settings.HealthData
import com.example.sportapp.presentation.settings.ReportingPeriod
import com.example.sportapp.presentation.settings.ThemeMode
import com.example.sportapp.presentation.settings.WidgetItem
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GsonSerializationRoundTripTest {

    private val gson = Gson()

    @Test
    fun `proguard rules explicitly protect all Gson-serialized packages and @Keep classes from R8 obfuscation`() {
        val mobileRules = java.io.File("proguard-rules.pro")
            .takeIf { it.exists() }
            ?.readText()
            ?: java.io.File("mobile/proguard-rules.pro").readText()

        val requiredRules = listOf(
            "-keep @androidx.annotation.Keep class * { *; }",
            "com.example.sportapp.data.db.**",
            "com.example.sportapp.data.model.**",
            "com.example.sportapp.data.strava.model.**",
            "com.example.sportapp.data.strava.api.**",
            "com.example.sportapp.presentation.settings.HealthData",
            "com.example.sportapp.presentation.settings.WidgetItem",
            "com.example.sportapp.presentation.livetracking.LiveMetricsPayload",
            "com.example.sportapp.presentation.livetracking.LiveTraceBackfillPayload",
            "com.example.sportapp.presentation.livetracking.LiveMetricsBackfillPayload",
            "com.garmin.fit.**",
            "com.google.gson.reflect.TypeToken"
        )
        requiredRules.forEach { rule ->
            assertTrue("Missing ProGuard rule: $rule", mobileRules.contains(rule))
        }
    }

    @Test
    fun `round-trip Gson serialization preserves all Data Layer, DataStore and Strava DTO fields`() {
        val workout = WorkoutEntity(
            id = 42L,
            activityName = "Running",
            baseType = BaseType.RUNNING,
            startTime = 1_702_500_000_000L,
            durationFormatted = "00:35:10",
            steps = 5200,
            distanceSteps = 4100.0,
            distanceGps = 7000.0,
            avgSpeedSteps = 7.0,
            avgSpeedGps = 11.9,
            totalAscent = 85.0,
            totalDescent = 80.0,
            avgBpm = 152.5,
            maxBpm = 178,
            totalCalories = 480.0,
            maxCalorieMin = 15.2,
            durationSeconds = 2110L,
            isSynced = false,
            isFinished = true
        )
        assertEquals(workout, gson.fromJson(gson.toJson(workout), WorkoutEntity::class.java))

        val point = WorkoutPointEntity(
            id = 1L,
            workoutId = 42L,
            time = "00:05:10",
            latitude = 52.2297,
            longitude = 21.0122,
            bpm = 155,
            steps = 800,
            stepsMin = 172.0,
            distanceSteps = 630,
            distanceGps = 1000,
            speedGps = 12.1,
            speedSteps = 11.8,
            altitude = 112.5,
            totalAscent = 10.0,
            totalDescent = 3.0,
            calorieMin = 13.5,
            calorieSum = 65.0,
            pressure = 1013.2
        )
        assertEquals(point, gson.fromJson(gson.toJson(point), WorkoutPointEntity::class.java))

        val definitions = listOf(
            WorkoutDefinition(
                id = 7L,
                name = "Trail",
                iconName = "Mountain",
                sensors = listOf(SensorConfig(WorkoutSensor.HEART_RATE.id, true, true)),
                baseType = BaseType.RUNNING,
                autoLapDistance = 1000.0
            )
        )
        val defType = object : TypeToken<List<WorkoutDefinition>>() {}.type
        assertEquals(definitions, gson.fromJson<List<WorkoutDefinition>>(gson.toJson(definitions, defType), defType))

        val widgets = listOf(WidgetItem("count", "Count", true))
        val widgetType = object : TypeToken<List<WidgetItem>>() {}.type
        assertEquals(widgets, gson.fromJson<List<WidgetItem>>(gson.toJson(widgets, widgetType), widgetType))

        val healthData = HealthData(Gender.FEMALE, 31, 62.5, 170.0, 52, 189, 75, 51.0)
        assertEquals(healthData, gson.fromJson(gson.toJson(healthData), HealthData::class.java))

        val liveMetrics = LiveMetricsPayload(1234L, 1000L, 7L, "05:00", "ACTIVE", mapOf("bpm" to "150"))
        assertEquals(liveMetrics, gson.fromJson(gson.toJson(liveMetrics), LiveMetricsPayload::class.java))

        val backfill = LiveTraceBackfillPayload(1000L, 300L, listOf(listOf(52.2, 21.0, 10.0)))
        assertEquals(backfill, gson.fromJson(gson.toJson(backfill), LiveTraceBackfillPayload::class.java))

        val metricsBackfill = LiveMetricsBackfillPayload(
            startTime = 1000L,
            currentElapsedSeconds = 60L,
            sampledStepSeconds = 3L,
            columns = listOf("bpm", "calorieMin"),
            rows = listOf(listOf(3.0, 142.0, null), listOf(6.0, 145.0, 11.4))
        )
        assertEquals(
            metricsBackfill,
            gson.fromJson(gson.toJson(metricsBackfill), LiveMetricsBackfillPayload::class.java)
        )

        val token = gson.fromJson(
            """{"access_token":"abc","refresh_token":"def","expires_at":999,"athlete":{"id":1,"firstname":"Jan","lastname":"Kowalski"}}""",
            StravaTokenResponse::class.java
        )
        assertEquals("abc", token.accessToken)
        assertEquals("def", token.refreshToken)
        assertEquals(999L, token.expiresAt)
        assertEquals("Jan", token.athlete?.firstname)

        val upload = gson.fromJson("""{"id":55,"status":"Your activity is still being processed.","error":null}""", StravaUploadResponse::class.java)
        assertEquals(55L, upload.id)
        assertEquals("Your activity is still being processed.", upload.status)

        // Indoor flag round-trip & legacy JSON without isIndoor key
        val indoorDef = WorkoutDefinition(
            id = 9L,
            name = "Wspinaczka",
            iconName = "Terrain",
            sensors = listOf(SensorConfig(WorkoutSensor.ALTITUDE.id, true, true)),
            baseType = BaseType.BOULDERING,
            isIndoor = true
        )
        assertEquals(indoorDef, gson.fromJson(gson.toJson(indoorDef), WorkoutDefinition::class.java))
        val legacyDef = gson.fromJson(
            """{"id":9,"name":"Wspinaczka","iconName":"Terrain","sensors":[],"baseType":"Bouldering"}""",
            WorkoutDefinition::class.java
        )
        assertEquals(false, legacyDef.isIndoor)

        val indoorWorkout = workout.copy(baseType = BaseType.BOULDERING, isIndoor = true)
        assertEquals(indoorWorkout, gson.fromJson(gson.toJson(indoorWorkout), WorkoutEntity::class.java))
        val legacyWorkout = gson.fromJson(
            """{"id":1,"activityName":"Spacer","baseType":"Walking","startTime":1000,"durationFormatted":"00:10:00","durationSeconds":600}""",
            WorkoutEntity::class.java
        )
        assertEquals(false, legacyWorkout.isIndoor)

        val summaryDto = MobileWorkoutSummarySyncManager.toDto(indoorWorkout)
        assertEquals(true, summaryDto.isIndoor)
        assertEquals(summaryDto, gson.fromJson(gson.toJson(summaryDto), WorkoutSummarySyncDto::class.java))
    }
}
