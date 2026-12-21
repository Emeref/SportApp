package com.example.sportapp.presentation.permissions

import android.Manifest
import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.example.sportapp.TextsWearEN
import com.example.sportapp.TextsWearPL
import com.example.sportapp.data.model.SensorConfig
import com.example.sportapp.data.model.WorkoutDefinition
import com.example.sportapp.data.model.WorkoutSensor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WearPermissionDeniedUiTest {

    private val strengthHrOnly = WorkoutDefinition(
        id = 1L,
        name = "Siłownia",
        iconName = "Fitness",
        sensors = listOf(
            SensorConfig(WorkoutSensor.HEART_RATE.id, isVisible = true, isRecording = true),
            SensorConfig(WorkoutSensor.CALORIES_SUM.id, isVisible = true, isRecording = true)
        ),
        baseType = "Strength"
    )

    private val treadmillStepsOnly = WorkoutDefinition(
        id = 2L,
        name = "Bieżnia",
        iconName = "DirectionsRun",
        sensors = listOf(
            SensorConfig(WorkoutSensor.STEPS.id, isVisible = true, isRecording = true),
            SensorConfig(WorkoutSensor.DISTANCE_STEPS.id, isVisible = true, isRecording = true)
        ),
        baseType = "Treadmill"
    )

    private val baroAltitudeOnly = WorkoutDefinition(
        id = 3L,
        name = "Schody",
        iconName = "Stairs",
        sensors = listOf(
            SensorConfig(WorkoutSensor.ALTITUDE.id, isVisible = true, isRecording = true)
        ),
        baseType = "Stairs"
    )

    private val gpsRunAll = WorkoutDefinition(
        id = 4L,
        name = "Bieganie",
        iconName = "DirectionsRun",
        sensors = listOf(
            SensorConfig(WorkoutSensor.MAP.id, isVisible = false, isRecording = true),
            SensorConfig(WorkoutSensor.DISTANCE_GPS.id, isVisible = true, isRecording = true),
            SensorConfig(WorkoutSensor.HEART_RATE.id, isVisible = true, isRecording = true),
            SensorConfig(WorkoutSensor.STEPS.id, isVisible = true, isRecording = true)
        ),
        baseType = "Running"
    )

    @Test
    fun `decision table - requiredPermissions maps strictly to active sensors of sport definition`() {
        assertEquals(
            listOf(Manifest.permission.BODY_SENSORS),
            WorkoutPermissionManager.requiredPermissions(strengthHrOnly)
        )
        assertEquals(
            listOf(Manifest.permission.ACTIVITY_RECOGNITION),
            WorkoutPermissionManager.requiredPermissions(treadmillStepsOnly)
        )
        assertEquals(
            listOf(Manifest.permission.ACCESS_FINE_LOCATION),
            WorkoutPermissionManager.requiredPermissions(baroAltitudeOnly)
        )
        assertEquals(
            listOf(
                Manifest.permission.BODY_SENSORS,
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACTIVITY_RECOGNITION
            ),
            WorkoutPermissionManager.requiredPermissions(gpsRunAll)
        )
        assertEquals(
            listOf(
                Manifest.permission.BODY_SENSORS,
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACTIVITY_RECOGNITION
            ),
            WorkoutPermissionManager.requiredPermissions(null)
        )
    }

    @Test
    fun `missingPermissions uses Android runtime grants and never blocks indoor sports on missing GPS`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val shadowApp = shadowOf(app)

        shadowApp.denyPermissions(
            Manifest.permission.BODY_SENSORS,
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACTIVITY_RECOGNITION
        )
        shadowApp.grantPermissions(Manifest.permission.BODY_SENSORS)

        // Indoor strength sport with granted BODY_SENSORS is NOT blocked by denied GPS
        assertTrue(WorkoutPermissionManager.missingPermissions(app, strengthHrOnly).isEmpty())

        // Outdoor GPS run reports only the missing permissions
        assertEquals(
            listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACTIVITY_RECOGNITION),
            WorkoutPermissionManager.missingPermissions(app, gpsRunAll)
        )

        // Granting all required permissions clears the denial gate
        shadowApp.grantPermissions(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACTIVITY_RECOGNITION
        )
        assertTrue(WorkoutPermissionManager.missingPermissions(app, gpsRunAll).isEmpty())
    }

    @Test
    fun `describeMissingTypes and formatMissingLabels produce localized user-friendly labels`() {
        val missing = listOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.BODY_SENSORS,
            Manifest.permission.ACTIVITY_RECOGNITION
        )
        assertEquals(
            listOf(
                MissingPermissionType.LOCATION,
                MissingPermissionType.BODY_SENSORS,
                MissingPermissionType.ACTIVITY_RECOGNITION
            ),
            WorkoutPermissionManager.describeMissingTypes(missing)
        )
        assertEquals("GPS, Tętno, Kroki", WorkoutPermissionManager.formatMissingLabels(missing, TextsWearPL))
        assertEquals("GPS, Heart rate, Steps", WorkoutPermissionManager.formatMissingLabels(missing, TextsWearEN))
    }
}
