package com.example.sportapp.presentation.livetracking

import android.Manifest
import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.example.sportapp.data.model.BaseType
import com.example.sportapp.data.model.SensorConfig
import com.example.sportapp.data.model.WorkoutDefinition
import com.example.sportapp.data.model.WorkoutSensor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LiveTrackingViewModelTest {

    private val gpsRunning = WorkoutDefinition(
        id = 1L,
        name = "Running",
        iconName = "DirectionsRun",
        sensors = listOf(
            SensorConfig(WorkoutSensor.MAP.id, isVisible = true, isRecording = true),
            SensorConfig(WorkoutSensor.HEART_RATE.id, isVisible = true, isRecording = true)
        ),
        baseType = BaseType.RUNNING
    )

    private val indoorYoga = WorkoutDefinition(
        id = 3L,
        name = "Joga",
        iconName = "SelfImprovement",
        sensors = listOf(SensorConfig(WorkoutSensor.HEART_RATE.id, isVisible = true, isRecording = true)),
        baseType = BaseType.YOGA
    )

    @Test
    fun `decision table - first workout_data packet with unloaded definition defers phone GPS start`() {
        // Pierwszy pakiet nowej sesji: definicja jeszcze nie załadowana z Room, ale znane definitionId
        assertEquals(
            PhoneGpsStartDecision.DEFER_UNTIL_DEFINITION_LOADED,
            LiveTrackingViewModel.resolvePhoneGpsStartDecision(currentDefinition = null, incomingDefinitionId = 3L)
        )
        // Załadowana definicja innego sportu niż przychodzący -> też czekamy na właściwą definicję
        assertEquals(
            PhoneGpsStartDecision.DEFER_UNTIL_DEFINITION_LOADED,
            LiveTrackingViewModel.resolvePhoneGpsStartDecision(currentDefinition = gpsRunning, incomingDefinitionId = 3L)
        )
    }

    @Test
    fun `decision table - loaded indoor definition never starts phone GPS service`() {
        assertEquals(
            PhoneGpsStartDecision.SKIP_INDOOR,
            LiveTrackingViewModel.resolvePhoneGpsStartDecision(currentDefinition = indoorYoga, incomingDefinitionId = 3L)
        )
        assertEquals(
            PhoneGpsStartDecision.SKIP_INDOOR,
            LiveTrackingViewModel.resolvePhoneGpsStartDecision(currentDefinition = indoorYoga, incomingDefinitionId = -1L)
        )
    }

    @Test
    fun `decision table - loaded GPS definition or legacy packet without definitionId starts phone GPS service`() {
        assertEquals(
            PhoneGpsStartDecision.START,
            LiveTrackingViewModel.resolvePhoneGpsStartDecision(currentDefinition = gpsRunning, incomingDefinitionId = 1L)
        )
        assertEquals(
            PhoneGpsStartDecision.START,
            LiveTrackingViewModel.resolvePhoneGpsStartDecision(currentDefinition = null, incomingDefinitionId = -1L)
        )
    }

    @Test
    fun `hasLocationPermission is false when denied and true when fine or coarse location granted`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val shadowApp = shadowOf(app)
        shadowApp.denyPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        assertFalse(LiveTrackingViewModel.hasLocationPermission(app))

        shadowApp.grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
        assertTrue(LiveTrackingViewModel.hasLocationPermission(app))

        shadowApp.denyPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
        shadowApp.grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        assertTrue(LiveTrackingViewModel.hasLocationPermission(app))
    }
}
