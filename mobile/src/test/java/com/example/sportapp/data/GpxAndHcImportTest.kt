package com.example.sportapp.data

import androidx.health.connect.client.records.ExerciseRoute
import androidx.health.connect.client.records.ExerciseRouteResult
import androidx.health.connect.client.units.Length
import com.example.sportapp.TextsMobilePL
import com.example.sportapp.data.model.BaseType
import com.example.sportapp.data.model.WorkoutDefinition
import com.example.sportapp.healthconnect.ExerciseSyncUseCase
import com.example.sportapp.presentation.settings.Gender
import com.example.sportapp.presentation.settings.HealthData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GpxAndHcImportTest {

    private val runningDef = WorkoutDefinition(
        id = 1L,
        name = "Running",
        iconName = "Run",
        sensors = emptyList(),
        baseType = BaseType.RUNNING
    )

    @Test
    fun `GpxImporter without HR samples uses MET x 3_5 x weightKg div 200 x minutes formula`() {
        val gpxNoHr = """
            <?xml version="1.0" encoding="UTF-8"?>
            <gpx version="1.1">
              <trk><trkseg>
                <trkpt lat="52.2300" lon="21.0100"><time>2026-05-01T10:00:00Z</time></trkpt>
                <trkpt lat="52.2400" lon="21.0100"><time>2026-05-01T10:15:00Z</time></trkpt>
                <trkpt lat="52.2500" lon="21.0100"><time>2026-05-01T10:30:00Z</time></trkpt>
              </trkseg></trk>
            </gpx>
        """.trimIndent()

        // Running MET = 10.0, weight = 80 kg, duration = 30 min -> 10 * 3.5 * 80 / 200 * 30 = 420.0 kcal
        val health80kg = HealthData(gender = Gender.MALE, age = 32, weight = 80.0, restingHR = 60, maxHR = 190)
        val result80 = GpxImporter().importGpx(
            inputStream = ByteArrayInputStream(gpxNoHr.toByteArray(Charsets.UTF_8)),
            definition = runningDef,
            healthData = health80kg,
            texts = TextsMobilePL
        )
        assertEquals(420.0, result80.workout.totalCalories ?: 0.0, 0.01)
        assertEquals(420.0, result80.points.last().calorieSum ?: 0.0, 0.01)

        // Same GPX for 55 kg runner -> 10 * 3.5 * 55 / 200 * 30 = 288.75 kcal
        val health55kg = health80kg.copy(weight = 55.0)
        val result55 = GpxImporter().importGpx(
            inputStream = ByteArrayInputStream(gpxNoHr.toByteArray(Charsets.UTF_8)),
            definition = runningDef,
            healthData = health55kg,
            texts = TextsMobilePL
        )
        assertEquals(288.75, result55.workout.totalCalories ?: 0.0, 0.01)
    }

    @Test
    fun `GpxImporter with HR samples integrates HRR model scaled by user weight and heart rate reserve`() {
        val gpxWithHr = """
            <?xml version="1.0" encoding="UTF-8"?>
            <gpx version="1.1">
              <trk><trkseg>
                <trkpt lat="52.2300" lon="21.0100"><time>2026-05-01T10:00:00Z</time><extensions><hr>150</hr></extensions></trkpt>
                <trkpt lat="52.2350" lon="21.0100"><time>2026-05-01T10:10:00Z</time><extensions><hr>150</hr></extensions></trkpt>
                <trkpt lat="52.2400" lon="21.0100"><time>2026-05-01T10:20:00Z</time><extensions><hr>150</hr></extensions></trkpt>
              </trkseg></trk>
            </gpx>
        """.trimIndent()

        val athlete60kg = HealthData(weight = 60.0, restingHR = 50, maxHR = 190)
        val athlete90kg = HealthData(weight = 90.0, restingHR = 50, maxHR = 190)

        val res60 = GpxImporter().importGpx(
            inputStream = ByteArrayInputStream(gpxWithHr.toByteArray(Charsets.UTF_8)),
            definition = runningDef,
            healthData = athlete60kg,
            texts = TextsMobilePL
        )
        val res90 = GpxImporter().importGpx(
            inputStream = ByteArrayInputStream(gpxWithHr.toByteArray(Charsets.UTF_8)),
            definition = runningDef,
            healthData = athlete90kg,
            texts = TextsMobilePL
        )

        val kcal60 = res60.workout.totalCalories ?: 0.0
        val kcal90 = res90.workout.totalCalories ?: 0.0
        assertTrue("Expected positive HRR calories, got $kcal60", kcal60 > 100.0)
        // Exact 90 / 60 = 1.5x linear weight scaling in HRR VO2 equation
        assertEquals(kcal60 * 1.5, kcal90, 0.05)
        assertNotNull(res60.points.last().calorieMin)
    }

    @Test
    fun `ExerciseSyncUseCase extractRouteLocations maps official ExerciseRouteResult Data and handles ConsentRequired and NoData`() {
        val t0 = Instant.parse("2026-05-01T12:00:00Z")
        val t1 = Instant.parse("2026-05-01T12:00:05Z")
        val route = ExerciseRoute(
            route = listOf(
                ExerciseRoute.Location(
                    time = t0,
                    latitude = 52.2297,
                    longitude = 21.0122,
                    altitude = Length.meters(112.5),
                    horizontalAccuracy = Length.meters(4.2)
                ),
                ExerciseRoute.Location(
                    time = t1,
                    latitude = 52.2301,
                    longitude = 21.0128,
                    altitude = Length.meters(114.0),
                    horizontalAccuracy = Length.meters(3.8)
                )
            )
        )

        val extracted = ExerciseSyncUseCase.extractRouteLocations(ExerciseRouteResult.Data(route))
        assertEquals(2, extracted.size)
        assertEquals(52.2297, extracted[0].latitude, 0.0001)
        assertEquals(21.0122, extracted[0].longitude, 0.0001)
        assertEquals(112.5, extracted[0].altitude ?: 0.0, 0.01)
        assertEquals(4.2, extracted[0].horizontalAccuracy ?: 0.0, 0.01)

        assertTrue(ExerciseSyncUseCase.extractRouteLocations(ExerciseRouteResult.NoData()).isEmpty())
        assertTrue(ExerciseSyncUseCase.extractRouteLocations(ExerciseRouteResult.ConsentRequired()).isEmpty())
    }
}
