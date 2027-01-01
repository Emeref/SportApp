package com.example.sportapp.presentation.phoneworkout

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorManager
import androidx.core.content.ContextCompat
import com.example.sportapp.data.model.WorkoutDefinition
import com.example.sportapp.data.model.WorkoutSensor

/**
 * Rzeczywiste możliwości sprzętowe i stan uprawnień telefonu w trybie treningu bez zegarka.
 */
data class PhoneSensorCapabilities(
    val hasGpsHardware: Boolean,
    val hasLocationPermission: Boolean,
    val hasBarometer: Boolean,
    val hasStepCounter: Boolean,
    val hasActivityRecognitionPermission: Boolean
) {
    val canTrackGps: Boolean get() = hasGpsHardware && hasLocationPermission
    val canTrackBarometer: Boolean get() = hasBarometer
    val canTrackSteps: Boolean get() = hasStepCounter && hasActivityRecognitionPermission
}

/**
 * Plan selektywnej aktywacji sensorów telefonu dla konkretnej definicji sportu.
 */
data class PhoneHardwarePlan(
    val useGpsTrack: Boolean,
    val useBarometer: Boolean,
    val useGpsForAltitude: Boolean,
    val useStepCounter: Boolean,
    val needsLocationPermissionWarning: Boolean,
    val needsActivityPermissionWarning: Boolean,
    val useBarometerForAltitude: Boolean = useBarometer
) {
    val needsGps: Boolean get() = useGpsTrack || useGpsForAltitude
}

object PhoneSensorCapabilityResolver {

    fun detect(context: Context): PhoneSensorCapabilities {
        val pm = context.packageManager
        val hasGpsHardware = runCatching {
            pm.hasSystemFeature(PackageManager.FEATURE_LOCATION_GPS)
        }.getOrDefault(false)

        val hasLocationPermission =
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

        val hasActivityRecognitionPermission =
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED

        val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val hasBarometer = sensorManager?.getDefaultSensor(Sensor.TYPE_PRESSURE) != null
        val hasStepCounter = sensorManager?.getDefaultSensor(Sensor.TYPE_STEP_COUNTER) != null

        return PhoneSensorCapabilities(
            hasGpsHardware = hasGpsHardware,
            hasLocationPermission = hasLocationPermission,
            hasBarometer = hasBarometer,
            hasStepCounter = hasStepCounter,
            hasActivityRecognitionPermission = hasActivityRecognitionPermission
        )
    }

    fun resolveHardwarePlan(
        definition: WorkoutDefinition,
        capabilities: PhoneSensorCapabilities
    ): PhoneHardwarePlan {
        fun wants(sensor: WorkoutSensor): Boolean =
            definition.sensors.any { it.sensorId == sensor.id && (it.isRecording || it.isVisible) }

        val wantsGpsTrack = wants(WorkoutSensor.MAP) ||
            wants(WorkoutSensor.DISTANCE_GPS) ||
            wants(WorkoutSensor.SPEED_GPS)
        val wantsElevation = wants(WorkoutSensor.ALTITUDE) ||
            wants(WorkoutSensor.TOTAL_ASCENT) ||
            wants(WorkoutSensor.TOTAL_DESCENT)
        val wantsPressure = wants(WorkoutSensor.PRESSURE)
        val wantsSteps = wants(WorkoutSensor.STEPS) ||
            wants(WorkoutSensor.STEPS_PER_MINUTE) ||
            wants(WorkoutSensor.DISTANCE_STEPS) ||
            wants(WorkoutSensor.SPEED_STEPS)

        val useGpsTrack = wantsGpsTrack && capabilities.canTrackGps
        val useBarometer = (wantsElevation || wantsPressure) && capabilities.canTrackBarometer
        val useBarometerForAltitude = wantsElevation && capabilities.canTrackBarometer
        // GPS używany do wysokości tylko poza halą (kalibracja barometru z 3 fixów lub fallback bez barometru)
        val useGpsForAltitude = wantsElevation && capabilities.canTrackGps && !definition.isIndoor
        val useStepCounter = wantsSteps && capabilities.canTrackSteps

        return PhoneHardwarePlan(
            useGpsTrack = useGpsTrack,
            useBarometer = useBarometer,
            useGpsForAltitude = useGpsForAltitude,
            useStepCounter = useStepCounter,
            needsLocationPermissionWarning = (wantsGpsTrack || (wantsElevation && !definition.isIndoor && !capabilities.hasBarometer)) &&
                capabilities.hasGpsHardware && !capabilities.hasLocationPermission,
            needsActivityPermissionWarning = wantsSteps && capabilities.hasStepCounter && !capabilities.hasActivityRecognitionPermission,
            useBarometerForAltitude = useBarometerForAltitude
        )
    }
}
